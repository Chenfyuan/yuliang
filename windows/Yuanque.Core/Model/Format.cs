using System.Globalization;

namespace Yuanque.Model;

/// <summary>时间、日期和数字怎么写，见 docs/文案.md。</summary>
public static class Format
{
    /// <summary>48 分钟、1 小时 26 分、3 天。天以上只说天，够用。</summary>
    public static string Duration(TimeSpan d)
    {
        var minutes = Minutes(d);
        return minutes switch
        {
            < 1 => Words.Say("duration.zero"),
            < 60 => Words.Say("duration.minutes", ("m", minutes)),
            < 24 * 60 when minutes % 60 == 0 => Words.Say("duration.hours", ("h", minutes / 60)),
            < 24 * 60 => Words.Say("duration.hoursMinutes", ("h", minutes / 60), ("m", minutes % 60)),
            _ => Words.Count("duration.days", (int)(minutes / (24 * 60))),
        };
    }

    public static string Weekday(DayOfWeek day) => Words.Say("weekdays").Split(' ')[(int)day];

    /// <summary>1 月 12 日、Jan 12。</summary>
    public static string Date(DateOnly day) => Words.Say("date.monthDay", ("month", Words.Say("months").Split(' ')[day.Month - 1]), ("day", day.Day));

    /// <summary>将来的某一刻。当天只写时刻，明天写“明天 09:00”，一周内写“周一 09:00”，更远只写日子“2 月 1 日”。</summary>
    private static string When(DateTimeOffset at, DateTimeOffset now, TimeZoneInfo? zone)
    {
        var (day, time, days) = Local(at, now, zone);
        return days switch
        {
            <= 0 => Words.Say("when.today", ("time", time)),
            1 => Words.Say("when.tomorrow", ("time", time)),
            < 7 => Words.Say("when.weekday", ("weekday", Weekday(day.DayOfWeek)), ("time", time)),
            _ => Words.Say("when.date", ("date", Date(day))),
        };
    }

    /// <summary>18:03 重置。</summary>
    public static string Resets(DateTimeOffset at, DateTimeOffset now, TimeZoneInfo? zone = null) => Words.Say("resets", ("when", When(at, now, zone)));

    /// <summary>17:40 用完。</summary>
    public static string RunsOut(DateTimeOffset at, DateTimeOffset now, TimeZoneInfo? zone = null) => Words.Say("runsOut", ("when", When(at, now, zone)));

    /// <summary>18:03 又能用。</summary>
    public static string UsableAgain(DateTimeOffset at, DateTimeOffset now, TimeZoneInfo? zone = null) => Words.Say("usableAgain", ("when", When(at, now, zone)));

    /// <summary>过去的某一刻：今天 16:12、昨天 23:40、1 月 2 日 09:00。</summary>
    public static string Past(DateTimeOffset at, DateTimeOffset now, TimeZoneInfo? zone = null)
    {
        var (day, time, days) = Local(at, now, zone);
        return days switch
        {
            >= 0 => Words.Say("past.today", ("time", time)),
            -1 => Words.Say("past.yesterday", ("time", time)),
            _ => Words.Say("past.date", ("date", Date(day)), ("time", time)),
        };
    }

    private static (DateOnly Day, string Time, int Days) Local(DateTimeOffset at, DateTimeOffset now, TimeZoneInfo? zone)
    {
        zone ??= TimeZoneInfo.Local;
        var t = TimeZoneInfo.ConvertTime(at, zone).DateTime;
        var day = DateOnly.FromDateTime(t);
        return (day, t.ToString("HH:mm", CultureInfo.InvariantCulture), day.DayNumber - DateOnly.FromDateTime(TimeZoneInfo.ConvertTime(now, zone).DateTime).DayNumber);
    }

    /// <summary>剩余百分比向下取整，宁可少说；不到 1% 但没用完时显示 1。</summary>
    public static int Percent(double left) => left is > 0 and < 1 ? 1 : (int)Math.Floor(left + 1e-6);

    public static string Money(double amount, string unit)
    {
        var body = (Math.Floor(Math.Abs(amount) * 100 + 0.5) / 100).ToString("0.00", CultureInfo.InvariantCulture);
        var sign = amount < 0 && body != "0.00" ? "-" : "";
        return sign + unit switch
        {
            "USD" => "$" + body,
            "CNY" => "¥" + body,
            _ => $"{body} {unit}",
        };
    }

    /// <summary>数据有多新：刚刚更新、24 分钟前更新。</summary>
    public static string Ago(DateTimeOffset at, DateTimeOffset now) => now - at < TimeSpan.FromMinutes(2) ? Words.Say("updated.now") : Words.Say("updated.ago", ("duration", Duration(now - at)));

    /// <summary>1,112 万、1.2 亿；12.3K、1.2M。看用量知道个大概就够，往下取整。</summary>
    public static string Tokens(long n) => Words.English
        ? n switch
        {
            < 1_000 => Whole(n),
            < 100_000 => Tenth(n, 1_000) + "K",
            < 1_000_000 => Whole(n / 1_000) + "K",
            < 100_000_000 => Tenth(n, 1_000_000) + "M",
            < 1_000_000_000 => Whole(n / 1_000_000) + "M",
            _ => Tenth(n, 1_000_000_000) + "B",
        }
        : n switch
        {
            < 10_000 => Whole(n),
            < 100_000 => Tenth(n, 10_000) + " 万",
            < 100_000_000 => Whole(n / 10_000) + " 万",
            _ => Tenth(n, 100_000_000) + " 亿",
        };

    private static string Whole(long n) => n.ToString("#,0", CultureInfo.InvariantCulture);

    private static string Tenth(long n, long unit) => (n / (unit / 10) / 10m).ToString("#,0.0", CultureInfo.InvariantCulture);

    internal static long Minutes(TimeSpan d) => Math.Max(0, (long)Math.Floor(d.TotalMinutes));
}
