using Yuliang.Model;

namespace Yuliang.Forecasts;

/// <param name="Level">80、95、100，0 表示额度回来了。</param>
public sealed record Alert(Provider Provider, WindowKind Window, int Level, DateTimeOffset? ResetsAt);

/// <summary>记住每个窗口已经提醒到哪一档，同一档只提醒一次。</summary>
public sealed record AlertMemory(IReadOnlyList<Alert> Entries)
{
    public static readonly AlertMemory None = new([]);
}

public static class AlertEngine
{
    private static readonly int[] Levels = [80, 95, 100];

    public static (AlertMemory Memory, List<Alert> Fired) Evaluate(AlertMemory memory, IEnumerable<Reading> latest, DateTimeOffset now)
    {
        var fired = new List<Alert>();
        var entries = memory.Entries.ToDictionary(e => (e.Provider, e.Window));
        foreach (var reading in latest)
        {
            if (reading.Window == WindowKind.Balance || reading.UsedShare is not { } used) continue;
            var key = (reading.Provider, reading.Window);
            if (entries.TryGetValue(key, out var known) && HasReset(known, reading, now))
            {
                // 只有用完过才值得说一声“回来了”
                if (known.Level >= 100) fired.Add(new(reading.Provider, reading.Window, 0, null));
                entries.Remove(key);
                known = null;
            }
            if (reading.ResetsAt <= now) continue;
            var level = Levels.LastOrDefault(l => used >= l);
            if (level <= (known?.Level ?? 0)) continue;
            entries[key] = new(reading.Provider, reading.Window, level, reading.ResetsAt);
            fired.Add(entries[key]);
        }
        return (new(entries.Values.ToList()), fired);
    }

    private static bool HasReset(Alert known, Reading reading, DateTimeOffset now)
    {
        if (known.ResetsAt is not { } old) return (reading.UsedShare ?? 0) < Levels[0];
        if (old <= now) return true;
        return reading.ResetsAt - old > TimeSpan.FromMinutes(10) && (reading.UsedShare ?? 0) < known.Level;
    }

    /// <summary>通知的标题和正文。</summary>
    public static (string Title, string Text) Describe(Alert alert, Overview overview, DateTimeOffset now, TimeZoneInfo? zone = null)
    {
        var name = alert.Provider.Name();
        var window = alert.Window switch { WindowKind.FiveHour => "5 小时额度", WindowKind.Week => "周额度", _ => "月额度" };
        var gap = alert.Window == WindowKind.FiveHour ? " " : "";
        var back = alert.ResetsAt > now ? $"{Format.Clock(alert.ResetsAt.Value, now, zone)} 重置。" : "";
        // 两次读数之间可能一下跳过好几个点，通知里写真实的剩余，不写档位
        var left = overview.Tools.FirstOrDefault(t => t.Provider == alert.Provider)?.Windows.FirstOrDefault(w => w.Kind == alert.Window)?.LeftPercent ?? 100 - alert.Level;
        var next = overview.Advice.SwitchTo is { } to && to != alert.Provider ? $"可以先换 {to.Name()}。" : "";
        var body = back + next;
        return alert.Level switch
        {
            0 => ($"{name} 额度回来了", $"{window}已重置，可以接着用。"),
            100 => ($"{name} 的{gap}{window}用完了", body == "" ? "先换别的工具。" : body),
            _ => ($"{name} 的{gap}{window}只剩 {Format.Percent(left)}%", body == "" ? "注意用量。" : body),
        };
    }
}
