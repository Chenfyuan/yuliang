using Yuanque.Host;
using Yuanque.Model;

namespace Yuanque.Forecasts;

public enum UsageRange { Today, Week, Month }

/// <summary>柱状图的一根。Parts 的顺序和 <see cref="UsageReport.Accounts"/> 一样。</summary>
public sealed record UsageBar(string Label, string Title, IReadOnlyList<long> Parts)
{
    public long Total => Parts.Sum();
}

/// <param name="Busiest">用得最多的连续三个钟头，和它占总数的几成。用得太少时是 null。</param>
public sealed record UsageReport(IReadOnlyList<Who> Accounts, IReadOnlyList<UsageBar> Bars, long Total, long DailyAverage, (int From, double Share)? Busiest)
{
    public static UsageReport Of(IReadOnlyCollection<Spend> spends, UsageRange range, DateTimeOffset now, TimeZoneInfo? zone = null)
    {
        zone ??= TimeZoneInfo.Local;
        var today = DateOnly.FromDateTime(TimeZoneInfo.ConvertTime(now, zone).DateTime);
        var days = range switch { UsageRange.Today => 1, UsageRange.Week => 7, _ => 30 };
        var first = today.AddDays(1 - days);
        var items = spends.Select(s => (s.Who, At: TimeZoneInfo.ConvertTime(s.Hour, zone), s.Tokens))
            .Select(s => (s.Who, Day: DateOnly.FromDateTime(s.At.DateTime), s.At.Hour, s.Tokens)).Where(s => s.Day >= first && s.Day <= today).ToList();
        var accounts = items.Select(i => i.Who).Distinct().Order().ToList();
        IReadOnlyList<long> Parts(Func<(Who Who, DateOnly Day, int Hour, long Tokens), bool> match) => accounts.Select(w => items.Where(i => i.Who == w && match(i)).Sum(i => i.Tokens)).ToList();

        var bars = range == UsageRange.Today
            ? Enumerable.Range(0, 24).Select(h => new UsageBar(h % 3 == 0 ? $"{h:00}:00" : "", Hours(h, h + 1), Parts(i => i.Hour == h))).ToList()
            : Enumerable.Range(0, days).Select(d => first.AddDays(d)).Select(day => new UsageBar(
                day == today ? Words.Say("usage.today") : range == UsageRange.Week ? Format.Weekday(day.DayOfWeek) : (today.DayNumber - day.DayNumber) % 5 == 0 ? $"{day.Month}/{day.Day}" : "",
                day == today ? Words.Say("usage.today") : Words.List(Format.Date(day), Format.Weekday(day.DayOfWeek)), Parts(i => i.Day == day))).ToList();

        var total = items.Sum(i => i.Tokens);
        var hours = Enumerable.Range(0, 24).Select(h => items.Where(i => i.Hour == h).Sum(i => i.Tokens)).ToList();
        var best = Enumerable.Range(0, 24).Select(h => (From: h, Tokens: hours[h] + hours[(h + 1) % 24] + hours[(h + 2) % 24])).MaxBy(x => x.Tokens);
        return new(accounts, bars, total, total / days, total > 0 ? (best.From, (double)best.Tokens / total) : null);
    }

    /// <summary>09:00 到 12:00。</summary>
    public static string Hours(int from, int to) => Words.Say("usage.hours", ("from", $"{from:00}:00"), ("to", $"{to:00}:00"));

    /// <summary>“四成”“一半”“几乎全部”，英文是 40%、half、almost all。</summary>
    public static string Tenths(double share) => Words.Say("usage.tenths").Split('|')[Math.Clamp((int)Math.Round(share * 10, MidpointRounding.AwayFromZero), 1, 10) - 1];
}
