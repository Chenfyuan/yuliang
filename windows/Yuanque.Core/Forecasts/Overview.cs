using Yuanque.Model;

namespace Yuanque.Forecasts;

/// <param name="Idle">这个窗口还没开始计时：刚重置，或者一直没用过。</param>
public sealed record WindowState(WindowKind Kind, double? LeftPercent, double? Used, double? Limit, DateTimeOffset? ResetsAt, Forecast Forecast, bool Idle = false);

/// <param name="UsedAt">最近一次用量真的涨了的时间。定时查询会让 ObservedAt 一直是新的，看不出你在用谁。</param>
public sealed record ToolState(Who Who, IReadOnlyList<WindowState> Windows, DateTimeOffset ObservedAt, bool Stale, DateTimeOffset? UsedAt = null)
{
    /// <summary>最先卡住你的那个窗口：先看谁会先用完，都撑得住就看谁剩得少。</summary>
    public WindowState? Tightest => Windows
        .OrderBy(w => w.Forecast.Outlook switch { Outlook.Exhausted => 0, Outlook.RunsOut => 1, _ => 2 })
        .ThenBy(w => w.Forecast.RunsOutAt ?? DateTimeOffset.MaxValue)
        .ThenBy(w => w.LeftPercent ?? 101)
        .FirstOrDefault();
}

/// <summary>拿来算的一个账户：几台电脑上同名的已经合在一起，读数按时间排好。</summary>
public sealed record Party(Who Who, IReadOnlyList<Reading> Readings, bool Unreadable = false);

public sealed record BalanceState(Who Who, double Amount, string Unit, DateTimeOffset ObservedAt);

public enum AdviceKind
{
    /// <summary>当前工具快用完，到点换另一个。</summary>
    SwitchSoon,
    /// <summary>已经用完，现在就换。</summary>
    SwitchNow,
    /// <summary>会用完或已用完，但没有别的可换。</summary>
    Wait,
    /// <summary>都撑得到重置。</summary>
    Fine,
    /// <summary>还没有数据。</summary>
    Empty,
}

public sealed record Advice(AdviceKind Kind, Who? Tool = null, DateTimeOffset? RunsOutAt = null, DateTimeOffset? BackAt = null, Who? SwitchTo = null);

/// <param name="Unreadable">有以前的读数，但现在问不到的工具。数字照样给出来，只是不拿来算该用谁。</param>
public sealed record Overview(IReadOnlyList<ToolState> Tools, IReadOnlyList<BalanceState> Balances, Advice Advice, DateTimeOffset? UpdatedAt, IReadOnlyList<Who> Unreadable)
{
    /// <summary>现在问得到的。</summary>
    public IEnumerable<ToolState> Readable => Tools.Where(t => !Unreadable.Contains(t.Who));

    /// <summary>每个工具只有一个账户时。</summary>
    public static Overview From(IReadOnlyCollection<Reading> history, DateTimeOffset now, Func<Provider, bool>? unreadable = null) =>
        From(Kinds.All.Select(p => new Party(p, history.Where(r => r.Provider == p).ToList(), unreadable?.Invoke(p) == true)), now);

    /// <param name="parties">按界面上的顺序排好。</param>
    public static Overview From(IEnumerable<Party> parties, DateTimeOffset now)
    {
        var tools = new List<ToolState>();
        var balances = new List<BalanceState>();
        var lost = new List<Who>();
        DateTimeOffset? updated = null;
        foreach (var party in parties)
        {
            var who = party.Who;
            var byWindow = party.Readings.Where(r => r.ObservedAt <= now).ToLookup(r => r.Window);
            if (party.Readings.Count > 0 && party.Readings.Max(r => r.ObservedAt) is var last && !(last <= updated)) updated = last;
            if (who.Provider.IsPrepaid())
            {
                balances.AddRange(byWindow[WindowKind.Balance].GroupBy(r => r.Unit).Select(group => group.MaxBy(r => r.ObservedAt)!)
                    .Where(latest => latest.Balance is not null).Select(latest => new BalanceState(who, latest.Balance!.Value, latest.Unit ?? "USD", latest.ObservedAt)));
                continue;
            }
            var windows = Enum.GetValues<WindowKind>().Select(kind => byWindow[kind].ToList()).Where(l => l.Count > 0)
                .Select(readings => (Latest: readings.MaxBy(r => r.ObservedAt)!, Readings: readings)).ToList();
            if (windows.Count == 0) continue;
            var seen = windows.Max(w => w.Latest.ObservedAt);
            // 套餐变化后会少一个窗口，比同一工具最新读数旧一天以上的窗口不再显示
            var states = windows.Where(w => seen - w.Latest.ObservedAt < TimeSpan.FromHours(24)).Select(w =>
            {
                var current = w.Latest.At(now);
                return new WindowState(w.Latest.Window, current.UsedShare is { } used ? 100 - used : null, current.Used, current.Limit, current.ResetsAt, Forecaster.Run(w.Readings, now), IsIdle(w.Latest, now));
            }).ToList();
            tools.Add(new(who, states, seen, now - seen > Reading.StaleAfter, windows.Max(w => LastRise(w.Readings))));
            if (party.Unreadable) lost.Add(who);
        }
        return new(tools, balances, Advisor.Advise(tools.Where(t => !lost.Contains(t.Who)).ToList(), now), updated, lost);
    }

    /// <summary>
    /// 一点没用时，服务端给的重置时间总是“现在起满一个窗口”，每问一次都往后挪。
    /// 这个时间不能当真，真正的倒计时从第一次用才开始。
    /// </summary>
    private static bool IsIdle(Reading latest, DateTimeOffset now) =>
        latest.Window is WindowKind.FiveHour or WindowKind.Week && (latest.ResetsAt is not { } reset
            ? latest.UsedShare == 0
            : reset <= now || (latest.UsedShare == 0 && (reset - latest.ObservedAt - latest.Window.Length()!.Value).Duration() < TimeSpan.FromMinutes(2)));

    private static DateTimeOffset? LastRise(IEnumerable<Reading> readings)
    {
        DateTimeOffset? rise = null;
        Reading? before = null;
        foreach (var next in readings.OrderBy(r => r.ObservedAt))
        {
            if (before is not null && (next.UsedShare ?? 0) > (before.At(next.ObservedAt).UsedShare ?? 0)) rise = next.ObservedAt;
            before = next;
        }
        return rise;
    }
}

public static class Advisor
{
    public static Advice Advise(IReadOnlyList<ToolState> tools, DateTimeOffset now)
    {
        if (tools.Count == 0) return new(AdviceKind.Empty);
        // 你最近在用谁，就围着谁说。这个月早就用完的 Kiro 不该一直占着首屏
        var current = tools.Where(t => t.UsedAt is not null).MaxBy(t => t.UsedAt);
        var pressed = (current is null ? tools : [current])
            .Where(t => t.Tightest?.Forecast.Outlook is Outlook.RunsOut or Outlook.Exhausted)
            .MinBy(t => t.Tightest!.Forecast.RunsOutAt ?? DateTimeOffset.MaxValue);
        if (pressed is null)
        {
            var shown = current ?? tools.MinBy(t => t.Tightest?.LeftPercent ?? 101)!;
            return new(AdviceKind.Fine, shown.Who, null, shown.Tightest?.ResetsAt);
        }
        var window = pressed.Tightest!;
        var exhausted = window.Forecast.Outlook == Outlook.Exhausted;
        var at = exhausted ? now : window.Forecast.RunsOutAt ?? now;
        var next = tools.Where(t => t.Who != pressed.Who && UsableAt(t, at)).MaxBy(t => t.Tightest?.LeftPercent ?? 0);
        var kind = next is null ? AdviceKind.Wait : exhausted ? AdviceKind.SwitchNow : AdviceKind.SwitchSoon;
        return new(kind, pressed.Who, window.Forecast.RunsOutAt, window.ResetsAt, next?.Who);
    }

    /// <summary>到那一刻还有得用：没有哪个窗口已经用完，也不会在那之后一小时内用完。</summary>
    private static bool UsableAt(ToolState tool, DateTimeOffset at) => tool.Windows.Count > 0 && tool.Windows.All(w => w.Forecast.Outlook switch
    {
        Outlook.Exhausted => w.ResetsAt is { } reset && reset <= at,
        Outlook.RunsOut => w.Forecast.RunsOutAt > at + TimeSpan.FromHours(1),
        _ => (w.LeftPercent ?? 0) >= 5,
    });
}
