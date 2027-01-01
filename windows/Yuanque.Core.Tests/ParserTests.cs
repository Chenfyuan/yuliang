using Yuanque.Parse;
using static Yuanque.Tests.Samples;

namespace Yuanque.Tests;

public class ParserTests
{
    private static DateTimeOffset At(string iso) => DateTimeOffset.Parse(iso, System.Globalization.CultureInfo.InvariantCulture);

    [Fact]
    public void ClaudeReadsBothWindows()
    {
        var got = ClaudeStatusLine.Parse("""{"session_id":"abc","cwd":"/secret/path","model":{"id":"x"},"rate_limits":{"five_hour":{"used_percentage":23.5,"resets_at":1738425600},"seven_day":{"used_percentage":41.2,"resets_at":1738857600}}}""", Now);
        Assert.Equal([WindowKind.FiveHour, WindowKind.Week], got.Select(r => r.Window));
        Assert.Equal(23.5, got[0].UsedPercent);
        Assert.Equal(DateTimeOffset.FromUnixTimeSeconds(1738425600), got[0].ResetsAt);
    }

    [Theory]
    [InlineData("""{"model":{"id":"x"}}""")]
    [InlineData("""{"rate_limits":null}""")]
    [InlineData("""{"rate_limits":{"five_hour":{"used_percentage":null}}}""")]
    [InlineData("not json")]
    [InlineData("")]
    public void ClaudeWithoutLimitsGivesNothing(string json) => Assert.Empty(ClaudeStatusLine.Parse(json, Now));

    [Fact]
    public void ClaudeOneWindowMissing()
    {
        var got = ClaudeStatusLine.Parse("""{"rate_limits":{"seven_day":{"used_percentage":8}}}""", Now).Single();
        Assert.Equal(WindowKind.Week, got.Window);
        Assert.Null(got.ResetsAt);
    }

    [Fact]
    public void CodexLogLine()
    {
        var got = CodexUsage.ParseLogLine("""{"type":"event_msg","timestamp":"2026-03-28T15:01:00Z","payload":{"type":"token_count","info":{},"rate_limits":{"limit_id":"codex","primary":{"used_percent":9.0,"window_minutes":300,"resets_at":1774686045},"secondary":{"used_percent":14.0,"window_minutes":10080,"resets_at":1775186466},"plan_type":"plus"}}}""");
        Assert.Equal([(WindowKind.FiveHour, 9.0), (WindowKind.Week, 14.0)], got.Select(r => (r.Window, r.UsedPercent!.Value)));
        Assert.Equal(At("2026-03-28T15:01:00Z"), got[0].ObservedAt);
    }

    [Fact]
    public void CodexIgnoresModelSpecificLimit() =>
        Assert.Empty(CodexUsage.ParseLogLine("""{"timestamp":"2026-03-28T15:01:00Z","payload":{"type":"token_count","rate_limits":{"limit_id":"codex_bengalfox","primary":{"used_percent":0.0,"window_minutes":300}}}}"""));

    /// <summary>Pro 目前没有 5 小时限制，周额度会出现在 primary 里。</summary>
    [Fact]
    public void CodexWeeklyOnlyPlanIsNotMistakenForFiveHours() =>
        Assert.Equal(WindowKind.Week, CodexUsage.ParseLogLine("""{"timestamp":"2026-03-28T15:01:00Z","payload":{"type":"token_count","rate_limits":{"primary":{"used_percent":36.0,"window_minutes":10080,"resets_at":1775186466},"secondary":null}}}""").Single().Window);

    [Fact]
    public void CodexOldLogWithRelativeReset() =>
        Assert.Equal(At("2025-10-01T00:10:00Z"), CodexUsage.ParseLogLine("""{"timestamp":"2025-10-01T00:00:00Z","payload":{"type":"token_count","rate_limits":{"primary":{"used_percent":5.0,"window_minutes":299,"resets_in_seconds":600}}}}""").Single().ResetsAt);

    [Fact]
    public void CodexAppServer()
    {
        const string json = """{"id":2,"result":{"ordinaryUsageAllowed":null,"rateLimits":{"limitId":"codex","primary":{"usedPercent":12,"windowDurationMins":300,"resetsAt":1774686045},"secondary":{"usedPercent":36,"windowDurationMins":10080,"resetsAt":1775186466}}}}""";
        Assert.Equal([12, 36], CodexUsage.ParseRateLimits(json, Now).Select(r => r.UsedPercent!.Value));
        Assert.Empty(CodexUsage.ParseRateLimits("""{"id":2,"error":{"code":-32600,"message":"no"}}""", Now));
        // 没给出用了多少就当没读到，不能当成一点没用
        Assert.Empty(CodexUsage.ParseRateLimits("""{"id":2,"result":{"rateLimits":{"primary":{"windowDurationMins":300},"secondary":null}}}""", Now));
        Assert.Empty(CodexUsage.ParseRateLimits("""{"id":2,"result":{"rateLimits":{"primary":{"usedPercent":null,"windowDurationMins":300}}}}""", Now));
        Assert.Equal(0, CodexUsage.ParseRateLimits("""{"id":2,"result":{"rateLimits":{"primary":{"usedPercent":0,"windowDurationMins":300}}}}""", Now).Single().UsedPercent);
        Assert.Equal(2, CodexUsage.ReplyId(json));
        Assert.Null(CodexUsage.ReplyId("""{"id":2,"method":"something/asked"}"""));
    }

    [Fact]
    public void PlanNames()
    {
        Assert.Equal("Max", Plans.OfClaude("""{"loggedIn":true,"authMethod":"claude.ai","subscriptionType":"max"}"""));
        Assert.Null(Plans.OfClaude("""{"loggedIn":true,"subscriptionType":"something_new"}"""));
        Assert.Null(Plans.OfClaude("broken"));
        Assert.Equal("Plus", Plans.OfCodex("""{"id":2,"result":{"rateLimits":{"planType":"plus","primary":{"usedPercent":1}}}}"""));
        Assert.Null(Plans.OfCodex("""{"id":2,"result":{}}"""));
    }

    [Fact]
    public void KiroBoxOutput()
    {
        var got = KiroUsage.Parse("\u001B[38;5;141m┃ Monthly credits:\u001B[0m ┃\n┃ ████ 58% (resets on 02/01) ┃\n┃   (588.00 of 1,000 covered in plan)  ┃\n┃ Bonus credits: ┃\n┃ 3.00/100 credits used, expires in 88 days ┃", Now).Single();
        Assert.Equal((588.0, 1000.0), (got.Used, got.Limit));
        Assert.Equal(58.8, got.UsedShare!.Value, 1e-9);
        Assert.Equal(At("2027-02-01T00:00:00Z"), got.ResetsAt);
    }

    [Theory]
    [InlineData("Plan: Kiro Credit Pooling\nCredits used: 0.59 · Resets tomorrow, 5:30 AM")]
    [InlineData("(3.00 of 999999 covered in plan)")]
    public void KiroWithoutLimitGivesNothing(string output) => Assert.Empty(KiroUsage.Parse(output, Now));

    [Fact]
    public void KiroResetFallsBackToFirstOfNextMonth()
    {
        Assert.Equal(At("2027-02-01T00:00:00Z"), KiroUsage.Parse("(1.00 of 50 covered in plan)", Now).Single().ResetsAt);
        Assert.Equal(At("2027-01-01T00:00:00Z"), KiroUsage.NextMonth(At("2026-12-31T23:59:00Z")));
    }

    [Fact]
    public void BalancesFromBothServices()
    {
        Assert.Equal(74.5, Balances.ParseOpenRouter("""{"data":{"label":"k","limit":100,"limit_remaining":74.5,"usage":25.5}}""", Now).Single().Balance);
        Assert.Empty(Balances.ParseOpenRouter("""{"data":{"limit":null,"limit_remaining":null}}""", Now));
        var wallet = Balances.ParseDeepSeek("""{"is_available":true,"balance_infos":[{"currency":"CNY","total_balance":"110.00","granted_balance":"10.00","topped_up_balance":"100.00"},{"currency":"USD","total_balance":"0.00"}]}""", Now).Single();
        Assert.Equal((Provider.DeepSeek, 110.0, "CNY"), (wallet.Provider, wallet.Balance, wallet.Unit));
    }
}
