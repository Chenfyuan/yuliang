import Foundation
import Testing
@testable import YuanqueCore

@Suite(.chinese) struct ParserTests {
    @Test func claudeStatusLine() {
        let got = ClaudeStatusLine.parse(#"{"session_id":"abc","cwd":"/secret/path","model":{"id":"x"},"rate_limits":{"five_hour":{"used_percentage":23.5,"resets_at":1738425600},"seven_day":{"used_percentage":41.2,"resets_at":1738857600}}}"#, claude, at: now)
        #expect(got.map(\.window) == [.fiveHour, .week])
        #expect(got[0].usedPercent == 23.5 && got[0].resetsAt == Date(timeIntervalSince1970: 1_738_425_600))
        #expect(ClaudeStatusLine.parse(#"{"rate_limits":{"seven_day":{"used_percentage":8}}}"#, claude, at: now).map(\.window) == [.week])
        for json in [#"{"model":{"id":"x"}}"#, #"{"rate_limits":null}"#, #"{"rate_limits":{"five_hour":{"used_percentage":null}}}"#, "not json", ""] {
            #expect(ClaudeStatusLine.parse(json, claude, at: now).isEmpty)
        }
    }

    @Test func claudeUsageReport() {
        let report = #"{"type":"assistant","usage_report":{"rate_limits":{"limits":[{"kind":"session","percent":39,"resets_at":"2099-01-01T10:00:00Z"},{"kind":"weekly_all","percent":12.5,"resets_at":null},{"kind":"weekly_scoped","percent":90}]}}}"#
        let got = ClaudeUsage.parse("{\"type\":\"system\"}\n" + report, claude, at: now)!
        #expect(got.map(\.window) == [.fiveHour, .week] && got.map(\.usedPercent) == [39, 12.5] && got[0].resetsAt != nil && got[1].resetsAt == nil)
        #expect(ClaudeUsage.parse(#"{"usage_report":{"rate_limits":null}}"#, claude, at: now) == [])
        #expect(ClaudeUsage.parse("{}", claude, at: now) == nil)
        #expect(ClaudeUsage.isTooOld(#"{"claude_code_version":"2.1.200"}"#) && !ClaudeUsage.isTooOld(#"{"claude_code_version":"2.1.273"}"#) && !ClaudeUsage.isTooOld(#"{"claude_code_version":"3.0"}"#))
        #expect(ClaudeUsage.login(#"{"loggedIn":true,"authMethod":"claude.ai"}"#) == "claude.ai" && ClaudeUsage.login(#"{"loggedIn":false}"#) == nil)
    }

    @Test func codexLogLines() {
        let got = CodexUsage.logLine(#"{"type":"event_msg","timestamp":"2026-03-28T15:01:00Z","payload":{"type":"token_count","info":{},"rate_limits":{"limit_id":"codex","primary":{"used_percent":9.0,"window_minutes":300,"resets_at":1774686045},"secondary":{"used_percent":14.0,"window_minutes":10080,"resets_at":1775186466},"plan_type":"plus"}}}"#, codex)
        #expect(got.map(\.window) == [.fiveHour, .week] && got.map(\.usedPercent) == [9, 14] && got[0].observedAt == date("2026-03-28T15:01:00Z"))
        #expect(CodexUsage.logLine(#"{"timestamp":"2026-03-28T15:01:00Z","payload":{"type":"token_count","rate_limits":{"limit_id":"codex_bengalfox","primary":{"used_percent":0.0,"window_minutes":300}}}}"#, codex).isEmpty)
        // Pro 目前没有 5 小时限制，周额度会出现在 primary 里
        #expect(CodexUsage.logLine(#"{"timestamp":"2026-03-28T15:01:00Z","payload":{"type":"token_count","rate_limits":{"primary":{"used_percent":36.0,"window_minutes":10080,"resets_at":1775186466},"secondary":null}}}"#, codex).map(\.window) == [.week])
        #expect(CodexUsage.logLine(#"{"timestamp":"2025-10-01T00:00:00Z","payload":{"type":"token_count","rate_limits":{"primary":{"used_percent":5.0,"window_minutes":299,"resets_in_seconds":600}}}}"#, codex).map(\.resetsAt) == [date("2025-10-01T00:10:00Z")])
    }

    @Test func codexAppServer() {
        let json = #"{"id":2,"result":{"ordinaryUsageAllowed":null,"rateLimits":{"limitId":"codex","planType":"plus","primary":{"usedPercent":12,"windowDurationMins":300,"resetsAt":1774686045},"secondary":{"usedPercent":36,"windowDurationMins":10080,"resetsAt":1775186466}}}}"#
        #expect(CodexUsage.rateLimits(json, codex, at: now).map(\.usedPercent) == [12, 36])
        #expect(Plans.codex(json) == "Plus")
        // 没给出用了多少就当没读到，不能当成一点没用
        for empty in [#"{"id":2,"error":{"code":-32600,"message":"no"}}"#, #"{"id":2,"result":{"rateLimits":{"primary":{"windowDurationMins":300},"secondary":null}}}"#, #"{"id":2,"result":{"rateLimits":{"primary":{"usedPercent":null,"windowDurationMins":300}}}}"#] {
            #expect(CodexUsage.rateLimits(empty, codex, at: now).isEmpty)
        }
        #expect(CodexUsage.rateLimits(#"{"id":2,"result":{"rateLimits":{"primary":{"usedPercent":0,"windowDurationMins":300}}}}"#, claude, at: now).map(\.usedPercent) == [0])
        #expect(CodexUsage.replyId(json) == 2 && CodexUsage.replyId(#"{"id":2,"method":"something/asked"}"#) == nil)
        #expect(Plans.claude(#"{"loggedIn":true,"subscriptionType":"max"}"#) == "Max" && Plans.claude(#"{"subscriptionType":"something_new"}"#) == nil && Plans.claude("broken") == nil)
    }

    @Test func kiroBox() {
        let box = "\u{1B}[38;5;141m┃ Monthly credits:\u{1B}[0m ┃\n┃ ████ 58% (resets on 02/01) ┃\n┃   (588.00 of 1,000 covered in plan)  ┃\n┃ Bonus credits: ┃\n┃ 3.00/100 credits used, expires in 88 days ┃"
        let got = KiroUsage.parse(box, kiro, at: now)
        #expect(got.count == 1 && got[0].used == 588 && got[0].limit == 1000 && abs(got[0].usedShare! - 58.8) < 1e-9 && got[0].resetsAt == date("2027-02-01T00:00:00Z"))
        for none in ["Plan: Kiro Credit Pooling\nCredits used: 0.59 · Resets tomorrow, 5:30 AM", "(3.00 of 999999 covered in plan)"] { #expect(KiroUsage.parse(none, kiro, at: now).isEmpty) }
        #expect(KiroUsage.parse("(1.00 of 50 covered in plan)", kiro, at: now).map(\.resetsAt) == [date("2027-02-01T00:00:00Z")])
        #expect(KiroUsage.nextMonth(date("2026-12-31T23:59:00Z")) == date("2027-01-01T00:00:00Z"))
    }

    private func read(_ provider: Provider, _ region: Region?, _ json: String) throws -> [Reading] { try KeyReplies.parse(provider, region, Data(json.utf8), "x", at: now) }

    @Test func balances() throws {
        #expect(try read(.openRouter, nil, #"{"data":{"label":"k","limit":100,"limit_remaining":74.5,"usage":25.5}}"#).map(\.balance) == [74.5])
        #expect(try read(.openRouter, nil, #"{"data":{"limit":null,"limit_remaining":null}}"#).isEmpty)
        let wallet = try read(.deepSeek, nil, #"{"is_available":true,"balance_infos":[{"currency":"CNY","total_balance":"110.00"},{"currency":"USD","total_balance":"0.00"}]}"#)
        #expect(wallet.map(\.balance) == [110] && wallet.map(\.unit) == ["CNY"])
        let kimi = #"{"code":0,"data":{"available_balance":49.58894,"voucher_balance":46.58893,"cash_balance":3.00001},"scode":"0x0","status":true}"#
        #expect(try read(.moonshot, .china, kimi).map(\.unit) == ["CNY"] && read(.moonshot, .global, kimi).map(\.unit) == ["USD"] && read(.moonshot, .china, kimi)[0].balance == 49.58894)
        #expect(try read(.siliconFlow, .china, #"{"code":20000,"message":"OK","status":true,"data":{"name":"n","email":"e","balance":"0.88","chargeBalance":"88.00","totalBalance":"88.88"}}"#).map(\.balance) == [88.88])
        #expect(try read(.siliconFlow, .china, "{}").isEmpty)
    }

    @Test func miniMax() throws {
        func plan(_ status: Int, _ used: String = "40", _ total: String = "100", code: Int = 0) -> String {
            #"{"model_remains":[{"model_name":"general","current_interval_used_percent":"\#(used)","current_interval_total_percent":"\#(total)","current_interval_status":\#(status),"end_time":1798797600000,"current_weekly_used_percent":"12","current_weekly_total_percent":"100","current_weekly_status":1,"weekly_end_time":1799229600000}],"base_resp":{"status_code":\#(code),"status_msg":"x"}}"#
        }
        let got = try read(.miniMax, .global, plan(1))
        #expect(got.map(\.window) == [.fiveHour, .week] && got.map(\.usedPercent) == [40, 12] && got[0].resetsAt == Date(timeIntervalSince1970: 1_798_797_600))
        #expect(try read(.miniMax, .global, plan(1, "30", "150"))[0].usedPercent == 20)
        #expect(try read(.miniMax, .global, plan(2))[0].usedPercent == 100)
        #expect(try read(.miniMax, .global, plan(3)).map(\.window) == [.week])
        #expect(throws: ApiError(401, "Key 不对")) { _ = try read(.miniMax, .china, plan(1, code: 1016)) }
        #expect(throws: ApiError.self) { _ = try read(.miniMax, .china, "{}") }
    }

    @Test func grokAndCopilot() {
        let grok = #"{"status":"ok","plan":"Pro","period":"weekly","usedPercent":42.5,"resetsAt":"2026-06-08T00:00:00Z","payAsYouGo":{"mode":"disabled"},"partialFailure":null}"#
        #expect(GrokUsage.parse(grok, "g", at: now)?.map(\.window) == [.week] && GrokUsage.parse(grok, "g", at: now)?[0].usedPercent == 42.5 && GrokUsage.plan(grok) == "Pro")
        #expect(GrokUsage.parse(grok.replacing("weekly", with: "daily"), "g", at: now) == [])
        for bad in [grok.replacing("\"ok\"", with: "\"error\""), grok.replacing("null", with: "{\"x\":1}"), "", "error: unknown command"] { #expect(GrokUsage.parse(bad, "g", at: now) == nil) }
        let quota = #"{"jsonrpc":"2.0","id":1,"result":{"quotaSnapshots":{"premium_interactions":{"isUnlimitedEntitlement":false,"entitlementRequests":300,"usedRequests":75,"remainingPercentage":75,"overage":0,"resetDate":"2027-02-01T00:00:00Z"}}}}"#
        let got = CopilotUsage.parse(quota, "c", at: now)
        #expect(got?.count == 1 && got?[0].usedPercent == 25 && got?[0].used == 75 && got?[0].limit == 300 && got?[0].resetsAt == date("2027-02-01T00:00:00Z"))
        #expect(CopilotUsage.parse(quota.replacing("300", with: "-1"), "c", at: now) == [])
        let out = #"{"jsonrpc":"2.0","id":1,"error":{"code":-32603,"message":"Not authenticated"}}"#
        #expect(CopilotUsage.parse(out, "c", at: now) == nil && CopilotUsage.isSignedOut(out) && !CopilotUsage.isSignedOut(quota))
    }

    /// Key 只发给它自己的服务商，国内版和国际版分开。
    @Test func keysGoToTheirOwnService() async throws {
        let services: [(Provider, Region, String)] = [(.miniMax, .china, "api.minimax.cn"), (.miniMax, .global, "api.minimax.io"), (.moonshot, .china, "api.moonshot.cn"), (.moonshot, .global, "api.moonshot.ai"),
                                         (.siliconFlow, .china, "api.siliconflow.cn"), (.siliconFlow, .global, "api.siliconflow.com"), (.openRouter, .global, "openrouter.ai"), (.deepSeek, .global, "api.deepseek.com")]
        for (provider, region, host) in services {
            let api = KeyApi(Http { request in
                #expect(request.url?.host() == host && request.url?.scheme == "https" && request.value(forHTTPHeaderField: "Authorization") == "Bearer k")
                return (Data(), 401)
            })
            await #expect(throws: ApiError(401, "Key 不对")) { _ = try await api.read(Account(provider, region: region), key: "k") }
        }
    }
}
