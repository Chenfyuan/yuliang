package app.yuliang

import app.yuliang.forecast.AdviceKind
import app.yuliang.forecast.AlertEngine
import app.yuliang.forecast.AlertMemory
import app.yuliang.forecast.Alerts
import app.yuliang.forecast.Alert
import app.yuliang.forecast.Forecaster
import app.yuliang.forecast.Headline
import app.yuliang.forecast.Outlook
import app.yuliang.forecast.Overview
import app.yuliang.forecast.StretchKind
import app.yuliang.forecast.Timeline
import app.yuliang.forecast.Trend
import app.yuliang.forecast.TrendPoint
import app.yuliang.forecast.UsageRange
import app.yuliang.forecast.UsageReport
import app.yuliang.model.Account
import app.yuliang.model.Format
import app.yuliang.model.Provider.CLAUDE_CODE
import app.yuliang.model.Provider.CODEX
import app.yuliang.model.Provider.KIRO
import app.yuliang.model.RanOut
import app.yuliang.model.Reading
import app.yuliang.model.SampleData
import app.yuliang.model.Spend
import app.yuliang.model.WindowKind.FIVE_HOUR
import app.yuliang.model.WindowKind.MONTH
import app.yuliang.model.WindowKind.WEEK
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

class ForecastTest {
    private val sg = TimeZone.of("Asia/Singapore")

    /** 每 5 分钟一个点，匀速用到 [end]。 */
    private fun steady(end: Double, perHour: Double, resetsIn: Duration) = (0..12).map { i ->
        reading(CLAUDE_CODE, FIVE_HOUR, end - perHour * (i * 5) / 60, (i * 5).minutes, resetsIn)
    }

    @Test fun steadyUseRunsOutOnTime() {
        val f = Forecaster.forecast(steady(78.0, 22.0, 86.minutes), NOW)
        assertEquals(Outlook.RUNS_OUT, f.outlook)
        assertEquals(22.0, f.percentPerHour!!, 0.01)
        assertEquals(60.0, (f.runsOutAt!! - NOW).inWholeSeconds / 60.0, 0.1)
    }

    @Test fun lastsWhenResetComesFirst() {
        assertEquals(Outlook.LASTS, Forecaster.forecast(steady(78.0, 22.0, 50.minutes), NOW).outlook)
    }

    @Test fun recentBurstWeighsMoreThanOldOne() {
        val calmThenBusy = listOf(
            reading(CLAUDE_CODE, FIVE_HOUR, 10.0, 60.minutes, 3.hours),
            reading(CLAUDE_CODE, FIVE_HOUR, 10.0, 20.minutes, 3.hours),
            reading(CLAUDE_CODE, FIVE_HOUR, 30.0, 0.minutes, 3.hours),
        )
        val busyThenCalm = listOf(
            reading(CLAUDE_CODE, FIVE_HOUR, 10.0, 60.minutes, 3.hours),
            reading(CLAUDE_CODE, FIVE_HOUR, 30.0, 40.minutes, 3.hours),
            reading(CLAUDE_CODE, FIVE_HOUR, 30.0, 0.minutes, 3.hours),
        )
        assertTrue(Forecaster.forecast(calmThenBusy, NOW).percentPerHour!! > 2 * Forecaster.forecast(busyThenCalm, NOW).percentPerHour!!)
    }

    @Test fun idleTimeSlowsTheForecast() {
        val history = steady(78.0, 22.0, 4.hours)
        val later = Forecaster.forecast(history, NOW + 30.minutes)
        assertTrue(later.percentPerHour!! < 15.0)
    }

    @Test fun usageFromPreviousWindowDoesNotCount() {
        val history = listOf(
            reading(CLAUDE_CODE, FIVE_HOUR, 97.0, 50.minutes, (-10).minutes),
            reading(CLAUDE_CODE, FIVE_HOUR, 1.0, 9.minutes, 290.minutes),
            reading(CLAUDE_CODE, FIVE_HOUR, 2.0, 0.minutes, 290.minutes),
        )
        // 9 分钟用了 1 个百分点，约每小时 6.7；上个窗口的 97% 不能混进来
        assertEquals(6.7, Forecaster.forecast(history, NOW).percentPerHour!!, 0.1)
    }

    @Test fun singleReadingUsesWindowAverage() {
        // 窗口过去 3 小时 34 分用了 78%，平均每小时约 21.9%，还剩 22% 约 1 小时，赶在 1 小时 26 分后的重置前用完
        val f = Forecaster.forecast(listOf(reading(CLAUDE_CODE, FIVE_HOUR, 78.0, resetsIn = 86.minutes)), NOW)
        assertEquals(Outlook.RUNS_OUT, f.outlook)
        assertTrue((f.runsOutAt!! - NOW).inWholeMinutes in 59..61)
    }

    @Test fun tooEarlyToGuess() {
        assertEquals(Outlook.UNKNOWN, Forecaster.forecast(listOf(reading(CLAUDE_CODE, FIVE_HOUR, 3.0, resetsIn = 290.minutes)), NOW).outlook)
        assertEquals(Outlook.UNKNOWN, Forecaster.forecast(emptyList(), NOW).outlook)
    }

    @Test fun exhaustedAndResetPassed() {
        assertEquals(Outlook.EXHAUSTED, Forecaster.forecast(listOf(reading(CLAUDE_CODE, FIVE_HOUR, 100.0, resetsIn = 30.minutes)), NOW).outlook)
        val stale = reading(CLAUDE_CODE, FIVE_HOUR, 100.0, 2.hours, (-5).minutes)
        assertEquals(Outlook.LASTS, Forecaster.forecast(listOf(stale), NOW).outlook)
        assertEquals(100.0, Overview.from(listOf(stale), NOW).tools.single().windows.single().leftPercent)
    }

    private val codex = listOf(reading(CODEX, FIVE_HOUR, 12.0, 40.minutes, 210.minutes), reading(CODEX, WEEK, 36.0, 40.minutes, 3.days))
    private val kiro = listOf(reading(KIRO, MONTH, 59.0, 50.minutes, 17.days))

    @Test fun suggestsSwitchingToTheToolWithMostLeft() {
        val o = Overview.from(steady(78.0, 22.0, 86.minutes) + codex + kiro, NOW)
        assertEquals(AdviceKind.SWITCH_SOON, o.advice.kind)
        assertEquals(CLAUDE_CODE to CODEX, o.advice.tool to o.advice.switchTo)
        assertEquals(NOW + 86.minutes, o.advice.backAt)
    }

    /** Kiro 这个月早用完了，但你在用的是 Claude，首屏应该说 Claude。 */
    @Test fun headlineFollowsTheToolInUse() {
        val calm = listOf(reading(CLAUDE_CODE, FIVE_HOUR, 20.0, 40.minutes, 2.hours), reading(CLAUDE_CODE, FIVE_HOUR, 25.0, 20.minutes, 2.hours))
        val polled = listOf(reading(KIRO, MONTH, 100.0, 60.minutes, 17.days), reading(KIRO, MONTH, 100.0, 1.minutes, 17.days), reading(CODEX, WEEK, 36.0, 1.minutes, 3.days))
        val o = Overview.from(calm + polled, NOW)
        assertEquals(AdviceKind.FINE to CLAUDE_CODE, o.advice.kind to o.advice.tool)
        val h = Headline.of(o, NOW)
        assertEquals("Claude Code 够用" to "Claude Code 的 5 小时额度还剩 75%，按现在的速度撑得到重置。", h.title to h.detail)
    }

    @Test fun headlineWording() {
        fun line(vararg r: Reading) = Headline.of(Overview.from(r.toList(), NOW), NOW, sg).let { it.line to it.detail }
        val soon = steady(78.0, 22.0, 86.minutes).toTypedArray()
        assertEquals("Claude Code 还能用 1 小时" to "15:20 用完，15:46 重置。中间先换 Codex。", line(*soon, *codex.toTypedArray()))
        assertEquals("Claude Code 还能用 1 小时" to "15:20 用完，15:46 重置。", line(*soon))
        assertEquals(
            "Claude Code 用完了，还要等 1 小时 26 分" to "15:46 重置。现在先用 Codex。",
            line(reading(CLAUDE_CODE, FIVE_HOUR, 100.0, resetsIn = 86.minutes), *codex.toTypedArray()),
        )
        assertEquals("还没有额度数据", line().first)
    }

    @Test fun exhaustedMeansSwitchNow() {
        val o = Overview.from(listOf(reading(CLAUDE_CODE, FIVE_HOUR, 100.0, resetsIn = 30.minutes)) + codex, NOW)
        assertEquals(AdviceKind.SWITCH_NOW to CODEX, o.advice.kind to o.advice.switchTo)
    }

    @Test fun waitsWhenNothingElseIsLeft() {
        val o = Overview.from(listOf(reading(CLAUDE_CODE, FIVE_HOUR, 100.0, resetsIn = 30.minutes), reading(CODEX, WEEK, 100.0, resetsIn = 2.days)), NOW)
        assertEquals(AdviceKind.WAIT, o.advice.kind)
        assertNull(o.advice.switchTo)
    }

    @Test fun emptyAndFine() {
        assertEquals(AdviceKind.EMPTY, Overview.from(emptyList(), NOW).advice.kind)
        assertEquals(AdviceKind.FINE, Overview.from(listOf(reading(CODEX, WEEK, 20.0, resetsIn = 2.days)), NOW).advice.kind)
    }

    @Test fun weeklyExhaustionBeatsHealthyFiveHourWindow() {
        val o = Overview.from(listOf(reading(CLAUDE_CODE, FIVE_HOUR, 10.0, resetsIn = 2.hours), reading(CLAUDE_CODE, WEEK, 100.0, resetsIn = 2.days)) + codex, NOW)
        assertEquals(WEEK, o.tools.first().tightest!!.kind)
        assertEquals(NOW + 2.days, o.advice.backAt)
    }

    /** 大约还能用 1 小时、剩 5%、用完、回来，各说一次。 */
    @Test fun eachAlertLevelFiresOnce() {
        var memory = AlertMemory()
        // 还有 90 分钟重置的窗口：用得越多，平均速度越快
        fun step(used: Double, later: Duration = Duration.ZERO): Int? {
            val (next, fired) = AlertEngine.evaluate(memory, listOf(reading(CLAUDE_CODE, FIVE_HOUR, used, resetsIn = 90.minutes)), NOW + later)
            memory = next
            return fired.singleOrNull()?.level
        }
        assertNull(step(70.0))
        assertEquals(AlertEngine.SOON, step(80.0))
        assertNull(step(84.0))
        assertEquals(AlertEngine.LOW, step(96.0))
        assertEquals(AlertEngine.GONE, step(100.0))
        assertEquals(AlertEngine.BACK, step(100.0, 91.minutes))
        assertNull(step(100.0, 92.minutes))
    }

    /** 刚开始用的时候速度忽高忽低，还剩一大半就先不吓人。 */
    @Test fun noAlertWhileMostIsLeft() {
        val o = Overview.from(steady(40.0, 65.0, 3.hours), NOW)
        assertEquals(Outlook.RUNS_OUT, o.tools[0].windows[0].forecast.outlook)
        assertTrue(AlertEngine.evaluate(AlertMemory(), o, NOW).second.isEmpty())
    }

    @Test fun alertSaysWhatIsReallyLeft() {
        fun say(vararg r: Reading): Pair<String, String> {
            val o = Overview.from(r.toList(), NOW)
            return Alerts.text(AlertEngine.evaluate(AlertMemory(), o, NOW).second.single(), o, NOW, sg)
        }
        assertEquals("Claude Code 快用完了" to "5 小时额度剩 22%，照现在的速度 15:20 用完，15:46 重置。中间可以先换 Codex。", say(*steady(78.0, 22.0, 86.minutes).toTypedArray(), *codex.toTypedArray()))
        assertEquals("Claude Code 用完了" to "5 小时额度用完了，15:46 重置。可以先换 Codex。", say(reading(CLAUDE_CODE, FIVE_HOUR, 100.0, resetsIn = 86.minutes), *codex.toTypedArray()))
        assertEquals("Claude Code 只剩 4% 了", say(reading(CLAUDE_CODE, FIVE_HOUR, 96.0, resetsIn = 86.minutes)).first)
        assertEquals("Codex 额度回来了" to "5 小时额度已重置，可以接着用。", Alerts.text(Alert(CODEX, FIVE_HOUR, AlertEngine.BACK, null), Overview.from(emptyList(), NOW), NOW, sg))
    }

    /** 不用操心时说够用，顺便说还剩多少。 */
    @Test fun calmUntilItMatters() {
        fun calm(vararg r: Reading) = Headline.of(Overview.from(r.toList(), NOW), NOW, sg).let { it.title to it.detail }
        assertEquals("额度是满的" to "还没开始用。用起来以后，这里会告诉你几点用完。", calm(reading(CODEX, FIVE_HOUR, 0.0, resetsIn = 5.hours), reading(CODEX, WEEK, 0.0, resetsIn = 7.days)))
        assertEquals("额度够用" to "Claude Code 的 5 小时额度还剩 97%，再用一会儿就能估出几点用完。", calm(reading(CLAUDE_CODE, FIVE_HOUR, 3.0, resetsIn = 294.minutes)))
        assertEquals("额度够用" to "Claude Code 的 5 小时额度还剩 70%，按现在的速度撑得到重置。", calm(reading(CLAUDE_CODE, FIVE_HOUR, 30.0, resetsIn = 1.hours)))
        assertEquals("Claude Code 还剩 15%" to "再用一会儿，就能估出几点用完。", calm(reading(CLAUDE_CODE, FIVE_HOUR, 85.0, resetsIn = 294.minutes)))
    }

    /** 平时用的那个问不到时，说眼下能用哪个；只有它一个时，直说问不到。 */
    @Test fun saysWhatCannotBeRead() {
        fun of(r: List<Reading>) = Overview.from(r, NOW) { it.provider == CLAUDE_CODE }
        fun line(r: List<Reading>) = Headline.of(of(r), NOW, sg).let { it.title to it.detail }
        val claude = steady(78.0, 22.0, 86.minutes)
        assertEquals("先用 Codex，每周额度还剩 64%" to "Claude Code 的额度暂时问不到。", line(claude + codex))
        assertEquals("Claude Code 的额度暂时问不到" to "下面是上次读到的数字。", line(claude))
        assertEquals(listOf(CODEX), of(claude + codex).readable.map { it.provider })
    }

    @Test fun timelineShowsGapsBetweenRunningOutAndReset() {
        fun minutes(x: Double) = (x * 360).toInt().let { if (x * 360 - it > .5) it + 1 else it }
        fun lane(vararg r: Reading) = Timeline.of(Overview.from(r.toList(), NOW), NOW, sg).lanes[0].stretches.map { Triple(minutes(it.from), minutes(it.to), it.kind) }
        assertEquals(listOf(Triple(0, 60, StretchKind.TIGHT), Triple(60, 86, StretchKind.GONE), Triple(86, 360, StretchKind.FREE)), lane(*steady(78.0, 22.0, 86.minutes).toTypedArray()))
        assertEquals(listOf(Triple(0, 30, StretchKind.GONE), Triple(30, 360, StretchKind.FREE)), lane(reading(CLAUDE_CODE, FIVE_HOUR, 100.0, resetsIn = 30.minutes)))
        assertEquals(listOf(Triple(0, 360, StretchKind.GONE)), lane(reading(CLAUDE_CODE, FIVE_HOUR, 100.0, resetsIn = 30.minutes), reading(CLAUDE_CODE, WEEK, 100.0, resetsIn = 2.days)))
        assertEquals(listOf(Triple(0, 360, StretchKind.FREE)), lane(reading(CODEX, WEEK, 10.0, resetsIn = 2.days)))
        val t = Timeline.of(Overview.from(steady(78.0, 22.0, 86.minutes) + codex, NOW), NOW, sg)
        assertEquals(listOf("Claude Code：15:20 用完，15:46 又能用", "Codex：接下来 6 小时都能用"), t.lanes.map { it.spoken })
        assertEquals(listOf("16:00" to 100, "18:00" to 220, "20:00" to 340), t.ticks.map { it.text to minutes(it.at) })
    }

    @Test fun trendDropsToZeroAndJumpsBackOnReset() {
        fun two(x: Double) = (x * 100 + .5).toInt() / 100.0
        fun points(r: List<Reading>) = Trend.of(r, NOW - 5.hours, NOW).map { TrendPoint(two(it.x), it.left) }.map { it.x to it.left }
        val old = reading(CLAUDE_CODE, FIVE_HOUR, 90.0, 3.hours, (-2).hours)
        assertEquals(
            listOf(0.0 to 60.0, .4 to 10.0, .6 to 10.0, .6 to 100.0, .8 to 90.0, 1.0 to 90.0),
            points(listOf(reading(CLAUDE_CODE, FIVE_HOUR, 40.0, 6.hours, (-2).hours), old, reading(CLAUDE_CODE, FIVE_HOUR, 10.0, 1.hours, 3.hours))),
        )
        assertEquals(listOf(0.0 to 10.0, .6 to 10.0, .6 to 100.0, 1.0 to 100.0), points(listOf(old.copy(observedAt = NOW - 9.hours))))
        assertTrue(points(emptyList()).isEmpty())
        assertEquals(listOf("06:00", "09:00", "12:00"), Trend.ticks(NOW - 10.hours, NOW, sg).map { it.text })
        assertEquals(listOf("1/9", "1/10", "1/11", "1/12", "1/13", "1/14", "1/15"), Trend.ticks(NOW - 7.days, NOW, sg).map { it.text })
    }

    /** 一点没用过时，服务端给的重置时间是“现在起满一个窗口”，不是真的倒计时。 */
    @Test fun untouchedWindowIsNotCounting() {
        fun idle(r: Reading, later: Duration = Duration.ZERO) = Overview.from(listOf(r), NOW + later).tools.single().windows.single().idle
        assertTrue(idle(reading(CODEX, FIVE_HOUR, 0.0, resetsIn = 5.hours)))
        assertTrue(idle(reading(CODEX, WEEK, 0.0, resetsIn = 7.days), 9.minutes))
        assertTrue(idle(reading(CLAUDE_CODE, FIVE_HOUR, 0.0)))
        assertFalse(idle(reading(CODEX, FIVE_HOUR, 0.0, resetsIn = 4.hours)))
        assertFalse(idle(reading(CODEX, FIVE_HOUR, 2.0, resetsIn = 5.hours)))
        assertTrue(idle(reading(CODEX, FIVE_HOUR, 60.0, resetsIn = 1.hours), 2.hours))
    }

    /** 同一家的两个账户各算各的，快用完时可以换去另一个。 */
    @Test fun twoAccountsOfOneServiceStayApart() {
        val work = reading(CLAUDE_CODE, FIVE_HOUR, 10.0, 1.minutes, 3.hours).copy(account = "公司")
        val o = Overview.from(steady(78.0, 22.0, 86.minutes) + work, NOW)
        assertEquals(listOf(Account(CLAUDE_CODE), Account(CLAUDE_CODE, "公司")), o.tools.map { it.owner })
        assertEquals(Account(CLAUDE_CODE) to Account(CLAUDE_CODE, "公司"), o.advice.current to o.advice.next)
        assertEquals("15:20 用完，15:46 重置。中间先换 Claude Code · 公司。", Headline.of(o, NOW, sg).detail)
        val out = Overview.from(listOf(work.copy(usedPercent = 100.0)), NOW)
        assertEquals("Claude Code · 公司 用完了，还要等 3 小时", Headline.of(out, NOW, sg).title)
        val (memory, fired) = AlertEngine.evaluate(AlertMemory(), out, NOW)
        assertEquals("Claude Code · 公司 用完了", Alerts.text(fired.single(), out, NOW, sg).first)
        // 一个提醒过，不耽误另一个提醒
        val both = Overview.from(listOf(work.copy(usedPercent = 100.0), work.copy(usedPercent = 100.0, account = null)), NOW)
        assertEquals(listOf(Account(CLAUDE_CODE)), AlertEngine.evaluate(memory, both, NOW).second.map { it.owner })
    }

    @Test fun usageReportAddsUpByDayAndHour() {
        fun s(p: app.yuliang.model.Provider, hoursAgo: Int, tokens: Long) = Spend(p, NOW - hoursAgo.hours, tokens)
        // NOW 是新加坡 1 月 15 日（周五）14:20
        val spends = listOf(s(CLAUDE_CODE, 1, 400), s(CODEX, 2, 100), s(CLAUDE_CODE, 24, 300), s(CLAUDE_CODE, 24 * 8, 200), s(CLAUDE_CODE, 12, 200))
        val week = UsageReport.of(spends, UsageRange.WEEK, NOW, sg)
        assertEquals(listOf("周六", "周日", "周一", "周二", "周三", "周四", "今天"), week.bars.map { it.label })
        assertEquals(listOf(Account(CLAUDE_CODE), Account(CODEX)), week.accounts)
        assertEquals(1000L to 142L, week.total to week.dailyAverage)
        assertEquals(listOf(600L, 100L), week.bars.last().parts)
        assertEquals("12:00 到 15:00" to "八成", week.busiest!!.text to UsageReport.tenths(week.busiest!!.share))
        assertEquals(1200L, UsageReport.of(spends, UsageRange.MONTH, NOW, sg).total)
        val today = UsageReport.of(spends, UsageRange.TODAY, NOW, sg)
        assertEquals(Triple(24, 700L, "13:00 到 14:00"), Triple(today.bars.size, today.total, today.bars[13].title))
        assertNull(UsageReport.of(emptyList(), UsageRange.WEEK, NOW, sg).busiest)
        assertEquals(7, UsageReport.of(SampleData.usage(NOW, sg), UsageRange.WEEK, NOW, sg).bars.count { it.total > 0 })
        assertEquals(listOf("一成", "四成", "一半", "几乎全部"), listOf(.04, .41, .5, 1.0).map(UsageReport::tenths))
    }

    @Test fun countsEachTimeItRanOutOnce() {
        val used = listOf(
            reading(CLAUDE_CODE, FIVE_HOUR, 100.0, 30.minutes, 1.hours), reading(CLAUDE_CODE, FIVE_HOUR, 100.0, 20.minutes, 1.hours),
            reading(CLAUDE_CODE, FIVE_HOUR, 99.0, 5.hours, (-4).hours), reading(CLAUDE_CODE, FIVE_HOUR, 100.0, 7.hours, (-4).hours),
        )
        assertEquals(2, RanOut.join(RanOut.of(used)).size)
        assertEquals(3, RanOut.join(RanOut.of(used + used[0].copy(account = "公司"))).size)
    }

    /** 示例数据要把该有的样子都摆出来。 */
    @Test fun sampleTellsTheWholeStory() {
        val o = Overview.from(SampleData.history(NOW), NOW)
        assertEquals(AdviceKind.SWITCH_SOON to CODEX, o.advice.kind to o.advice.switchTo)
        assertEquals(listOf(22, 64, 41), o.tools.map { Format.percent(it.tightest!!.leftPercent!!) })
        assertEquals(2, o.balances.size)
    }

    @Test fun formatting() {
        assertEquals("48 分钟", Format.duration(48.minutes))
        assertEquals("1 小时 26 分", Format.duration(86.minutes))
        assertEquals("2 小时", Format.duration(2.hours))
        assertEquals("3 天", Format.duration(3.days + 5.hours))
        assertEquals("1:06", Format.shortDuration(66.minutes))
        assertEquals("15:46", Format.clock(NOW + 86.minutes, NOW, sg))
        assertEquals("明天 00:20", Format.clock(NOW + 10.hours, NOW, sg))
        assertEquals("周一 14:20 重置", Format.clock(NOW + 72.hours, NOW, sg, "重置"))
        assertEquals("2 月 1 日重置", Format.clock(kotlin.time.Instant.parse("2027-02-01T00:00:00Z"), NOW, sg, "重置"))
        assertEquals(listOf("今天 14:08", "昨天 14:20", "1 月 5 日 14:20"), listOf(12.minutes, 1.days, 10.days).map { Format.past(NOW - it, NOW, sg) })
        assertEquals(listOf("9,321", "1.6 万", "159 万", "1,112 万", "1.2 亿"), listOf(9_321L, 16_000, 1_590_000, 11_120_000, 123_000_000).map(Format::tokens))
        assertEquals("$12.40" to "¥36.80", Format.money(12.4, "USD") to Format.money(36.8, "CNY"))
        assertEquals(listOf(22, 1, 0, 100), listOf(22.0, 0.4, 0.0, 100.0).map(Format::percent))
    }
}
