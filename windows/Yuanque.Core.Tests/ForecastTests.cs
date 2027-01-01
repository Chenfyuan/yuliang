using Yuanque.Forecasts;
using static Yuanque.Model.Provider;
using static Yuanque.Model.WindowKind;
using static Yuanque.Tests.Samples;

namespace Yuanque.Tests;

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
        Assert.Equal(("Claude Code 够用", "Claude Code 的 5 小时额度还剩 75%，按现在的速度撑得到重置。"), (h.Title, h.Detail));
    }

    [Fact]
    public void HeadlineWording()
    {
        static (string, string) Line(params Reading[] r)
        {
            var h = Headline.Of(Overview.From(r, Now), Now, Singapore);
            return (h.Title, h.Detail);
        }
        var soon = Steady(78, 22, Min(86));
        Assert.Equal(("Claude Code 还能用 1 小时", "15:20 用完，15:46 重置。中间先换 Codex。"), Line([.. soon, .. CodexOk]));
        Assert.Equal(("Claude Code 还能用 1 小时", "15:20 用完，15:46 重置。"), Line([.. soon]));
        Assert.Equal(("Claude Code 用完了，还要等 1 小时 26 分", "15:46 重置。现在先用 Codex。"), Line([Of(ClaudeCode, FiveHour, 100, resetsIn: Min(86)), .. CodexOk]));
        Assert.Equal("还没有额度数据", Line().Item1);
    }

    /// <summary>不用操心时说够用，顺便说还剩多少。</summary>
    [Fact]
    public void CalmUntilItMatters()
    {
        static (string, string) Calm(params Reading[] r)
        {
            var h = Headline.Of(Overview.From(r, Now), Now, Singapore);
            return (h.Title, h.Detail);
        }
        Assert.Equal(("额度是满的", "还没开始用。用起来以后，这里会告诉你几点用完。"), Calm(Of(Codex, FiveHour, 0, default, Hours(5)), Of(Codex, Week, 0, default, Days(7))));
        Assert.Equal(("额度够用", "Claude Code 的 5 小时额度还剩 97%，再用一会儿就能估出几点用完。"), Calm(Of(ClaudeCode, FiveHour, 3, default, Hours(4.9))));
        Assert.Equal(("额度够用", "Claude Code 的 5 小时额度还剩 70%，按现在的速度撑得到重置。"), Calm(Of(ClaudeCode, FiveHour, 30, default, Hours(1))));
        Assert.Equal(("Claude Code 还剩 15%", "再用一会儿，就能估出几点用完。"), Calm(Of(ClaudeCode, FiveHour, 85, default, Hours(4.9))));
    }

    /// <summary>平时用的那个问不到时，说眼下能用哪个；只有它一个时，直说问不到。</summary>
    [Fact]
    public void SaysWhatCannotBeRead()
    {
        static (string, string) Line(params Reading[] r)
        {
            var h = Headline.Of(Overview.From(r, Now, p => p == ClaudeCode), Now, Singapore);
            return (h.Title, h.Detail);
        }
        var claude = Steady(78, 22, Min(86));
        Assert.Equal(("先用 Codex，每周额度还剩 64%", "Claude Code 的额度暂时问不到。"), Line([.. claude, .. CodexOk]));
        Assert.Equal(("Claude Code 的额度暂时问不到", "下面是上次读到的数字。"), Line([.. claude]));
        Assert.Equal([Codex], Overview.From([.. claude, .. CodexOk], Now, p => p == ClaudeCode).Readable.Select(t => t.Who.Provider));
    }

    [Fact]
    public void TimelineShowsGapsBetweenRunningOutAndReset()
    {
        static List<(double, double, StretchKind)> Lane(params Reading[] r) => Timeline.Of(Overview.From(r, Now), Now, Singapore).Lanes[0].Stretches.Select(x => (Math.Round(x.From * 360), Math.Round(x.To * 360), x.Kind)).ToList();
        Assert.Equal([(0, 60, StretchKind.Tight), (60, 86, StretchKind.Gone), (86, 360, StretchKind.Free)], Lane([.. Steady(78, 22, Min(86))]));
        Assert.Equal([(0, 30, StretchKind.Gone), (30, 360, StretchKind.Free)], Lane(Of(ClaudeCode, FiveHour, 100, resetsIn: Min(30))));
        Assert.Equal([(0, 360, StretchKind.Gone)], Lane(Of(ClaudeCode, FiveHour, 100, resetsIn: Min(30)), Of(ClaudeCode, Week, 100, resetsIn: Days(2))));
        Assert.Equal([(0, 360, StretchKind.Free)], Lane(Of(Codex, Week, 10, resetsIn: Days(2))));
        var t = Timeline.Of(Overview.From([.. Steady(78, 22, Min(86)), .. CodexOk], Now), Now, Singapore);
        Assert.Equal(["Claude Code：15:20 用完，15:46 又能用", "Codex：接下来 6 小时都能用"], t.Lanes.Select(l => l.Spoken));
        Assert.Equal([("16:00", 100), ("18:00", 220), ("20:00", 340)], t.Ticks.Select(x => (x.Text, (int)Math.Round(x.At * 360))));
    }

    [Fact]
    public void TrendDropsToZeroAndJumpsBackOnReset()
    {
        var old = Of(ClaudeCode, FiveHour, 90, Hours(3), -Hours(2));
        var points = Trend.Of([Of(ClaudeCode, FiveHour, 40, Hours(6), -Hours(2)), old, Of(ClaudeCode, FiveHour, 10, Hours(1), Hours(3))], Now - Hours(5), Now).Select(p => (Math.Round(p.X, 2), p.Left));
        Assert.Equal([(0, 60), (0.4, 10), (0.6, 10), (0.6, 100), (0.8, 90), (1, 90)], points);
        Assert.Equal([(0, 10), (0.6, 10), (0.6, 100), (1, 100)], Trend.Of([old with { ObservedAt = Now - Hours(9) }], Now - Hours(5), Now).Select(p => (Math.Round(p.X, 2), p.Left)));
        Assert.Empty(Trend.Of([], Now - Hours(5), Now));
        Assert.Equal(["06:00", "09:00", "12:00"], Trend.Ticks(Now - Hours(10), Now, Singapore).Select(t => t.Text));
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

    /// <summary>大约还能用 1 小时、剩 5%、用完、回来，各说一次。</summary>
    [Fact]
    public void EachAlertLevelFiresOnce()
    {
        static (AlertMemory, int?) Step(AlertMemory m, double used, double later = 0)
        {
            // 一小时前重置的窗口，还有 90 分钟重置：用得越多，平均速度越快
            var (next, fired) = AlertEngine.Evaluate(m, Overview.From([Of(ClaudeCode, FiveHour, used, resetsIn: Min(90))], Now + Min(later)).Tools, Now + Min(later));
            return (next, fired.SingleOrDefault()?.Level);
        }
        var (m, level) = Step(AlertMemory.None, 70); Assert.Null(level);
        (m, level) = Step(m, 80); Assert.Equal(AlertEngine.Soon, level);
        (m, level) = Step(m, 84); Assert.Null(level);
        (m, level) = Step(m, 96); Assert.Equal(AlertEngine.Low, level);
        (m, level) = Step(m, 100); Assert.Equal(AlertEngine.Gone, level);
        (m, level) = Step(m, 100, 91); Assert.Equal(AlertEngine.Back, level);
        (_, level) = Step(m, 100, 92); Assert.Null(level);
    }

    /// <summary>刚开始用的时候速度忽高忽低，还剩一大半就先不吓人。</summary>
    [Fact]
    public void NoAlertWhileMostIsLeft()
    {
        var o = Overview.From(Steady(40, 65, Hours(3)), Now);
        Assert.Equal(Outlook.RunsOut, o.Tools[0].Windows[0].Forecast.Outlook);
        Assert.Empty(AlertEngine.Evaluate(AlertMemory.None, o.Tools, Now).Fired);
    }

    [Fact]
    public void AlertSaysWhatIsReallyLeft()
    {
        static (string, string) Say(params Reading[] readings)
        {
            var o = Overview.From(readings, Now);
            return AlertEngine.Describe(AlertEngine.Evaluate(AlertMemory.None, o.Tools, Now).Fired.Single(), o, Now, Singapore);
        }
        Assert.Equal(("Claude Code 快用完了", "5 小时额度剩 22%，照现在的速度 15:20 用完，15:46 重置。中间可以先换 Codex。"), Say([.. Steady(78, 22, Min(86)), .. CodexOk]));
        Assert.Equal(("Claude Code 用完了", "5 小时额度用完了，15:46 重置。可以先换 Codex。"), Say([Of(ClaudeCode, FiveHour, 100, resetsIn: Min(86)), .. CodexOk]));
        Assert.StartsWith("Claude Code 只剩 4% 了", Say(Of(ClaudeCode, FiveHour, 96, resetsIn: Min(86))).Item1);
        Assert.Equal(("Codex 额度回来了", "5 小时额度已重置，可以接着用。"), AlertEngine.Describe(new(Codex, FiveHour, AlertEngine.Back, null), Overview.From([], Now), Now, Singapore));
    }

    [Fact]
    public void Formatting()
    {
        Assert.Equal(["48 分钟", "1 小时 26 分", "2 小时", "3 天"], new[] { Min(48), Min(86), Hours(2), Hours(77) }.Select(Format.Duration));
        Assert.Equal("15:46", Format.Clock(Now + Min(86), Now, Singapore));
        Assert.Equal("明天 00:20", Format.Clock(Now + Hours(10), Now, Singapore));
        Assert.Equal("周一 14:20 重置", Format.Clock(Now + Hours(72), Now, Singapore, "重置"));
        Assert.Equal("2 月 1 日重置", Format.Clock(new(2027, 2, 1, 0, 0, 0, TimeSpan.Zero), Now, Singapore, "重置"));
        Assert.Equal(("$12.40", "¥36.80"), (Format.Money(12.4, "USD"), Format.Money(36.8, "CNY")));
        Assert.Equal(["9,321", "1.6 万", "159 万", "1,112 万", "1.2 亿"], new[] { 9_321L, 16_000, 1_590_000, 11_120_000, 123_000_000 }.Select(Format.Tokens));
        Assert.Equal(["今天 14:08", "昨天 14:20", "1 月 5 日 14:20"], new[] { Min(12), Days(1), Days(10) }.Select(t => Format.Past(Now - t, Now, Singapore)));
        Assert.Equal([22, 1, 0, 100], new[] { 22.0, 0.4, 0.0, 100.0 }.Select(Format.Percent));
    }
}
