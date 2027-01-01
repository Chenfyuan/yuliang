package app.yuliang

import app.yuliang.model.Provider
import app.yuliang.model.Trouble
import app.yuliang.model.WindowKind
import app.yuliang.model.WindowKind.FIVE_HOUR
import app.yuliang.model.WindowKind.WEEK
import app.yuliang.parse.Balances
import app.yuliang.parse.ClaudeStatusLine
import app.yuliang.parse.ClaudeUsage
import app.yuliang.parse.Codex
import app.yuliang.parse.Copilot
import app.yuliang.parse.Grok
import app.yuliang.parse.KiroUsage
import app.yuliang.parse.Plans
import app.yuliang.parse.Region
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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

    /** 样例抄自各家的官方说明，没用真账号试过。 */
    @Test fun keyServices() {
        val kimi = """{"code":0,"data":{"available_balance":-3.5,"voucher_balance":0,"cash_balance":-3.5},"scode":"0x0","status":true}"""
        assertEquals(listOf(-3.5 to "CNY", -3.5 to "USD"), Region.entries.map { Balances.parseMoonshot(kimi, it, NOW).single().let { r -> r.balance to r.unit } })
        assertTrue(Balances.parseMoonshot(kimi.replace("\"code\":0", "\"code\":5"), Region.CHINA, NOW).isEmpty())
        val flow = """{"code":20000,"message":"OK","status":true,"data":{"name":"不该读","balance":"0.88","chargeBalance":"88.00","totalBalance":"88.88"}}"""
        assertEquals(88.88 to "CNY", Balances.parseSiliconFlow(flow, Region.CHINA, NOW).single().let { it.balance to it.unit })
        assertTrue(Balances.parseSiliconFlow("""{"code":20000,"data":{}}""", Region.CHINA, NOW).isEmpty())
    }

    @Test fun miniMax() {
        fun body(interval: Int, total: Int = 100, code: Int = 0) = """{"model_remains":[{"model_name":"general","current_interval_used_percent":"40","current_interval_total_percent":"$total","current_interval_status":$interval,"end_time":1798797600000,
            "current_weekly_used_percent":"12","current_weekly_total_percent":"100","current_weekly_status":1,"weekly_end_time":1799229600000}],"base_resp":{"status_code":$code,"status_msg":"x"}}"""
        fun used(text: String) = Balances.parseMiniMax(text, NOW).map { it.window to it.usedPercent }
        assertEquals(listOf(FIVE_HOUR to 40.0, WEEK to 12.0), used(body(1)))
        assertEquals(20.0, used(body(1, 200)).first().second)
        assertEquals(100.0, used(body(2)).first().second)
        assertEquals(listOf(WEEK to 12.0), used(body(3)))
        assertEquals(Instant.parse("2027-01-01T10:00:00Z"), Balances.parseMiniMax(body(1), NOW).first().resetsAt)
        assertEquals(listOf(null, Trouble.BAD_KEY, Trouble.FAILED), listOf(0, 1016, 7).map { Balances.troubleOfMiniMax(body(1, code = it)) })
        assertEquals(Trouble.FAILED, Balances.troubleOfMiniMax("<html>"))
    }

    @Test fun claudeUsageReport() {
        fun out(report: String) = """{"type":"system","claude_code_version":"2.1.358"}
            |{"type":"assistant","message":{"content":[]},"usage_report":$report}""".trimMargin()
        val got = ClaudeUsage.parse(out("""{"rate_limits":{"limits":[{"kind":"session","percent":39,"resets_at":"2099-01-01T10:00:00Z"},{"kind":"weekly_all","percent":12.5,"resets_at":null},{"kind":"weekly_scoped","percent":90}]}}"""), NOW)!!
        assertEquals(listOf(Triple(WindowKind.FIVE_HOUR, 39.0, true), Triple(WindowKind.WEEK, 12.5, false)), got.map { Triple(it.window, it.usedPercent, it.resetsAt != null) })
        assertEquals(emptyList(), ClaudeUsage.parse(out("""{"rate_limits":null}"""), NOW))
        assertNull(ClaudeUsage.parse("""{"type":"result"}""", NOW))
        assertFalse(ClaudeUsage.isTooOld(out("{}")))
        assertTrue(ClaudeUsage.isTooOld("""{"claude_code_version":"2.1.200"}"""))
        assertTrue(ClaudeUsage.isTooOld("error: unknown option '--safe-mode'"))
        assertEquals("claude.ai", ClaudeUsage.loginOf("""{"loggedIn":true,"authMethod":"claude.ai"}"""))
        assertNull(ClaudeUsage.loginOf("""{"loggedIn":false,"authMethod":"none"}"""))
    }

    @Test fun planNames() {
        assertEquals("Max", Plans.ofClaude("""{"loggedIn":true,"authMethod":"claude.ai","subscriptionType":"max"}"""))
        assertNull(Plans.ofClaude("""{"loggedIn":true,"subscriptionType":"something_new"}"""))
        assertNull(Plans.ofClaude("broken"))
        assertEquals("Plus", Plans.ofCodex("""{"id":2,"result":{"rateLimits":{"planType":"plus","primary":{"usedPercent":1}}}}"""))
        assertNull(Plans.ofCodex("""{"id":2,"result":{}}"""))
    }

    /** 样例抄自 docs/功能清单.md，登录后的数字没用真账号试过。 */
    @Test fun grok() {
        val line = """{"status":"ok","plan":"Pro","period":"weekly","usedPercent":42.5,"resetsAt":"2026-06-08T00:00:00Z","payAsYouGo":{"mode":"disabled"},"partialFailure":null}"""
        val (readings, plan) = Grok.parse(line, NOW)!!
        assertEquals(Triple(WEEK, 42.5, Instant.parse("2026-06-08T00:00:00Z")), readings.single().let { Triple(it.window, it.usedPercent, it.resetsAt) })
        assertEquals("Pro", plan)
        assertEquals(WindowKind.MONTH, Grok.parse(line.replace("weekly", "monthly"), NOW)!!.first.single().window)
        for (bad in listOf(line.replace("\"ok\"", "\"error\""), line.replace("weekly", "daily"), line.replace("\"partialFailure\":null", "\"partialFailure\":{\"x\":1}"))) assertTrue(Grok.parse(bad, NOW)!!.first.isEmpty(), bad)
        assertNull(Grok.parse("error: unrecognized subcommand 'usage'", NOW))
        assertEquals(listOf(true, true, false, false), listOf("grok 2.0.1", "grok version 2.13.0 (abc)", "1.9.3", "hello").map(Grok::canTellUsage))
        assertTrue(Grok.isUnknownCommand("error: unrecognized subcommand 'usage'") && Grok.isSignedOut("You are not logged in. Run `grok login`."))
    }

    @Test fun copilot() {
        val reply = """{"jsonrpc":"2.0","id":1,"result":{"quotaSnapshots":{"chat":{"isUnlimitedEntitlement":true},"premium_interactions":{"isUnlimitedEntitlement":false,"entitlementRequests":300,"usedRequests":75,"remainingPercentage":75,"overage":0,"resetDate":"2027-02-01T00:00:00Z"}}}}"""
        val r = Copilot.parse(reply, NOW).single()
        assertEquals(listOf(25.0, 75.0, 300.0), listOf(r.usedPercent, r.used, r.limit))
        assertEquals(WindowKind.MONTH to "requests", r.window to r.unit)
        assertTrue(Copilot.parse(reply.replace("\"isUnlimitedEntitlement\":false", "\"isUnlimitedEntitlement\":true"), NOW).isEmpty())
        assertTrue(Copilot.parse(reply.replace(":300", ":-1"), NOW).isEmpty())
        val signedOut = """{"jsonrpc":"2.0","id":1,"error":{"code":-32603,"message":"Request account.getQuota failed with message: Not authenticated"}}"""
        assertTrue(Copilot.isReply(signedOut) && Copilot.isSignedOut(signedOut) && !Copilot.isSignedOut(reply))
    }
}
