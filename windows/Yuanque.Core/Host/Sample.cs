using System.Collections.Immutable;
using Yuanque.Model;
using Yuanque.Parse;

namespace Yuanque.Host;

/// <summary>“先用示例数据看看”用的数字。不存盘，也不和真的读数混在一起。</summary>
public static class Sample
{
    public static AppState State(DateTimeOffset now, Config config)
    {
        var accounts = new[] { Provider.ClaudeCode, Provider.Codex, Provider.Kiro, Provider.OpenRouter, Provider.DeepSeek }.Select(p => new Tracked(p.ToString(), p)).ToList();
        var readings = new List<Reading>();
        void Used(Provider provider, WindowKind kind, DateTimeOffset? reset, params (double MinutesAgo, double Percent)[] points) =>
            readings.AddRange(points.Select(p => new Reading(provider, kind, now.AddMinutes(-p.MinutesAgo), Source.Sample, UsedPercent: p.Percent, ResetsAt: reset)));

        // 上一个 5 小时用完过，这一个照现在的速度也撑不到重置
        Used(Provider.ClaudeCode, WindowKind.FiveHour, now.AddMinutes(-215), (510, 2), (470, 11), (430, 26), (390, 48), (350, 71), (310, 90), (285, 100));
        Used(Provider.ClaudeCode, WindowKind.FiveHour, now.AddMinutes(85), (205, 2), (170, 12), (140, 24), (110, 39), (80, 51), (60, 57), (45, 62), (30, 67.5), (15, 73), (0.5, 78));
        Used(Provider.ClaudeCode, WindowKind.Week, now.AddHours(98), (4000, 4), (2900, 15), (1500, 27), (400, 36), (0.5, 39));
        Used(Provider.Codex, WindowKind.FiveHour, now.AddMinutes(-91), (400, 3), (330, 14), (260, 20), (120, 21));
        Used(Provider.Codex, WindowKind.FiveHour, now.AddMinutes(209), (85, 1), (50, 5), (25, 9), (0.5, 12));
        Used(Provider.Codex, WindowKind.Week, now.AddHours(77), (5000, 6), (3600, 18), (2000, 27), (500, 34), (0.5, 36));
        var month = KiroUsage.NextMonth(now);
        foreach (var (minutes, used) in new (double, double)[] { (8000, 540), (4000, 566), (0.5, 590) })
            readings.Add(new(Provider.Kiro, WindowKind.Month, now.AddMinutes(-minutes), Source.Sample, Used: used, Limit: 1000, Unit: "credits", ResetsAt: month));
        readings.Add(new(Provider.OpenRouter, WindowKind.Balance, now.AddMinutes(-6), Source.Sample, Balance: 12.4, Unit: "USD"));
        readings.Add(new(Provider.DeepSeek, WindowKind.Balance, now.AddMinutes(-6), Source.Sample, Balance: 36.8, Unit: "CNY"));

        var ok = new Link(OkAt: now);
        return new(new Config { Accounts = accounts, Look = config.Look, Alerts = config.Alerts, Back = config.Back })
        {
            Readings = [.. readings.Select(r => r with { Account = r.Provider.ToString() })],
            Claude = ClaudeState.Ready,
            Links = accounts.ToImmutableDictionary(a => a.Id, a => ok with { Plan = a.Provider switch { Provider.ClaudeCode => "Max", Provider.Codex => "Plus", _ => null } }),
            RanOut = [.. new RanOut[] { new(Provider.ClaudeCode, WindowKind.FiveHour, now.AddMinutes(-285)), new(Provider.ClaudeCode, WindowKind.FiveHour, now.AddDays(-2)), new(Provider.ClaudeCode, WindowKind.FiveHour, now.AddDays(-4)), new(Provider.ClaudeCode, WindowKind.FiveHour, now.AddDays(-12)) }.Select(r => r with { Account = r.Provider.ToString() })],
        };
    }

    public static List<Spend> Usage(DateTimeOffset now)
    {
        var spends = new List<Spend>();
        var local = now.ToLocalTime();
        var hour = new DateTimeOffset(local.Year, local.Month, local.Day, local.Hour, 0, 0, local.Offset);
        for (var i = 0; i < 31 * 24; i++)
        {
            var at = hour.AddHours(-i);
            // 白天忙，下午最忙，周末少
            var busy = at.Hour switch { < 9 or > 22 => 0, < 12 => 9, < 14 => 4, < 18 => 21, < 20 => 8, _ => 5 };
            var week = at.DayOfWeek is DayOfWeek.Saturday or DayOfWeek.Sunday ? 0.2 : 1;
            var wave = 0.75 + (at.Day * 7 + at.Hour * 3) % 11 / 20.0;
            if (busy == 0) continue;
            spends.Add(new(Provider.ClaudeCode, at, (long)(busy * week * wave * 11_000)));
            if (at.Hour % 3 != 0) spends.Add(new(Provider.Codex, at, (long)(busy * week * wave * 5_000)));
        }
        return spends;
    }
}
