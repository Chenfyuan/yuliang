import Foundation
import Testing
@testable import YuanqueCore
@testable import YuanqueHost

@Suite struct SetupTests {
    private let bench = Bench()
    private var setup: ClaudeSetup { ClaudeSetup(folder: Folder(bench.data), claude: bench.url.appending(path: "claude").path) }

    private func run(_ input: String) async -> String? { await Commands.run(Launch(bench.data.appending(path: "claude-statusline.sh").path), timeout: 10, input: input)?.out }

    @Test func connectKeepsEverythingElse() async throws {
        #expect(setup.state() == .notFound)
        let before = "{\n  \"zeta\": 1.50,\n  \"statusLine\": {\n    \"type\": \"command\",\n    \"command\": \"echo mine\",\n    \"padding\": 2\n  },\n  \"alpha\": [\n    \"路径/\\\"x\\\"\"\n  ]\n}\n"
        bench.write("claude/settings.json", before)
        #expect(setup.state() == .ready && setup.heard() == .never)
        try setup.connect()
        let after = try #require(bench.read("claude/settings.json"))
        #expect(setup.state() == .connected && after.contains("\"zeta\": 1.50") && after.contains("\"padding\": 2") && after.contains("claude-statusline.sh\\\"\""))
        // 原来的状态栏照常显示，用量存下来
        #expect(await run("{}") == "mine\n" && setup.heard() == .noLimits)
        #expect(await run(#"{"rate_limits":{"five_hour":{"used_percentage":30}}}"#) == "mine\n" && setup.heard() == .working)
        #expect(ClaudeStatusLine.parse(bench.read("data/claude-status.json") ?? "", "a", at: .now).map(\.usedPercent) == [30])
        // 再接一次不会把自己当成原来的
        try setup.connect()
        #expect(bench.read("data/previous-statusline") == "echo mine")
        try setup.disconnect()
        #expect(bench.read("claude/settings.json") == before && !bench.exists("data/claude-statusline.sh") && setup.state() == .ready)
    }

    @Test func worksWithoutSettingsAndThroughLinks() async throws {
        try FileManager.default.createDirectory(at: bench.url.appending(path: "claude"), withIntermediateDirectories: true)
        try setup.connect()
        let out = await run(#"{"rate_limits":{"five_hour":{"used_percentage":30,"resets_at":1},"seven_day":{"used_percentage":61}}}"#)
        #expect(out?.contains("70%") == true && out?.contains("39%") == true)
        try setup.disconnect()
        #expect(bench.read("claude/settings.json") == "{}\n")
        // 指向别处的链接不换掉
        let real = bench.write("dotfiles/settings.json", "{}")
        try FileManager.default.removeItem(at: bench.url.appending(path: "claude/settings.json"))
        try FileManager.default.createSymbolicLink(at: bench.url.appending(path: "claude/settings.json"), withDestinationURL: real)
        try setup.connect()
        #expect(bench.read("dotfiles/settings.json")!.contains("statusLine"))
        #expect((try? FileManager.default.destinationOfSymbolicLink(atPath: bench.url.appending(path: "claude/settings.json").path)) != nil)
    }

    @Test(arguments: ["{ // 注释\n}", #"{"a":1,"a":2}"#, "[]", "{", #"{"a":01}"#])
    func brokenSettingsAreLeftAlone(text: String) {
        bench.write("claude/settings.json", text)
        #expect(setup.state() == .broken)
        #expect(throws: ApiError.self) { try setup.connect() }
        #expect(bench.read("claude/settings.json") == text)
    }

    @Test(arguments: [
        (#"{"env":{"ANTHROPIC_BASE_URL":"https://x"}}"#, true), (#"{"env":{"ANTHROPIC_BASE_URL":""}}"#, false), (#"{"env":{"OTHER":"1"}}"#, false), (#"{"apiKeyHelper":"x"}"#, true), ("{}", false),
    ])
    func noticesAnotherProvider(text: String, elsewhere: Bool) {
        bench.write("claude/settings.json", text)
        #expect(setup.usesAnotherProvider() == elsewhere)
    }

    @Test func jsonKeepsOrderAndNumbers() {
        let text = #"{"b":1e3,"a":{"z":[1,-0.5,true,null],"y":"\u4e2d\ud83d\ude00\n"}}"#
        var root = OrderedJSON(text)
        #expect(root?["a"]?["y"]?.string == "中😀\n")
        root?["c"] = .text("新")
        root?["b"] = nil
        #expect(OrderedJSON(root!.written()) == root && root!.written().contains("-0.5") && !root!.written().contains("1e3"))
    }
}
