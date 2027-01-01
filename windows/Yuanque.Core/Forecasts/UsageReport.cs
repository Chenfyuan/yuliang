using Yuanque.Host;
using Yuanque.Model;

namespace Yuanque.Forecasts;

public enum UsageRange { Today, Week, Month }

/// <summary>柱状图的一根。Parts 的顺序和 <see cref="UsageReport.Providers"/> 一样。</summary>
public sealed record UsageBar(string Label, string Title, IReadOnlyList<long> Parts)
{
    public long Total => Parts.Sum();
}

/// <param name="Busiest">用得最多的连续三个钟头，和它占总数的几成。用得太少时是 null。</param>
public sealed record UsageReport(IReadOnlyList<Provider> Providers, IReadOnlyList<UsageBar> Bars, long Total, long DailyAverage, (int From, double Share)? Busiest)
{
    private static readonly string[] Days = ["周日", "周一", "周二", "周三", "周四", "周五", "周六"];

    public static UsageReport Of(IReadOnlyCollection<Spend> spends, UsageRange range, DateTimeOffset now, TimeZoneInfo? zone = null)
    {
        zone ??= TimeZoneInfo.Local;
        var today = DateOnly.FromDateTime(TimeZoneInfo.ConvertTime(now, zone).DateTime);
        var days = range switch { UsageRange.Today => 1, UsageRange.Week => 7, _ => 30 };
        var first = today.AddDays(1 - days);
        var items = spends.Select(s => (s.Provider, At: TimeZoneInfo.ConvertTime(s.Hour, zone), s.Tokens))
            .Select(s => (s.Provider, Day: DateOnly.FromDateTime(s.At.DateTime), s.At.Hour, s.Tokens)).Where(s => s.Day >= first && s.Day <= today).ToList();
        var providers = Kinds.Metered.Where(p => items.Any(i => i.Provider == p)).ToList();
        IReadOnlyList<long> Parts(Func<(Provider Provider, DateOnly Day, int Hour, long Tokens), bool> match) => providers.Select(p => items.Where(i => i.Provider == p && match(i)).Sum(i => i.Tokens)).ToList();

        var bars = range == UsageRange.Today
            ? Enumerable.Range(0, 24).Select(h => new UsageBar(h % 3 == 0 ? $"{h:00}:00" : "", $"{h:00}:00 到 {h + 1:00}:00", Parts(i => i.Hour == h))).ToList()
            : Enumerable.Range(0, days).Select(d => first.AddDays(d)).Select(day => new UsageBar(
                day == today ? "今天" : range == UsageRange.Week ? Days[(int)day.DayOfWeek] : (today.DayNumber - day.DayNumber) % 5 == 0 ? $"{day.Month}/{day.Day}" : "",
                day == today ? "今天" : $"{day.Month} 月 {day.Day} 日，{Days[(int)day.DayOfWeek]}", Parts(i => i.Day == day))).ToList();

        var total = items.Sum(i => i.Tokens);
        var hours = Enumerable.Range(0, 24).Select(h => items.Where(i => i.Hour == h).Sum(i => i.Tokens)).ToList();
        var best = Enumerable.Range(0, 24).Select(h => (From: h, Tokens: hours[h] + hours[(h + 1) % 24] + hours[(h + 2) % 24])).MaxBy(x => x.Tokens);
        return new(providers, bars, total, total / days, total > 0 ? (best.From, (double)best.Tokens / total) : null);
    }

    /// <summary>“四成”“一半”“全部”。</summary>
    public static string Tenths(double share) => (int)Math.Round(share * 10) switch { >= 10 => "几乎全部", 5 => "一半", <= 1 => "一成", var n => "一二三四五六七八九"[n - 1] + "成" };
}
