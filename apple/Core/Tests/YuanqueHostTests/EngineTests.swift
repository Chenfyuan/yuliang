import Foundation
import Testing
@testable import YuanqueCore
@testable import YuanqueHost

@MainActor @Suite struct EngineTests {
    private let bench = Bench()

    private func engine(_ http: Http = Http { _ in throw URLError(.notConnectedToInternet) }) -> Engine {
        let folder = Folder(bench.data)
        return Engine(Store(folder, secrets: MemorySecrets(), http: http), bench.official, ClaudeSetup(folder: folder, claude: bench.url.appending(path: "claude").path))
    }

    private func until(_ seconds: Double = 15, _ done: () -> Bool) async -> Bool {
        let limit = Date.now + seconds
        while !done() {
            if Date.now > limit { return false }
            try? await Task.sleep(for: .milliseconds(100))
        }
        return true
    }

    /// 找到装了的工具，自动加上、问到额度、存下来，下次打开还在。
    @Test func findsToolsAndRemembers() async {
        bench.tool("grok", #"echo '{"status":"ok","plan":"Pro","period":"weekly","usedPercent":42.5,"resetsAt":"2099-06-08T00:00:00Z"}'"#)
        let first = engine()
        first.start()
        #expect(await until { !first.store.state.readings.isEmpty })
        #expect(first.store.state.config.accounts.map(\.provider) == [.grok] && first.installed[.grok] == true && first.installed[.kiro] == false)
        first.store.jobs.stop()
        let second = engine()
        let board = Board(second.store.state, now: .now)
        #expect(board.accounts.map(\.title) == ["Grok"] && board.accounts[0].plan == "Pro" && board.accounts[0].short == "57%")
        // 移除过的不再自动加回来
        await second.remove(second.store.state.config.accounts[0].id)
        second.start()
        #expect(await until { !second.installed.isEmpty })
        #expect(second.store.state.config.accounts.isEmpty && second.store.state.readings.isEmpty)
        second.store.jobs.stop()
    }

    /// 登录成了才加进来，移除时退出登录并删掉自己建的文件夹；别人的文件夹不动。
    @Test func anotherAccountComesAndGoes() async throws {
        bench.tool("claude", #"""
        case "$*" in
          "auth status --json") [ -e "$CLAUDE_CONFIG_DIR/in" ] && echo '{"loggedIn":true,"authMethod":"claude.ai"}' || echo '{"loggedIn":false}' ;;
          "auth logout") echo "$CLAUDE_CONFIG_DIR" >> "$(dirname "$0")/out" ;;
        esac
        """#)
        let engine = engine()
        func make(_ name: String) throws -> Account {
            let id = Account.newID()
            let folder = bench.data.appending(path: "claude/\(id)")
            try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
            return Account(.claudeCode, name: name, folder: folder.path, id: id)
        }
        let company = try make("公司")
        engine.watch(company, every: .milliseconds(100))
        #expect(engine.signingIn == company)
        try await Task.sleep(for: .milliseconds(500))
        #expect(engine.store.state.config.accounts.isEmpty)
        bench.write("data/claude/\(company.id)/in", "")
        #expect(await until { engine.signingIn == nil })
        #expect(engine.store.state.config.accounts == [company] && engine.isOurs(company))

        let other = try make("不要了")
        engine.watch(other, every: .milliseconds(100))
        engine.cancelSignIn()
        #expect(engine.signingIn == nil && !bench.exists("data/claude/\(other.id)"))

        bench.write("mine/in", "")
        try await engine.use(bench.url.appending(path: "mine"), .claudeCode, name: "自己的")
        #expect(engine.store.state.config.accounts.count == 2)
        for account in engine.store.state.config.accounts { await engine.remove(account.id) }
        #expect(engine.store.state.config.accounts.isEmpty && !bench.exists("data/claude/\(company.id)") && bench.exists("mine/in"))
        #expect(bench.read("bin/out")?.split(separator: "\n").map(String.init) == [company.folder!])
    }

    /// 填 Key 的服务：先问通再存；同步只推自己的，别的电脑的合进来。
    @Test func keysAndSync() async throws {
        let sent = Commands.Box<[String]>([])
        let http = Http { request in
            let path = request.url!.path()
            if path == "/user/balance" { return request.value(forHTTPHeaderField: "Authorization") == "Bearer good" ? (Data(#"{"balance_infos":[{"currency":"CNY","total_balance":"36.80"}]}"#.utf8), 200) : (Data(), 401) }
            if path == "/v2/push" { sent.value.append(String(decoding: request.httpBody!, as: UTF8.self)); return (Data("{}".utf8), 200) }
            let at = Instant.text(.now)
            return (Data(#"{"name":"我的后端","os":"server","cursor":"1","devices":[{"name":"书房电脑","os":"windows","seenAt":"\#(at)"}],"accounts":[{"id":"aaaaaaaaaa","provider":"CODEX","plan":"Plus","from":"书房电脑"}],"readings":[{"account":"aaaaaaaaaa","window":"WEEK","observedAt":"\#(at)","source":"OFFICIAL_API","usedPercent":36}],"usage":[{"account":"aaaaaaaaaa","hour":"\#(at)","tokens":7}],"ranOut":[]}"#.utf8), 200)
        }
        let store = engine(http).store
        store.device = DeviceInfo(name: "我的 Mac", os: "mac")
        let account = Account(.deepSeek)
        #expect(await store.tryKey(account, "bad") != nil && store.state.config.accounts.isEmpty)
        #expect(await store.tryKey(account, " good ") == nil && store.state.readings.map(\.balance) == [36.8])
        #expect(await store.connect(End(name: "", addresses: [URL(string: "http://127.0.0.1:1")!]), "t") == nil)
        #expect(store.state.config.ends.map(\.name) == ["我的后端"] && store.state.groups.map(\.key.title) == ["Codex", "DeepSeek"] && store.spends.map(\.tokens) == [7])
        await store.refreshNow()
        #expect(sent.value.count == 1 && sent.value[0].contains(account.id) && !sent.value[0].contains("aaaaaaaaaa") && !sent.value[0].contains("good"))
        store.disconnect(store.state.config.ends[0].id)
        #expect(store.state.groups.map(\.key.title) == ["DeepSeek"] && store.spends.isEmpty && store.state.devices.isEmpty)
    }
}
