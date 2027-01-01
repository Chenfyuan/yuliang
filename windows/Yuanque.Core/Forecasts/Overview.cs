using Yuanque.Model;

namespace Yuanque.Forecasts;

/// <param name="Idle">这个窗口还没开始计时：刚重置，或者一直没用过。</param>
public sealed record WindowState(WindowKind Kind, double? LeftPercent, double? Used, double? Limit, DateTimeOffset? ResetsAt, Forecast Forecast, bool Idle = false);

/// <param name="UsedAt">最近一次用量真的涨了的时间。定时查询会让 ObservedAt 一直是新的，看不出你在用谁。</param>
public sealed record ToolState(Provider Provider, IReadOnlyList<WindowState> Windows, DateTimeOffset ObservedAt, bool Stale, DateTimeOffset? UsedAt = null)
{
    /// <summary>最先卡住你的那个窗口：先看谁会先用完，都撑得住就看谁剩得少。</summary>
    public WindowState? Tightest => Windows
        .OrderBy(w => w.Forecast.Outlook switch { Outlook.Exhausted => 0, Outlook.RunsOut => 1, _ => 2 })
        .ThenBy(w => w.Forecast.RunsOutAt ?? DateTimeOffset.MaxValue)
        .ThenBy(w => w.LeftPercent ?? 101)
        .FirstOrDefault();
}

public sealed record BalanceState(Provider Provider, double Amount, string Unit, DateTimeOffset ObservedAt);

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

public sealed record Advice(AdviceKind Kind, Provider? Tool = null, DateTimeOffset? RunsOutAt = null, DateTimeOffset? BackAt = null, Provider? SwitchTo = null);

/// <param name="Unreadable">有以前的读数，但现在问不到的工具。数字照样给出来，只是不拿来算该用谁。</param>
public sealed record Overview(IReadOnlyList<ToolState> Tools, IReadOnlyList<BalanceState> Balances, Advice Advice, DateTimeOffset? UpdatedAt, IReadOnlyList<Provider> Unreadable)
{
    /// <summary>现在问得到的。</summary>
    public IEnumerable<ToolState> Readable => Tools.Where(t => !Unreadable.Contains(t.Provider));

    public static Overview From(IReadOnlyCollection<Reading> history, DateTimeOffset now, Func<Provider, bool>? unreadable = null)
    {
        var byWindow = history.Where(r => r.ObservedAt <= now).ToLookup(r => (r.Provider, r.Window));
        var tools = new List<ToolState>();
        foreach (var provider in Kinds.Metered)
        {
            var windows = Enum.GetValues<WindowKind>().Select(kind => byWindow[(provider, kind)].ToList()).Where(l => l.Count > 0)
                .Select(readings => (Latest: readings.MaxBy(r => r.ObservedAt)!, Readings: readings)).ToList();
            if (windows.Count == 0) continue;
            var seen = windows.Max(w => w.Latest.ObservedAt);
            // 套餐变化后会少一个窗口，比同一工具最新读数旧一天以上的窗口不再显示
            var states = windows.Where(w => seen - w.Latest.ObservedAt < TimeSpan.FromHours(24)).Select(w =>
            {
                var current = w.Latest.At(now);
                return new WindowState(w.Latest.Window, current.UsedShare is { } used ? 100 - used : null, current.Used, current.Limit, current.ResetsAt, Forecaster.Run(w.Readings, now), IsIdle(w.Latest, now));
            }).ToList();
            tools.Add(new(provider, states, seen, now - seen > Reading.StaleAfter, windows.Max(w => LastRise(w.Readings))));
        }
        var balances = Kinds.Prepaid.SelectMany(provider => byWindow[(provider, WindowKind.Balance)].GroupBy(r => r.Unit)
            .Select(group => group.MaxBy(r => r.ObservedAt)!)
            .Where(latest => latest.Balance is not null)
            .Select(latest => new BalanceState(provider, latest.Balance!.Value, latest.Unit ?? "USD", latest.ObservedAt))).ToList();
        var lost = unreadable is null ? [] : tools.Select(t => t.Provider).Where(unreadable).ToList();
        return new(tools, balances, Advisor.Advise(tools.Where(t => !lost.Contains(t.Provider)).ToList(), now), history.Count == 0 ? null : history.Max(r => r.ObservedAt), lost);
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
            return new(AdviceKind.Fine, shown.Provider, null, shown.Tightest?.ResetsAt);
        }
        var window = pressed.Tightest!;
        var exhausted = window.Forecast.Outlook == Outlook.Exhausted;
        var at = exhausted ? now : window.Forecast.RunsOutAt ?? now;
        var next = tools.Where(t => t.Provider != pressed.Provider && UsableAt(t, at)).MaxBy(t => t.Tightest?.LeftPercent ?? 0);
        var kind = next is null ? AdviceKind.Wait : exhausted ? AdviceKind.SwitchNow : AdviceKind.SwitchSoon;
        return new(kind, pressed.Provider, window.Forecast.RunsOutAt, window.ResetsAt, next?.Provider);
    }

    /// <summary>到那一刻还有得用：没有哪个窗口已经用完，也不会在那之后一小时内用完。</summary>
    private static bool UsableAt(ToolState tool, DateTimeOffset at) => tool.Windows.Count > 0 && tool.Windows.All(w => w.Forecast.Outlook switch
    {
        Outlook.Exhausted => w.ResetsAt is { } reset && reset <= at,
        Outlook.RunsOut => w.Forecast.RunsOutAt > at + TimeSpan.FromHours(1),
        _ => (w.LeftPercent ?? 0) >= 5,
    });
}
