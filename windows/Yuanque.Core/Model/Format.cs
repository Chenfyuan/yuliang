using System.Globalization;

namespace Yuanque.Model;

public static class Format
{
    /// <summary>48 分钟、1 小时 26 分、3 天。天以上只说天，够用。</summary>
    public static string Duration(TimeSpan d)
    {
        var minutes = Minutes(d);
        return minutes switch
        {
            < 1 => "不到 1 分钟",
            < 60 => $"{minutes} 分钟",
            < 24 * 60 => minutes % 60 == 0 ? $"{minutes / 60} 小时" : $"{minutes / 60} 小时 {minutes % 60} 分",
            _ => $"{minutes / (24 * 60)} 天",
        };
    }

    private static readonly string[] Weekdays = ["周日", "周一", "周二", "周三", "周四", "周五", "周六"];

    /// <summary>当天只写时刻，明天写“明天 09:00”，一周内写“周一 09:00”，更远只写日子“2 月 1 日”。</summary>
    /// <param name="then">跟在后面的词，比如“重置”。数字和汉字之间空一格。</param>
    public static string Clock(DateTimeOffset at, DateTimeOffset now, TimeZoneInfo? zone = null, string then = "")
    {
        zone ??= TimeZoneInfo.Local;
        var t = TimeZoneInfo.ConvertTime(at, zone);
        var time = t.ToString("HH:mm", CultureInfo.InvariantCulture);
        var days = DateOnly.FromDateTime(t.DateTime).DayNumber - DateOnly.FromDateTime(TimeZoneInfo.ConvertTime(now, zone).DateTime).DayNumber;
        var gap = then == "" ? "" : " ";
        return days switch
        {
            <= 0 => time + gap,
            1 => $"明天 {time}{gap}",
            < 7 => $"{Weekdays[(int)t.DayOfWeek]} {time}{gap}",
            _ => $"{t.Month} 月 {t.Day} 日",
        } + then;
    }

    /// <summary>过去的某一刻：今天 16:12、昨天 23:40、1 月 2 日 09:00。</summary>
    public static string Past(DateTimeOffset at, DateTimeOffset now, TimeZoneInfo? zone = null)
    {
        zone ??= TimeZoneInfo.Local;
        var t = TimeZoneInfo.ConvertTime(at, zone);
        var time = t.ToString("HH:mm", CultureInfo.InvariantCulture);
        var days = DateOnly.FromDateTime(TimeZoneInfo.ConvertTime(now, zone).DateTime).DayNumber - DateOnly.FromDateTime(t.DateTime).DayNumber;
        return days switch { 0 => $"今天 {time}", 1 => $"昨天 {time}", _ => $"{t.Month} 月 {t.Day} 日 {time}" };
    }

    /// <summary>剩余百分比向下取整，宁可少说；不到 1% 但没用完时显示 1。</summary>
    public static int Percent(double left) => left is > 0 and < 1 ? 1 : (int)Math.Floor(left + 1e-6);

    public static string Money(double amount, string unit)
    {
        var body = (Math.Floor(amount * 100 + 0.5) / 100).ToString("0.00", CultureInfo.InvariantCulture);
        return unit switch
        {
            "USD" => "$" + body,
            "CNY" => "¥" + body,
            _ => $"{body} {unit}",
        };
    }

    /// <summary>数据有多新：刚刚更新、24 分钟前更新。</summary>
    public static string Ago(DateTimeOffset at, DateTimeOffset now) => now - at < TimeSpan.FromMinutes(2) ? "刚刚更新" : $"{Duration(now - at)}前更新";

    /// <summary>1,112 万、1.2 亿。看用量知道个大概就够。</summary>
    public static string Tokens(long n) => n switch
    {
        < 10_000 => n.ToString("#,0", CultureInfo.InvariantCulture),
        < 100_000 => (n / 10_000.0).ToString("0.0", CultureInfo.InvariantCulture) + " 万",
        < 100_000_000 => (n / 10_000).ToString("#,0", CultureInfo.InvariantCulture) + " 万",
        _ => (n / 100_000_000.0).ToString("0.0", CultureInfo.InvariantCulture) + " 亿",
    };

    internal static long Minutes(TimeSpan d) => Math.Max(0, (long)Math.Floor(d.TotalMinutes));
}
