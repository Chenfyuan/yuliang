package app.yuliang

import app.yuliang.model.Provider
import app.yuliang.model.WindowKind
import app.yuliang.parse.Balances
import app.yuliang.parse.ClaudeStatusLine
import app.yuliang.parse.Codex
import app.yuliang.parse.KiroUsage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class ParserTest {
    @Test fun claudeReadsBothWindows() {
        val json = """{"session_id":"abc","cwd":"/secret/path","model":{"id":"x"},
            "rate_limits":{"five_hour":{"used_percentage":23.5,"resets_at":1738425600},"seven_day":{"used_percentage":41.2,"resets_at":1738857600}}}"""
        val got = ClaudeStatusLine.parse(json, NOW)
        assertEquals(listOf(WindowKind.FIVE_HOUR, WindowKind.WEEK), got.map { it.window })
        assertEquals(23.5, got[0].usedPercent)
        assertEquals(Instant.fromEpochSeconds(1738425600), got[0].resetsAt)
    }

    @Test fun claudeWithoutLimitsGivesNothing() {
        assertTrue(ClaudeStatusLine.parse("""{"model":{"id":"x"}}""", NOW).isEmpty())
        assertTrue(ClaudeStatusLine.parse("""{"rate_limits":null}""", NOW).isEmpty())
        assertTrue(ClaudeStatusLine.parse("not json", NOW).isEmpty())
    }

    @Test fun claudeOneWindowMissing() {
        val got = ClaudeStatusLine.parse("""{"rate_limits":{"seven_day":{"used_percentage":8}}}""", NOW)
        assertEquals(WindowKind.WEEK, got.single().window)
        assertNull(got.single().resetsAt)
    }

    @Test fun codexLogLine() {
        val line = """{"type":"event_msg","timestamp":"2026-03-28T15:01:00Z","payload":{"type":"token_count","info":{},"rate_limits":{"limit_id":"codex","primary":{"used_percent":9.0,"window_minutes":300,"resets_at":1774686045},"secondary":{"used_percent":14.0,"window_minutes":10080,"resets_at":1775186466},"plan_type":"plus"}}}"""
        val got = Codex.parseLogLine(line)
        assertEquals(mapOf(WindowKind.FIVE_HOUR to 9.0, WindowKind.WEEK to 14.0), got.associate { it.window to it.usedPercent })
        assertEquals(Instant.parse("2026-03-28T15:01:00Z"), got[0].observedAt)
    }

    @Test fun codexIgnoresModelSpecificLimit() {
        val line = """{"timestamp":"2026-03-28T15:01:00Z","payload":{"type":"token_count","rate_limits":{"limit_id":"codex_bengalfox","primary":{"used_percent":0.0,"window_minutes":300}}}}"""
        assertTrue(Codex.parseLogLine(line).isEmpty())
    }

    /** Pro 目前没有 5 小时限制，周额度会出现在 primary 里。 */
    @Test fun codexWeeklyOnlyPlanIsNotMistakenForFiveHours() {
        val line = """{"timestamp":"2026-03-28T15:01:00Z","payload":{"type":"token_count","rate_limits":{"primary":{"used_percent":36.0,"window_minutes":10080,"resets_at":1775186466},"secondary":null}}}"""
        assertEquals(WindowKind.WEEK, Codex.parseLogLine(line).single().window)
    }

    @Test fun codexOldLogWithRelativeReset() {
        val line = """{"timestamp":"2025-10-01T00:00:00Z","payload":{"type":"token_count","rate_limits":{"primary":{"used_percent":5.0,"window_minutes":299,"resets_in_seconds":600}}}}"""
        assertEquals(Instant.parse("2025-10-01T00:10:00Z"), Codex.parseLogLine(line).single().resetsAt)
    }

    @Test fun codexAppServer() {
        val json = """{"id":2,"result":{"ordinaryUsageAllowed":null,"rateLimits":{"limitId":"codex","primary":{"usedPercent":12,"windowDurationMins":300,"resetsAt":1774686045},"secondary":{"usedPercent":36,"windowDurationMins":10080,"resetsAt":1775186466}}}}"""
        assertEquals(listOf(12.0, 36.0), Codex.parseRateLimitsResponse(json, NOW).map { it.usedPercent })
        assertTrue(Codex.parseRateLimitsResponse("""{"id":2,"error":{"code":-32600,"message":"no"}}""", NOW).isEmpty())
    }

    @Test fun kiroBoxOutput() {
        val out = "\u001B[38;5;141m┃ Monthly credits:\u001B[0m ┃\n┃ ████ 58% (resets on 02/01) ┃\n┃   (588.00 of 1,000 covered in plan)  ┃\n┃ Bonus credits: ┃\n┃ 3.00/100 credits used, expires in 88 days ┃"
        val got = KiroUsage.parse(out, NOW).single()
        assertEquals(588.0 to 1000.0, got.used to got.limit)
        assertEquals(58.8, got.usedShare!!, 1e-9)
        assertEquals(Instant.parse("2027-02-01T00:00:00Z"), got.resetsAt)
    }

    @Test fun kiroWithoutLimitGivesNothing() {
        assertTrue(KiroUsage.parse("Plan: Kiro Credit Pooling\nCredits used: 0.59 · Resets tomorrow, 5:30 AM", NOW).isEmpty())
        assertTrue(KiroUsage.parse("(3.00 of 999999 covered in plan)", NOW).isEmpty())
    }

    @Test fun kiroResetFallsBackToFirstOfNextMonth() {
        assertEquals(Instant.parse("2027-02-01T00:00:00Z"), KiroUsage.parse("(1.00 of 50 covered in plan)", NOW).single().resetsAt)
        assertEquals(Instant.parse("2027-01-01T00:00:00Z"), KiroUsage.nextMonth(Instant.parse("2026-12-31T23:59:00Z")))
    }

    @Test fun balances() {
        assertEquals(74.5, Balances.parseOpenRouter("""{"data":{"label":"k","limit":100,"limit_remaining":74.5,"usage":25.5}}""", NOW).single().balance)
        assertTrue(Balances.parseOpenRouter("""{"data":{"limit":null,"limit_remaining":null}}""", NOW).isEmpty())
        val ds = Balances.parseDeepSeek("""{"is_available":true,"balance_infos":[{"currency":"CNY","total_balance":"110.00","granted_balance":"10.00","topped_up_balance":"100.00"},{"currency":"USD","total_balance":"0.00"}]}""", NOW)
        assertEquals(Triple(Provider.DEEPSEEK, 110.0, "CNY"), ds.single().let { Triple(it.provider, it.balance, it.unit) })
    }
}
