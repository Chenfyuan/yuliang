using Yuliang.Forecasts;
using static Yuliang.Model.Provider;
using static Yuliang.Model.WindowKind;
using static Yuliang.Tests.Samples;

namespace Yuliang.Tests;

public class ForecastTests
{
    /// <summary>每 5 分钟一个点，匀速用到 end。</summary>
    private static List<Reading> Steady(double end, double perHour, TimeSpan resetsIn) =>
        Enumerable.Range(0, 13).Select(i => Of(ClaudeCode, FiveHour, end - perHour * (i * 5) / 60, Min(i * 5), resetsIn)).ToList();

    private static readonly List<Reading> CodexOk = [Of(Codex, FiveHour, 12, Min(40), Min(210)), Of(Codex, Week, 36, Min(40), Days(3))];

    [Fact]
    public void SteadyUseRunsOutOnTime()
    {
        var f = Forecaster.Run(Steady(78, 22, Min(86)), Now);
        Assert.Equal(Outlook.RunsOut, f.Outlook);
        Assert.Equal(22.0, f.PercentPerHour!.Value, 0.01);
        Assert.Equal(60.0, (f.RunsOutAt!.Value - Now).TotalMinutes, 0.1);
    }

    [Fact]
    public void LastsWhenResetComesFirst() => Assert.Equal(Outlook.Lasts, Forecaster.Run(Steady(78, 22, Min(50)), Now).Outlook);

    [Fact]
    public void RecentBurstWeighsMoreThanOldOne()
    {
        List<Reading> calmThenBusy = [Of(ClaudeCode, FiveHour, 10, Min(60), Hours(3)), Of(ClaudeCode, FiveHour, 10, Min(20), Hours(3)), Of(ClaudeCode, FiveHour, 30, Min(0), Hours(3))];
        List<Reading> busyThenCalm = [Of(ClaudeCode, FiveHour, 10, Min(60), Hours(3)), Of(ClaudeCode, FiveHour, 30, Min(40), Hours(3)), Of(ClaudeCode, FiveHour, 30, Min(0), Hours(3))];
        Assert.True(Forecaster.Run(calmThenBusy, Now).PercentPerHour > 2 * Forecaster.Run(busyThenCalm, Now).PercentPerHour);
    }

    [Fact]
    public void IdleTimeSlowsTheForecast() => Assert.True(Forecaster.Run(Steady(78, 22, Hours(4)), Now + Min(30)).PercentPerHour < 15);

    [Fact]
    public void UsageFromPreviousWindowDoesNotCount()
    {
        // 9 分钟用了 1 个百分点，约每小时 6.7；上个窗口的 97% 不能混进来
        List<Reading> history = [Of(ClaudeCode, FiveHour, 97, Min(50), Min(-10)), Of(ClaudeCode, FiveHour, 1, Min(9), Min(290)), Of(ClaudeCode, FiveHour, 2, Min(0), Min(290))];
        Assert.Equal(6.7, Forecaster.Run(history, Now).PercentPerHour!.Value, 0.1);
    }

    [Fact]
    public void SingleReadingUsesWindowAverage()
    {
        var f = Forecaster.Run([Of(ClaudeCode, FiveHour, 78, resetsIn: Min(86))], Now);
        Assert.Equal(Outlook.RunsOut, f.Outlook);
        Assert.InRange((f.RunsOutAt!.Value - Now).TotalMinutes, 59, 62);
    }

    [Fact]
    public void TooEarlyToGuess()
    {
        Assert.Equal(Outlook.Unknown, Forecaster.Run([Of(ClaudeCode, FiveHour, 3, resetsIn: Min(290))], Now).Outlook);
        Assert.Equal(Outlook.Unknown, Forecaster.Run([], Now).Outlook);
    }

    [Fact]
    public void ExhaustedAndResetPassed()
    {
        Assert.Equal(Outlook.Exhausted, Forecaster.Run([Of(ClaudeCode, FiveHour, 100, resetsIn: Min(30))], Now).Outlook);
        var stale = Of(ClaudeCode, FiveHour, 100, Hours(2), Min(-5));
        Assert.Equal(Outlook.Lasts, Forecaster.Run([stale], Now).Outlook);
        Assert.Equal(100, Overview.From([stale], Now).Tools.Single().Windows.Single().LeftPercent);
    }

    [Fact]
    public void SuggestsSwitchingToTheToolWithMostLeft()
    {
        var o = Overview.From([.. Steady(78, 22, Min(86)), .. CodexOk, Of(Kiro, Month, 59, Min(50), Days(17))], Now);
        Assert.Equal((AdviceKind.SwitchSoon, ClaudeCode, Codex), (o.Advice.Kind, o.Advice.Tool, o.Advice.SwitchTo));
        Assert.Equal(Now + Min(86), o.Advice.BackAt);
    }

    /// <summary>Kiro 这个月早用完了，但你在用的是 Claude，首屏应该说 Claude。</summary>
    [Fact]
    public void HeadlineFollowsTheToolInUse()
    {
        var o = Overview.From(
        [
            Of(ClaudeCode, FiveHour, 20, Min(40), Hours(2)), Of(ClaudeCode, FiveHour, 25, Min(20), Hours(2)),
            Of(Kiro, Month, 100, Min(60), Days(17)), Of(Kiro, Month, 100, Min(1), Days(17)), Of(Codex, Week, 36, Min(1), Days(3)),
        ], Now);
        Assert.Equal((AdviceKind.Fine, ClaudeCode), (o.Advice.Kind, o.Advice.Tool));
        var h = Headline.Of(o, Now);
        Assert.Equal(("Claude Code 还剩 75%", "按现在的速度，撑得到重置。"), (h.Line, h.Detail));
    }

    [Fact]
    public void HeadlineWording()
    {
        static (string, string) Line(params Reading[] r)
        {
            var h = Headline.Of(Overview.From(r, Now), Now, Singapore);
            return (h.Line, h.Detail);
        }
        var soon = Steady(78, 22, Min(86));
        Assert.Equal(("Claude Code 还能用 1 小时", "15:20 用完，15:46 重置。中间先换 Codex。"), Line([.. soon, .. CodexOk]));
        Assert.Equal(("Claude Code 还能用 1 小时", "15:20 用完，15:46 重置。"), Line([.. soon]));
        Assert.Equal(("Claude Code 用完了，还要等 1 小时 26 分", "15:46 重置。现在先用 Codex。"), Line([Of(ClaudeCode, FiveHour, 100, resetsIn: Min(86)), .. CodexOk]));
        Assert.Equal("还没有额度数据", Line().Item1);
    }

    /// <summary>不用操心时只说一句话，快用完时才放大数字。</summary>
    [Fact]
    public void CalmUntilItMatters()
    {
        static (string?, string) Calm(params Reading[] r)
        {
            var h = Headline.Of(Overview.From(r, Now), Now, Singapore);
            return (h.Calm, h.Detail);
        }
        Assert.Equal(("额度是满的", "还没开始用。用起来以后，这里会告诉你几点用完。"), Calm(Of(Codex, FiveHour, 0, default, Hours(5)), Of(Codex, Week, 0, default, Days(7))));
        Assert.Equal(("额度够用", "再用一会儿，就能估出几点用完。"), Calm(Of(ClaudeCode, FiveHour, 3, default, Hours(4.9))));
        Assert.Equal(("额度够用", "按现在的速度，撑得到重置。"), Calm(Of(ClaudeCode, FiveHour, 30, default, Hours(1))));
        Assert.Null(Calm(Of(ClaudeCode, FiveHour, 85, default, Hours(4.9))).Item1);
        Assert.Null(Calm([.. Steady(78, 22, Min(86))]).Item1);
        Assert.Equal("还没有额度数据", Calm().Item1);
    }

    /// <summary>一点没用过时，服务端给的重置时间是“现在起满一个窗口”，不是真的倒计时。</summary>
    [Fact]
    public void UntouchedWindowIsNotCounting()
    {
        static bool Idle(Reading r, TimeSpan later = default) => Overview.From([r], Now + later).Tools.Single().Windows.Single().Idle;
        Assert.True(Idle(Of(Codex, FiveHour, 0, default, Hours(5))));
        Assert.True(Idle(Of(Codex, Week, 0, default, Days(7)), Min(9)));
        Assert.True(Idle(Of(ClaudeCode, FiveHour, 0)));
        Assert.False(Idle(Of(Codex, FiveHour, 0, default, Hours(4))));
        Assert.False(Idle(Of(Codex, FiveHour, 2, default, Hours(5))));
        Assert.True(Idle(Of(Codex, FiveHour, 60, default, Hours(1)), Hours(2)));
    }

    [Fact]
    public void ExhaustedMeansSwitchNow()
    {
        var o = Overview.From([Of(ClaudeCode, FiveHour, 100, resetsIn: Min(30)), .. CodexOk], Now);
        Assert.Equal((AdviceKind.SwitchNow, Codex), (o.Advice.Kind, o.Advice.SwitchTo));
    }

    [Fact]
    public void WaitsWhenNothingElseIsLeft()
    {
        var o = Overview.From([Of(ClaudeCode, FiveHour, 100, resetsIn: Min(30)), Of(Codex, Week, 100, resetsIn: Days(2))], Now);
        Assert.Equal(AdviceKind.Wait, o.Advice.Kind);
        Assert.Null(o.Advice.SwitchTo);
    }

    [Fact]
    public void EmptyAndFine()
    {
        Assert.Equal(AdviceKind.Empty, Overview.From([], Now).Advice.Kind);
        Assert.Equal(AdviceKind.Fine, Overview.From([Of(Codex, Week, 20, resetsIn: Days(2))], Now).Advice.Kind);
    }

    [Fact]
    public void WeeklyExhaustionBeatsHealthyFiveHourWindow()
    {
        var o = Overview.From([Of(ClaudeCode, FiveHour, 10, resetsIn: Hours(2)), Of(ClaudeCode, Week, 100, resetsIn: Days(2)), .. CodexOk], Now);
        Assert.Equal(Week, o.Tools[0].Tightest!.Kind);
        Assert.Equal(Now + Days(2), o.Advice.BackAt);
    }

    [Fact]
    public void EachAlertLevelFiresOnce()
    {
        static (AlertMemory, int?) Step(AlertMemory m, double used, double later = 0)
        {
            var (next, fired) = AlertEngine.Evaluate(m, [Of(ClaudeCode, FiveHour, used, resetsIn: Hours(1))], Now + Min(later));
            return (next, fired.SingleOrDefault()?.Level);
        }
        var (m, level) = Step(AlertMemory.None, 79); Assert.Null(level);
        (m, level) = Step(m, 81); Assert.Equal(80, level);
        (m, level) = Step(m, 84); Assert.Null(level);
        (m, level) = Step(m, 100); Assert.Equal(100, level);
        (m, level) = Step(m, 100, 61); Assert.Equal(0, level);
        (_, level) = Step(m, 100, 62); Assert.Null(level);
    }

    [Fact]
    public void AlertSaysWhatIsReallyLeft()
    {
        var readings = new[] { Of(ClaudeCode, FiveHour, 88, resetsIn: Hours(1)) }.Concat(CodexOk).ToList();
        var (_, fired) = AlertEngine.Evaluate(AlertMemory.None, readings, Now);
        var (title, text) = AlertEngine.Describe(fired.Single(), Overview.From(readings, Now), Now, Singapore);
        Assert.Equal("Claude Code 的 5 小时额度只剩 12%", title);
        Assert.StartsWith("15:20 重置。", text);
    }

    [Fact]
    public void Formatting()
    {
        Assert.Equal(["48 分钟", "1 小时 26 分", "2 小时", "3 天"], new[] { Min(48), Min(86), Hours(2), Hours(77) }.Select(Format.Duration));
        Assert.Equal("15:46", Format.Clock(Now + Min(86), Now, Singapore));
        Assert.Equal("明天 00:20", Format.Clock(Now + Hours(10), Now, Singapore));
        Assert.Equal("2 月 1 日 08:00", Format.Clock(new(2027, 2, 1, 0, 0, 0, TimeSpan.Zero), Now, Singapore));
        Assert.Equal(("$12.40", "¥36.80"), (Format.Money(12.4, "USD"), Format.Money(36.8, "CNY")));
        Assert.Equal([22, 1, 0, 100], new[] { 22.0, 0.4, 0.0, 100.0 }.Select(Format.Percent));
    }
}
