using Yuliang.Model;

namespace Yuliang.Forecasts;

public enum Outlook
{
    /// <summary>已经用完。</summary>
    Exhausted,
    /// <summary>按现在的速度，重置前会用完。</summary>
    RunsOut,
    /// <summary>撑得到重置。</summary>
    Lasts,
    /// <summary>数据不够，不猜。</summary>
    Unknown,
}

public sealed record Forecast(Outlook Outlook, DateTimeOffset? RunsOutAt = null, double? PercentPerHour = null);

public static class Forecaster
{
    private readonly record struct Span(TimeSpan Lookback, TimeSpan HalfLife, TimeSpan Minimum);

    private static Span SpanOf(WindowKind kind) => kind switch
    {
        WindowKind.FiveHour => new(TimeSpan.FromMinutes(60), TimeSpan.FromMinutes(20), TimeSpan.FromMinutes(5)),
        WindowKind.Week => new(TimeSpan.FromDays(2), TimeSpan.FromDays(1), TimeSpan.FromHours(3)),
        _ => new(TimeSpan.FromDays(7), TimeSpan.FromDays(3), TimeSpan.FromHours(12)),
    };

    /// <summary>history 是同一工具、同一窗口的读数，顺序不限。</summary>
    public static Forecast Run(IReadOnlyCollection<Reading> history, DateTimeOffset now)
    {
        if (history.Where(r => r.ObservedAt <= now).MaxBy(r => r.ObservedAt) is not { } latest) return new(Outlook.Unknown);
        var current = latest.At(now);
        if (current.UsedShare is not { } used) return new(Outlook.Unknown);
        if (used >= 100) return new(Outlook.Exhausted, latest.ObservedAt);
        // 窗口刚重置过，旧速度不再适用
        if (latest.ResetsAt is not null && current.ResetsAt is null) return new(Outlook.Lasts, null, 0);

        if ((RecentRate(history, latest, now) ?? AverageRate(latest, now)) is not { } rate) return new(Outlook.Unknown);
        if (rate < 0.01) return new(Outlook.Lasts, null, 0);
        var runsOut = now + TimeSpan.FromMilliseconds(Math.Round((100 - used) / rate * 3_600_000));
        if (current.ResetsAt is not { } reset) return new(Outlook.Unknown, null, rate);
        return runsOut < reset ? new(Outlook.RunsOut, runsOut, rate) : new(Outlook.Lasts, null, rate);
    }

    /// <summary>
    /// 最近一段时间的加权平均速度，越近的权重越大，单位是百分点每小时。
    /// 最后一次读数到现在没有新数据，说明没在用，这段按零消耗算进去。
    /// </summary>
    private static double? RecentRate(IEnumerable<Reading> history, Reading latest, DateTimeOffset now)
    {
        var span = SpanOf(latest.Window);
        var points = history.Where(r => r.ObservedAt <= now && SameWindow(r, latest) && r.UsedShare is not null).OrderBy(r => r.ObservedAt).ToList();
        // 多取一个回看期之前的点，否则第一段消耗会丢
        var recent = points.Skip(Math.Max(0, points.FindLastIndex(r => now - r.ObservedAt >= span.Lookback))).ToList();
        if (recent.Count < 2 || now - recent[0].ObservedAt < span.Minimum) return null;

        double spent = 0, hours = 0;
        void Add(DateTimeOffset start, DateTimeOffset end, double percent)
        {
            var begin = start > now - span.Lookback ? start : now - span.Lookback;
            var length = end - begin;
            if (length <= TimeSpan.Zero) return;
            var share = length / (end - start);
            var weight = Math.Pow(0.5, (now - (begin + length / 2)) / span.HalfLife);
            spent += Math.Max(0, percent) * share * weight;
            hours += length.TotalHours * weight;
        }
        for (var i = 1; i < recent.Count; i++)
        {
            var (a, b) = (recent[i - 1], recent[i]);
            if (b.ObservedAt > a.ObservedAt) Add(a.ObservedAt, b.ObservedAt, b.UsedShare!.Value - a.UsedShare!.Value);
        }
        Add(recent[^1].ObservedAt, now, 0);
        return hours > 0 ? spent / hours : null;
    }

    /// <summary>样本不够时，用整个窗口到目前为止的平均速度。窗口刚开始的一成时间里不猜。</summary>
    private static double? AverageRate(Reading latest, DateTimeOffset now)
    {
        if (latest.Window.Length() is not { } length || latest.ResetsAt is not { } reset) return null;
        var elapsed = now - (reset - length);
        return elapsed < length / 10 ? null : latest.UsedShare!.Value / elapsed.TotalHours;
    }

    /// <summary>重置时间相差几分钟以内算同一个窗口，各家给的时间会抖动。</summary>
    private static bool SameWindow(Reading a, Reading b) =>
        a.ResetsAt is { } x && b.ResetsAt is { } y ? (x - y).Duration() < TimeSpan.FromMinutes(10) : a.ResetsAt is null && b.ResetsAt is null;
}
