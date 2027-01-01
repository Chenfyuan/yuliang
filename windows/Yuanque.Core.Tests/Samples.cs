namespace Yuanque.Tests;

internal static class Samples
{
    public static readonly DateTimeOffset Now = new(2027, 1, 15, 6, 20, 0, TimeSpan.Zero);
    public static readonly TimeZoneInfo Singapore = TimeZoneInfo.CreateCustomTimeZone("sg", TimeSpan.FromHours(8), "sg", "sg");

    public static TimeSpan Min(double n) => TimeSpan.FromMinutes(n);
    public static TimeSpan Hours(double n) => TimeSpan.FromHours(n);
    public static TimeSpan Days(double n) => TimeSpan.FromDays(n);

    public static Reading Of(Provider provider, WindowKind window, double used, TimeSpan ago = default, TimeSpan? resetsIn = null) =>
        new(provider, window, Now - ago, Source.Sample, UsedPercent: used, ResetsAt: Now + resetsIn);
}
