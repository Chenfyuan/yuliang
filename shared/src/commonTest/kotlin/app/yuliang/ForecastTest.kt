package app.yuliang

import app.yuliang.forecast.AdviceKind
import app.yuliang.forecast.AlertEngine
import app.yuliang.forecast.AlertMemory
import app.yuliang.forecast.Forecaster
import app.yuliang.forecast.Outlook
import app.yuliang.forecast.Overview
import app.yuliang.model.Format
import app.yuliang.model.Provider.CLAUDE_CODE
import app.yuliang.model.Provider.CODEX
import app.yuliang.model.Provider.KIRO
import app.yuliang.model.WindowKind.FIVE_HOUR
import app.yuliang.model.WindowKind.MONTH
import app.yuliang.model.WindowKind.WEEK
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

class ForecastTest {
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
        val h = app.yuliang.forecast.Headline.of(o, NOW)
        assertEquals("Claude Code 还剩 75%", h.line)
        assertEquals("按现在的速度，撑得到重置。", h.detail)
    }

    @Test fun headlineWording() {
        val sg = TimeZone.of("Asia/Singapore")
        fun line(vararg r: app.yuliang.model.Reading) = app.yuliang.forecast.Headline.of(Overview.from(r.toList(), NOW), NOW, sg).let { it.line to it.detail }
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

    @Test fun eachAlertLevelFiresOnce() {
        fun step(m: AlertMemory, used: Double) = AlertEngine.evaluate(m, listOf(reading(CLAUDE_CODE, FIVE_HOUR, used, resetsIn = 1.hours)), NOW)
        val (m1, a1) = step(AlertMemory(), 79.0); assertTrue(a1.isEmpty())
        val (m2, a2) = step(m1, 81.0); assertEquals(80, a2.single().level)
        val (m3, a3) = step(m2, 84.0); assertTrue(a3.isEmpty())
        val (m4, a4) = step(m3, 100.0); assertEquals(100, a4.single().level)
        val (m5, a5) = AlertEngine.evaluate(m4, listOf(reading(CLAUDE_CODE, FIVE_HOUR, 100.0, resetsIn = 1.hours)), NOW + 61.minutes)
        assertEquals(0, a5.single().level)
        assertTrue(AlertEngine.evaluate(m5, listOf(reading(CLAUDE_CODE, FIVE_HOUR, 100.0, resetsIn = 1.hours)), NOW + 62.minutes).second.isEmpty())
    }

    @Test fun formatting() {
        assertEquals("48 分钟", Format.duration(48.minutes))
        assertEquals("1 小时 26 分", Format.duration(86.minutes))
        assertEquals("2 小时", Format.duration(2.hours))
        assertEquals("3 天", Format.duration(3.days + 5.hours))
        assertEquals("1:06", Format.shortDuration(66.minutes))
        val sg = TimeZone.of("Asia/Singapore")
        assertEquals("15:46", Format.clock(NOW + 86.minutes, NOW, sg))
        assertEquals("明天 00:20", Format.clock(NOW + 10.hours, NOW, sg))
        assertEquals("2 月 1 日 08:00", Format.clock(kotlin.time.Instant.parse("2027-02-01T00:00:00Z"), NOW, sg))
        assertEquals("$12.40" to "¥36.80", Format.money(12.4, "USD") to Format.money(36.8, "CNY"))
        assertEquals(listOf(22, 1, 0, 100), listOf(22.0, 0.4, 0.0, 100.0).map(Format::percent))
    }
}
