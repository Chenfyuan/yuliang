import Foundation
import Testing
@testable import YuanqueCore
@testable import YuanqueHost

@Suite struct CollectorTests {
    private let bench = Bench()
    private let report = #"{"type":"result","usage_report":{"rate_limits":{"limits":[{"kind":"session","percent":41,"resets_at":"2099-01-01T05:00:00Z"},{"kind":"weekly_all","percent":12,"resets_at":"2099-01-05T00:00:00Z"}]}}}"#

    private func ask(_ account: Account, plan: String? = nil) async -> Answer { await bench.official.ask(account, plan: plan) }

    /// 查额度时不读用户设置、不带别家的变量，所以 CC Switch 切走了也问得到。
    @Test func claudeIsAskedWithoutOtherProviders() async {
        bench.tool("claude", #"""
        echo "$* | $(pwd -P) | ${ANTHROPIC_BASE_URL-none} | ${CLAUDE_CONFIG_DIR-none}" >> "$(dirname "$0")/calls"
        case "$1" in
          auth) echo '{"loggedIn":true,"authMethod":"claude.ai","subscriptionType":"max","email":"someone@example.com"}' ;;
          *) echo '\#(report)' ;;
        esac
        """#)
        let answer = await ask(Account(.claudeCode, id: "a"))
        #expect(answer.trouble == nil && answer.plan == "Max" && answer.readings.map(\.usedPercent) == [41, 12] && answer.readings.allSatisfy { $0.account == "a" })
        let calls = bench.read("bin/calls")?.split(separator: "\n") ?? []
        #expect(calls.count == 2 && calls[0].contains("-p /usage --output-format stream-json --verbose --safe-mode --no-session-persistence --setting-sources local") && calls[0].contains("/data | none | none"))
        // 套餐知道了就不再问；分开登录的带上自己的文件夹
        let second = await ask(Account(.claudeCode, name: "公司", folder: "/tmp/x y", id: "b"), plan: "Pro")
        #expect(second.plan == nil && bench.read("bin/calls")?.split(separator: "\n").count == 3 && bench.read("bin/calls")!.contains("none | /tmp/x y"))
    }

    @Test(arguments: [
        (#"{"loggedIn":false}"#, Trouble.signedOut, true),
        (#"{"loggedIn":true,"authMethod":"api_key"}"#, .otherProvider, true),
        (#"{"loggedIn":true,"authMethod":"claude.ai"}"#, .failed, false),
    ])
    func claudeSaysWhyThereIsNoReport(status: String, trouble: Trouble, fixable: Bool) async {
        bench.tool("claude", "case \"$1\" in auth) echo '\(status)' ;; *) echo '{\"type\":\"result\"}' ;; esac")
        let answer = await ask(Account(.claudeCode))
        #expect(answer.trouble == trouble && (answer.fix?.command.hasSuffix("claude auth login") ?? false) == fixable)
    }

    @Test func missingAndOldPrograms() async {
        let missing = await ask(Account(.claudeCode))
        #expect(missing.trouble == .notInstalled && missing.fix?.command.contains("https://claude.ai/install.sh") == true)
        #expect(await ask(Account(.grok)).trouble == .notInstalled)
        bench.tool("claude", #"echo '{"type":"system","claude_code_version":"2.1.9"}'"#)
        #expect(await ask(Account(.claudeCode)).trouble == .tooOld)
        bench.tool("grok", "echo \"error: unknown command 'usage'\" >&2; exit 2")
        #expect(await ask(Account(.grok)).trouble == .tooOld)
    }

    @Test func codexAnswersThroughItsServer() async {
        bench.tool("codex", #"""
        read a; echo '{"method":"note"}'; echo '{"id":1,"result":{}}'
        read b; read c
        echo '{"id":2,"result":{"rateLimits":{"planType":"plus","primary":{"usedPercent":12,"windowDurationMins":300,"resetsAt":4070908800},"secondary":{"usedPercent":36,"windowDurationMins":10080,"resetsAt":4071340800}}}}'
        sleep 30
        """#)
        let start = Date.now
        let answer = await ask(Account(.codex, id: "c"))
        #expect(answer.plan == "Plus" && answer.readings.map(\.usedPercent) == [12, 36] && Date.now.timeIntervalSince(start) < 10)
        bench.tool("codex", "exit 1")
        #expect(await ask(Account(.codex)).trouble == .failed)
        bench.tool("codex", #"read a; echo '{"id":1,"result":{}}'; read b; read c; echo '{"id":2,"error":{"message":"codex account authentication required to read rate limits"}}'"#)
        #expect(await ask(Account(.codex)).trouble == .signedOut)
    }

    @Test func copilotTalksInFrames() async {
        func tool(_ reply: String) { bench.tool("copilot", "head -c 20 > /dev/null\nprintf 'Content-Length: 20\\r\\n\\r\\n{\"method\":\"session\"}'\nprintf 'Content-Length: \(reply.utf8.count)\\r\\n\\r\\n%s' '\(reply)'\nsleep 30") }
        tool(#"{"id":1,"result":{"quotaSnapshots":{"premium_interactions":{"isUnlimitedEntitlement":false,"entitlementRequests":300,"usedRequests":75,"remainingPercentage":75,"resetDate":"2099-02-01T00:00:00Z"}}}}"#)
        let answer = await ask(Account(.copilot))
        #expect(answer.readings.map(\.usedPercent) == [25] && answer.readings.first?.limit == 300)
        tool(#"{"id":1,"error":{"code":-32603,"message":"Not authenticated"}}"#)
        #expect(await ask(Account(.copilot)).trouble == .signedOut)
    }

    @Test func grokAndKiro() async {
        bench.tool("grok", #"[ "$*" = "usage --json" ] && echo '{"status":"ok","plan":"Pro","period":"weekly","usedPercent":42.5,"resetsAt":"2099-06-08T00:00:00Z","partialFailure":null}'"#)
        let grok = await ask(Account(.grok))
        #expect(grok.plan == "Pro" && grok.readings.map(\.window) == [.week])
        bench.tool("kiro-cli", "echo 'Credits used: 590 / 1,000'")
        #expect(await ask(Account(.kiro)).readings.first?.used == 590)
    }

    /// 到时间就结束它，连同它自己又开的程序，不留在后台。
    @Test func slowProgramsAreStopped() async {
        let tool = bench.tool("slow", "sleep 60 & echo $! > \"$(dirname \"$0\")/child\"; wait")
        let start = Date.now
        #expect(await Commands.run(tool, timeout: 1) == nil)
        #expect(Date.now.timeIntervalSince(start) < 10)
        try? await Task.sleep(for: .milliseconds(300))
        let child = Int32(bench.read("bin/child")?.trimmingCharacters(in: .whitespacesAndNewlines) ?? "") ?? 0
        #expect(child > 0 && kill(child, 0) != 0)
    }

    @Test func bigOutputAndInput() async {
        let cat = Launch("/bin/cat")
        let text = String(repeating: "一行字\n", count: 200_000)
        #expect(await Commands.run(cat, timeout: 20, input: text)?.out == text)
        #expect(await Commands.run(Launch("/bin/sh", ["-c", "echo bad >&2; exit 3"]), timeout: 5) == Output(code: 3, out: "", err: "bad\n"))
        #expect(await Commands.run(Launch("/no/such/file"), timeout: 5) == nil)
    }

    @Test func commandsForTheTerminal() {
        let launch = Launch("/Users/me/Library/Application Support/claude", environment: ["CLAUDE_CONFIG_DIR": "/a b/it's", "ANTHROPIC_API_KEY": nil])
        #expect(launch.typed("auth login") == #"env -u ANTHROPIC_API_KEY CLAUDE_CONFIG_DIR='/a b/it'\''s' '/Users/me/Library/Application Support/claude' auth login"#)
        #expect(Launch("/usr/local/bin/claude").typed("update") == "/usr/local/bin/claude update")
    }

    @Test func codexLogsAndUsage() async throws {
        func day(_ name: String, _ lines: [String]) { bench.write("codex/sessions/2027/01/\(name)/rollout-\(name).jsonl", lines.joined(separator: "\n") + "\n") }
        let at = Instant.text(.now - .hour)
        day("01", [#"{"timestamp":"2026-10-01T01:00:00Z","type":"event_msg","payload":{"type":"token_count","info":{"total_token_usage":{"input_tokens":10,"output_tokens":1}},"rate_limits":{"limit_id":"codex","primary":{"used_percent":5,"window_minutes":300,"resets_at":1798768800}}}}"#])
        day("02", [#"{"timestamp":"\#(at)","type":"event_msg","payload":{"type":"token_count","info":{"total_token_usage":{"input_tokens":1000,"cached_input_tokens":400,"output_tokens":50}},"rate_limits":{"limit_id":"codex","primary":{"used_percent":9,"window_minutes":300,"resets_at":4070908800}}}}"#,
                   #"{"timestamp":"\#(at)","type":"event_msg","payload":{"type":"token_count","info":{"total_token_usage":{"input_tokens":1500,"cached_input_tokens":400,"output_tokens":80}}}}"#, "broken"])
        let account = Account(.codex, folder: bench.url.appending(path: "codex").path, id: "c")
        let logs = CodexLogs(account)
        #expect(logs.poll().map(\.usedPercent) == [9] && logs.poll().isEmpty)

        let claude = Account(.claudeCode, folder: bench.url.appending(path: "claude").path, id: "a")
        let line = #"{"type":"assistant","timestamp":"\#(at)","message":{"id":"m1","model":"claude-x","usage":{"input_tokens":100,"cache_creation_input_tokens":20,"cache_read_input_tokens":9999,"output_tokens":5}}}"#
        bench.write("claude/projects/p/one.jsonl", line + "\n" + line.replacing(#""output_tokens":5"#, with: #""output_tokens":30"#) + "\n")
        bench.write("claude/projects/p/two.jsonl", line + "\n" + line.replacing("claude-x", with: "glm-5").replacing("m1", with: "m2") + "\n" + line.replacing("m1", with: "m3").dropLast(10))
        let usage = UsageLog()
        var spends = await usage.read([claude, account])
        #expect(spends.filter { $0.account == "a" }.map(\.tokens) == [150] && spends.filter { $0.account == "c" }.reduce(0) { $0 + $1.tokens } == 1180)
        // 没写完的那一行，写完后再算
        let half = try FileHandle(forWritingTo: bench.url.appending(path: "claude/projects/p/two.jsonl"))
        try half.seekToEnd()
        try half.write(contentsOf: Data((String(line.suffix(10)) + "\n").utf8))
        spends = await usage.read([claude])
        #expect(spends.map(\.tokens) == [275])
    }
}

/// 真的官方 Claude Code，在没登录的机器上。自动测试里才装了它。
@Suite(.enabled(if: ProcessInfo.processInfo.environment["YUANQUE_TEST_CLAUDE"] == "1")) struct RealClaudeTests {
    @Test func signedOut() async throws {
        let bench = Bench()
        let account = Account(.claudeCode, folder: bench.url.appending(path: "claude").path), official = Official(data: bench.data)
        let program = try #require(await official.program(account))
        #expect(program.file.hasSuffix("/claude"))
        #expect(await official.ask(account, plan: nil).trouble == .signedOut)
        #expect(await official.isSignedIn(account) == false)
    }
}
