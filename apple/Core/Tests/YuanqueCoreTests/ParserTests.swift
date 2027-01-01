import Foundation
import Testing
@testable import YuanqueCore

@Suite struct ParserTests {
    @Test func claudeStatusLine() {
        let got = ClaudeStatusLine.parse(#"{"session_id":"abc","cwd":"/secret/path","model":{"id":"x"},"rate_limits":{"five_hour":{"used_percentage":23.5,"resets_at":1738425600},"seven_day":{"used_percentage":41.2,"resets_at":1738857600}}}"#, at: now)
        #expect(got.map(\.window) == [.fiveHour, .week])
        #expect(got[0].usedPercent == 23.5 && got[0].resetsAt == Date(timeIntervalSince1970: 1_738_425_600))
        #expect(ClaudeStatusLine.parse(#"{"rate_limits":{"seven_day":{"used_percentage":8}}}"#, at: now).map(\.window) == [.week])
        for json in [#"{"model":{"id":"x"}}"#, #"{"rate_limits":null}"#, #"{"rate_limits":{"five_hour":{"used_percentage":null}}}"#, "not json", ""] {
            #expect(ClaudeStatusLine.parse(json, at: now).isEmpty)
        }
    }

    @Test func claudeUsageReport() {
        let report = #"{"type":"assistant","usage_report":{"rate_limits":{"limits":[{"kind":"session","percent":39,"resets_at":"2099-01-01T10:00:00Z"},{"kind":"weekly_all","percent":12.5,"resets_at":null},{"kind":"weekly_scoped","percent":90}]}}}"#
        let got = ClaudeUsage.parse("{\"type\":\"system\"}\n" + report, at: now)!
        #expect(got.map(\.window) == [.fiveHour, .week] && got.map(\.usedPercent) == [39, 12.5] && got[0].resetsAt != nil && got[1].resetsAt == nil)
        #expect(ClaudeUsage.parse(#"{"usage_report":{"rate_limits":null}}"#, at: now) == [])
        #expect(ClaudeUsage.parse("{}", at: now) == nil)
        #expect(ClaudeUsage.isTooOld(#"{"claude_code_version":"2.1.200"}"#) && !ClaudeUsage.isTooOld(#"{"claude_code_version":"2.1.273"}"#) && !ClaudeUsage.isTooOld(#"{"claude_code_version":"3.0"}"#))
        #expect(ClaudeUsage.login(#"{"loggedIn":true,"authMethod":"claude.ai"}"#) == "claude.ai" && ClaudeUsage.login(#"{"loggedIn":false}"#) == nil)
    }

    @Test func codexLogLines() {
        let got = CodexUsage.logLine(#"{"type":"event_msg","timestamp":"2026-03-28T15:01:00Z","payload":{"type":"token_count","info":{},"rate_limits":{"limit_id":"codex","primary":{"used_percent":9.0,"window_minutes":300,"resets_at":1774686045},"secondary":{"used_percent":14.0,"window_minutes":10080,"resets_at":1775186466},"plan_type":"plus"}}}"#)
        #expect(got.map(\.window) == [.fiveHour, .week] && got.map(\.usedPercent) == [9, 14] && got[0].observedAt == date("2026-03-28T15:01:00Z"))
        #expect(CodexUsage.logLine(#"{"timestamp":"2026-03-28T15:01:00Z","payload":{"type":"token_count","rate_limits":{"limit_id":"codex_bengalfox","primary":{"used_percent":0.0,"window_minutes":300}}}}"#).isEmpty)
        // Pro 目前没有 5 小时限制，周额度会出现在 primary 里
        #expect(CodexUsage.logLine(#"{"timestamp":"2026-03-28T15:01:00Z","payload":{"type":"token_count","rate_limits":{"primary":{"used_percent":36.0,"window_minutes":10080,"resets_at":1775186466},"secondary":null}}}"#).map(\.window) == [.week])
        #expect(CodexUsage.logLine(#"{"timestamp":"2025-10-01T00:00:00Z","payload":{"type":"token_count","rate_limits":{"primary":{"used_percent":5.0,"window_minutes":299,"resets_in_seconds":600}}}}"#).map(\.resetsAt) == [date("2025-10-01T00:10:00Z")])
    }

    @Test func codexAppServer() {
        let json = #"{"id":2,"result":{"ordinaryUsageAllowed":null,"rateLimits":{"limitId":"codex","planType":"plus","primary":{"usedPercent":12,"windowDurationMins":300,"resetsAt":1774686045},"secondary":{"usedPercent":36,"windowDurationMins":10080,"resetsAt":1775186466}}}}"#
        #expect(CodexUsage.rateLimits(json, at: now).map(\.usedPercent) == [12, 36])
        #expect(Plans.codex(json) == "Plus")
        // 没给出用了多少就当没读到，不能当成一点没用
        for empty in [#"{"id":2,"error":{"code":-32600,"message":"no"}}"#, #"{"id":2,"result":{"rateLimits":{"primary":{"windowDurationMins":300},"secondary":null}}}"#, #"{"id":2,"result":{"rateLimits":{"primary":{"usedPercent":null,"windowDurationMins":300}}}}"#] {
            #expect(CodexUsage.rateLimits(empty, at: now).isEmpty)
        }
        #expect(CodexUsage.rateLimits(#"{"id":2,"result":{"rateLimits":{"primary":{"usedPercent":0,"windowDurationMins":300}}}}"#, at: now).map(\.usedPercent) == [0])
        #expect(CodexUsage.replyId(json) == 2 && CodexUsage.replyId(#"{"id":2,"method":"something/asked"}"#) == nil)
        #expect(Plans.claude(#"{"loggedIn":true,"subscriptionType":"max"}"#) == "Max" && Plans.claude(#"{"subscriptionType":"something_new"}"#) == nil && Plans.claude("broken") == nil)
    }

    @Test func kiro() {
        let box = "\u{1B}[38;5;141m┃ Monthly credits:\u{1B}[0m ┃\n┃ ████ 58% (resets on 02/01) ┃\n┃   (588.00 of 1,000 covered in plan)  ┃\n┃ Bonus credits: ┃\n┃ 3.00/100 credits used, expires in 88 days ┃"
        let got = KiroUsage.parse(box, at: now)
        #expect(got.count == 1 && got[0].used == 588 && got[0].limit == 1000 && abs(got[0].usedShare! - 58.8) < 1e-9 && got[0].resetsAt == date("2027-02-01T00:00:00Z"))
        for none in ["Plan: Kiro Credit Pooling\nCredits used: 0.59 · Resets tomorrow, 5:30 AM", "(3.00 of 999999 covered in plan)"] { #expect(KiroUsage.parse(none, at: now).isEmpty) }
        #expect(KiroUsage.parse("(1.00 of 50 covered in plan)", at: now).map(\.resetsAt) == [date("2027-02-01T00:00:00Z")])
        #expect(KiroUsage.nextMonth(date("2026-12-31T23:59:00Z")) == date("2027-01-01T00:00:00Z"))
    }

    @Test func balances() {
        #expect(Balances.openRouter(Data(#"{"data":{"label":"k","limit":100,"limit_remaining":74.5,"usage":25.5}}"#.utf8), at: now).map(\.balance) == [74.5])
        #expect(Balances.openRouter(Data(#"{"data":{"limit":null,"limit_remaining":null}}"#.utf8), at: now).isEmpty)
        let wallet = Balances.deepSeek(Data(#"{"is_available":true,"balance_infos":[{"currency":"CNY","total_balance":"110.00"},{"currency":"USD","total_balance":"0.00"}]}"#.utf8), at: now)
        #expect(wallet.map(\.balance) == [110] && wallet.map(\.unit) == ["CNY"])
    }
}
