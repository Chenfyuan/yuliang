namespace Yuanque.Model;

/// <summary>读数的流水，每个账户的每个额度一串。规则和其他平台、后端完全一致，几边算出来的结果才一样。</summary>
public sealed class History
{
    private static readonly TimeSpan Keep = TimeSpan.FromDays(9);
    private static readonly TimeSpan SameWindow = TimeSpan.FromMinutes(10);

    private readonly Dictionary<(string?, Provider, WindowKind, string?), List<Reading>> _byKey = [];

    public History(IEnumerable<Reading>? initial = null)
    {
        foreach (var reading in (initial ?? []).OrderBy(r => r.ObservedAt)) Add(reading);
    }

    public List<Reading> All => _byKey.Values.SelectMany(l => l).ToList();

    public List<Reading> Latest => _byKey.Values.Where(l => l.Count > 0).Select(l => l[^1]).ToList();

    /// <summary>返回 true 表示收下了，false 表示是重复或过时的读数。</summary>
    public bool Add(Reading incoming)
    {
        // 后端按毫秒存，这里先对齐，同一条读数转一圈回来才认得出
        var reading = incoming with { ObservedAt = DateTimeOffset.FromUnixTimeMilliseconds(incoming.ObservedAt.ToUnixTimeMilliseconds()) };
        var key = (reading.Account, reading.Provider, reading.Window, reading.Unit);
        if (!_byKey.TryGetValue(key, out var list)) _byKey[key] = list = [];
        if (list.Count > 0)
        {
            var last = list[^1];
            if (reading.ObservedAt <= last.ObservedAt) return InsertOlder(list, reading);
            if (IsLeftover(last, reading)) return false;
            // 数字没变就只把上一条的时间往后挪，流水不会越攒越长；中间至少每 10 分钟留一个点
            if (list.Count > 1 && SameValue(last, reading) && SameValue(list[^2], last) && reading.ObservedAt - list[^2].ObservedAt < SameWindow)
            {
                list[^1] = reading;
                return true;
            }
        }
        list.Add(reading);
        return true;
    }

    /// <summary>移除账户时，它的历史一起删掉。</summary>
    public void Forget(Func<Reading, bool> which)
    {
        foreach (var gone in _byKey.Where(p => p.Value.Count > 0 && which(p.Value[0])).Select(p => p.Key).ToList()) _byKey.Remove(gone);
    }

    public void Prune(DateTimeOffset now)
    {
        foreach (var list in _byKey.Values.Where(l => l.Count > 0))
        {
            var last = list[^1];
            list.RemoveAll(r => !ReferenceEquals(r, last) && now - r.ObservedAt > Keep);
        }
    }

    /// <summary>从后端补来的旧读数插回原位。</summary>
    private static bool InsertOlder(List<Reading> list, Reading reading)
    {
        var place = list.FindIndex(r => r.ObservedAt >= reading.ObservedAt);
        if (list[place].ObservedAt == reading.ObservedAt) return false;
        // 比它更早的读数反而用得更多，说明它是某个闲置会话报的旧数字
        if (place > 0 && IsLeftover(list[place - 1], reading)) return false;
        list.Insert(place, reading);
        return true;
    }

    /// <summary>
    /// 同时开着几个 Claude Code 会话时，闲着的那个会把几小时前的旧数字再报一遍。
    /// 同一个窗口里用量只增不减，所以变小了就是旧数字；重置时间往回退也是。
    /// Codex 日志同理。直接问来的读数（app-server、官方接口）以最新为准。
    /// </summary>
    private static bool IsLeftover(Reading last, Reading next)
    {
        if (next.Source is not (Source.ClaudeStatusLine or Source.CodexLog)) return false;
        if (last.ResetsAt is not { } a || next.ResetsAt is not { } b) return false;
        if (b < a - SameWindow) return true;
        if (b > a + SameWindow) return false;
        return (next.UsedShare ?? 0) < (last.UsedShare ?? 0) - 0.01;
    }

    private static bool SameValue(Reading a, Reading b) =>
        a.UsedPercent == b.UsedPercent && a.Used == b.Used && a.Limit == b.Limit && a.Balance == b.Balance &&
        (a.ResetsAt == b.ResetsAt || (a.ResetsAt is { } x && b.ResetsAt is { } y && (x - y).Duration() < TimeSpan.FromSeconds(90)));
}
