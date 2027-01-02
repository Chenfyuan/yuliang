package app.yuliang

import app.yuliang.model.Provider
import app.yuliang.model.Reading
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

    /** 字段照官方自己的查询插件和几个开源工具里真账号的回答写的，没用真账号试过。 */
    @Test fun glm() {
        fun body(rows: String, code: Int = 200) = """{"code":$code,"msg":"操作成功","data":{"limits":[$rows],"level":"pro"},"success":true}"""
        val now = body("""{"type":"CREDIT_LIMIT","unit":3,"number":5,"usage":12000,"currentValue":5640,"remaining":6360,"percentage":47,"nextResetTime":1798797600000},
            {"type":"CREDIT_LIMIT","unit":6,"number":1,"usage":60000,"currentValue":18600,"remaining":41400,"percentage":31,"nextResetTime":1799229600000},
            {"type":"TIME_LIMIT","unit":5,"number":1,"usage":100,"currentValue":90,"remaining":10,"percentage":90,"nextResetTime":1799229600000}""")
        assertEquals(listOf(Triple(FIVE_HOUR, 47.0, Instant.parse("2027-01-01T10:00:00Z")), Triple(WEEK, 31.0, Instant.parse("2027-01-06T10:00:00Z"))), Balances.parseGlm(now, NOW).map { Triple(it.window, it.usedPercent, it.resetsAt) })
        // 旧套餐：类型名不同，没开始用时没有重置时间
        assertEquals(listOf(Triple(FIVE_HOUR, 0.0, null)), Balances.parseGlm(body("""{"type":"TOKENS_LIMIT","unit":3,"number":5,"percentage":0}"""), NOW).map { Triple(it.window, it.usedPercent, it.resetsAt) })
        assertTrue(Balances.parseGlm(body("""{"type":"CREDIT_LIMIT","unit":9,"percentage":5},{"type":"CREDIT_LIMIT","unit":3}"""), NOW).isEmpty())
        assertEquals(listOf(null, Trouble.NO_PLAN, Trouble.BAD_KEY, Trouble.FAILED, Trouble.FAILED), listOf(now, body(""), body("", 1001), body("", 500), "<html>").map(Balances::troubleOfGlm))
    }

    /** 第一份是开源工具里贴出来的真回答，第二份是官方程序认的旧写法。 */
    @Test fun kimiCode() {
        fun read(text: String) = Balances.parseKimiCode(text, NOW).map { Triple(it.window, it.usedPercent, it.resetsAt) }
        val now = """{"limits":[{"window":{"duration":300,"timeUnit":"TIME_UNIT_MINUTE"},"detail":{"limit":"100","used":"100","resetTime":"2026-09-22T12:22:15.593402Z"}}],
            "usages":{"limit_5h":{"used_ratio":0,"reset_time":"2026-09-22T12:22:15Z"},"limit_month_total":{"used_ratio":0.0795,"reset_time":"2026-10-22T00:00:00Z"},"limit_month_code":{"used_ratio":0,"reset_time":"2026-10-22T00:00:00Z"}}}"""
        assertEquals(listOf(Triple(FIVE_HOUR, 100.0, Instant.parse("2026-09-22T12:22:15.593402Z")), Triple(WindowKind.MONTH, 7.95, Instant.parse("2026-10-22T00:00:00Z"))), read(now))
        // 说的不是同一个窗口，信新写法
        assertEquals(0.0, read(now.replace("12:22:15.593402", "07:00:00")).first().second)
        val old = """{"usage":{"limit":"2048","remaining":"1536","resetTime":"2027-01-06T10:00:00Z"},"limits":[{"window":{"duration":300,"timeUnit":"TIME_UNIT_MINUTE"},"detail":{"limit":"200","used":"50","remaining":"150","resetTime":"2027-01-01T10:00:00Z"}}]}"""
        assertEquals(listOf(Triple(FIVE_HOUR, 25.0, Instant.parse("2027-01-01T10:00:00Z")), Triple(WEEK, 25.0, Instant.parse("2027-01-06T10:00:00Z"))), read(old))
        for (bad in listOf("", "<html>", "{}", """{"usage":{"limit":"0"},"limits":[{"window":{"duration":60,"timeUnit":"TIME_UNIT_DAY"},"detail":{"limit":"9","used":"1"}}]}""")) assertTrue(read(bad).isEmpty())
    }

    /** 样例抄自官方说明，没用真账号试过。 */
    @Test fun mimo() {
        val plan = """{"object":"token_plan","plan_code":"pro","period":{"start_at":"2026-09-21 23:59:59","end_at":"2027-09-21 23:59:59"},"quota":{"total_credits":10000000,"used_credits":1500000,"remaining_credits":8500000},"auto_renew":false,"claw_enabled":false}"""
        val got = Balances.parseMimo(plan, NOW).single()
        assertEquals(listOf(WindowKind.MONTH, 15.0, Instant.parse("2027-09-21T23:59:59Z")), listOf(got.window, got.usedShare, got.resetsAt))
        assertTrue(Balances.parseMimo("""{"quota":{}}""", NOW).isEmpty())
    }

    /** 下面几家的样例都照各家官方说明里的写，没用真账号试过。 */
    @Test fun ollama() {
        fun read(text: String) = Balances.parseOllama(text, NOW).map { Triple(it.window, it.usedShare, it.resetsAt) }
        val until = Instant.parse("2027-01-20T00:00:00Z")
        assertEquals(listOf(Triple(WindowKind.MONTH, 25.0, until)), read("""{"plan":"pro","included":{"balance_usd":15,"allowance_usd":20,"period":{"until":"2027-01-20T00:00:00Z"}},"balance":{"balance_usd":99}}"""))
        assertEquals(listOf(WindowKind.FIVE_HOUR to 20.0, WindowKind.WEEK to 62.5), read("""{"included":{"session":{"remaining_percent":80,"resets_at":"2027-01-01T10:00:00Z"},"weekly":{"remaining_percent":37.5,"resets_at":"2027-01-04T00:00:00Z"}}}""").map { it.first to it.second })
        assertTrue(read("""{"included":null,"balance":{"balance_usd":3}}""").isEmpty())
    }

    @Test fun nanoGpt() {
        fun body(week: String, state: String = "active") = """{"active":${state == "active"},"state":"$state","dailyImages":{"percentUsed":0.9},"weeklyInputTokens":$week}"""
        val got = Balances.parseNanoGpt(body("""{"used":1,"remaining":3,"percentUsed":0.25,"resetAt":1799020800000}"""), NOW).single()
        assertEquals(listOf(WindowKind.WEEK, 25.0, Instant.fromEpochMilliseconds(1799020800000)), listOf(got.window, got.usedShare, got.resetsAt))
        // 超了算用完，读不到的不当成没用
        assertEquals(100.0, Balances.parseNanoGpt(body("""{"percentUsed":1.3,"resetAt":1799020800000}"""), NOW).single().usedShare)
        assertTrue(Balances.parseNanoGpt(body("""{"percentUsed":0,"resetAt":1799020800000,"degraded":true}"""), NOW).isEmpty())
        assertEquals(listOf(false, true), listOf("active", "inactive").map { Balances.isNanoGptIdle(body("{}", it)) })
    }

    @Test fun newApi() {
        fun body(unlimited: Boolean) = """{"code":true,"message":"ok","data":{"object":"token_usage","name":"不该读","total_granted":1000000,"total_used":250000,"total_available":750000,"unlimited_quota":$unlimited,"expires_at":0}}"""
        assertEquals(listOf(Triple(WindowKind.MONTH, 25.0, null)), Balances.parseNewApi(body(false), NOW).map { Triple(it.window, it.usedShare, it.resetsAt) })
        assertTrue(Balances.parseNewApi(body(true), NOW).isEmpty())
        assertEquals(listOf(false, true), listOf(body(false), body(true)).map(Balances::isNewApiUnlimited))
        assertEquals(listOf(false, true), listOf(body(false), """{"success":false,"message":"No Authorization header"}""").map(Balances::isNewApiRefusal))
    }

    @Test fun firecrawl() {
        fun read(left: Int) = Balances.parseFirecrawl("""{"success":true,"data":{"remainingCredits":$left,"planCredits":500000,"billingPeriodStart":"2027-01-01T00:00:00Z","billingPeriodEnd":"2027-02-01T00:00:00Z"}}""", NOW).single()
        assertEquals(listOf(80.0, Instant.parse("2027-02-01T00:00:00Z")), read(100000).let { listOf(it.usedShare, it.resetsAt) })
        // 赠送的也算在剩余里，比总数还多时当没用过
        assertEquals(0.0, read(600000).usedShare)
        assertTrue(Balances.parseFirecrawl("""{"success":true,"data":{"remainingCredits":5,"planCredits":0}}""", NOW).isEmpty())
    }

    /** 各家的余额单位都不一样：万分之一、五十万分之一、反着写的、没写是什么钱的、点数。 */
    @Test fun moreBalances() {
        fun List<Reading>.money() = single().let { it.balance to it.unit }
        val detail = """{"availableBalance":"123456","cashBalance":"100000","creditLimit":"0","pendingCharges":"0","outstandingInvoices":"0"}"""
        assertEquals(listOf(12.3456 to "CNY", 12.3456 to "USD"), listOf(Provider.PPIO, Provider.NOVITA).map { Balances.parsePpio(detail, it, NOW).money() })
        assertEquals(88.5 to "", Balances.parseStepFun("""{"object":"account","type":"prepaid","balance":88.5,"total_cash_balance":80,"total_voucher_balance":8.5}""", NOW).money())
        assertEquals(25.0 to "USD", Balances.parseApiyi("""{"success":true,"data":{"username":"不该读","quota":12500000,"used_quota":1}}""", NOW).money())
        assertEquals(95.5 to "USD", Balances.parseVercel("""{"balance":"95.50","total_used":"4.50"}""", NOW).money())
        fun deep(balance: String) = Balances.parseDeepInfra("""{"stripe_balance":$balance,"recent":1.5,"limit":null,"suspend_reason":null,"billing_address_info":{"name":"不该读"}}""", NOW).money()
        assertEquals(listOf(12.5 to "", -3.0 to "", 0.0 to ""), listOf(deep("-12.5"), deep("3"), deep("0")))
        assertEquals(12.5 to "USD", Balances.parseKilo("""{"id":"u1","email":"a@example.com","balance":{"credits":12.5,"isDepleted":false}}""", NOW).money())
        assertEquals(1500.0 to "points", Balances.parsePoe("""{"current_point_balance":1500}""", NOW).money())
        assertTrue(listOf(Balances.parsePpio("{}", Provider.PPIO, NOW), Balances.parseStepFun("{}", NOW), Balances.parseApiyi("""{"success":false}""", NOW), Balances.parseVercel("{}", NOW), Balances.parseDeepInfra("{}", NOW), Balances.parsePoe("{}", NOW)).all { it.isEmpty() })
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
