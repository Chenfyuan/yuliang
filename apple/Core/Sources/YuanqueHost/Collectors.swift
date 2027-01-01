#if os(macOS)
import Foundation
import YuanqueCore

/// 一件在终端里办的事。登录全程由官方程序完成，圆缺不碰密码和令牌。
enum Fixes {
    private static var after: String { L("登录由它自己完成，圆缺看不到你的密码和令牌。以后不用打开它，圆缺每 5 分钟问它一次，不消耗额度。") }

    /// 安装命令出自 https://code.claude.com/docs/en/setup，装好后的位置也是。
    static var installClaude: Fix {
        Fix(button: L("安装并登录"), title: L("安装官方的 Claude Code 终端版"),
            explain: Format.paragraph(L("会打开“终端”，下载 Anthropic 官方的 Claude Code 终端版，再打开浏览器让你登录 Claude 账号。"), after),
            command: #"curl -fsSL https://claude.ai/install.sh | bash && "$HOME/.local/bin/claude" auth login"#)
    }

    static func updateClaude(_ program: Launch) -> Fix {
        Fix(button: L("更新"), title: L("更新 Claude Code"), explain: L("会打开“终端”，让 Claude Code 更新到最新版。更新后才能查到套餐额度。"), command: program.typed("update"))
    }

    static func login(_ provider: Provider, _ program: Launch) -> Fix {
        let account = switch provider {
        case .claudeCode: L("Claude 账号")
        case .codex: L("ChatGPT 账号")
        case .copilot: L("GitHub 账号")
        default: L("\(provider.name) 账号")
        }
        return Fix(button: L("登录"), title: L("用 \(provider.name) 登录"),
                   explain: Format.paragraph(L("会打开“终端”，由官方的 \(provider.name) 打开浏览器，让你登录 \(account)。"), after), command: program.typed(loginCommand(provider)))
    }

    static func loginCommand(_ provider: Provider) -> String { provider == .claudeCode ? "auth login" : "login" }
}

/// 找官方程序、带上账户自己的文件夹，各家都一样。
struct Official: Sendable {
    /// 放数据的文件夹，问的时候在这里运行，不会读到你项目里的设置。
    let data: URL
    var find: @Sendable (String) -> Launch? = { Commands.find($0) }

    static func command(_ provider: Provider) -> String {
        switch provider {
        case .claudeCode: "claude"
        case .kiro: "kiro-cli"
        case .copilot: "copilot"
        case .grok: "grok"
        default: "codex"
        }
    }

    func program(_ account: Account) async -> Launch? {
        let (find, name) = (find, Self.command(account.provider))
        guard var program = await Commands.background({ find(name) }) else { return nil }
        program.folder = data.path
        if let folder = account.folder { program.environment[account.provider == .codex ? "CODEX_HOME" : "CLAUDE_CONFIG_DIR"] = folder }
        return program
    }

    func ask(_ account: Account, plan: String?) async -> Answer {
        guard let program = await program(account) else { return missing(account) }
        return switch account.provider {
        case .claudeCode: await claude(account, program, plan)
        case .codex: await codex(account, program)
        case .grok: await grok(account, program)
        case .copilot: await copilot(account, program)
        case .kiro: await kiro(account, program)
        default: Answer(.failed)
        }
    }

    private func missing(_ account: Account) -> Answer {
        switch account.provider {
        case .claudeCode: return Answer(.notInstalled, L("没找到官方的终端版"), fix: Fixes.installClaude)
        case .codex:
            let logs = FileManager.default.fileExists(atPath: CodexLogs.home(account) + "/sessions")
            return Answer(.notInstalled, logs ? L("没找到 codex 命令，只读会话日志") : L("没找到 \(account.provider.name)"), partial: logs)
        default: return Answer(.notInstalled, L("没找到 \(account.provider.name)"))
        }
    }

    // MARK: Claude Code

    /// 用了其中任何一个，Claude Code 就不用订阅登录，改用别的供应商或者 API Key。
    /// 顺序见 https://code.claude.com/docs/en/authentication 的 Authentication precedence。
    static let overrides = ["CLAUDE_CODE_USE_BEDROCK", "CLAUDE_CODE_USE_VERTEX", "CLAUDE_CODE_USE_FOUNDRY", "ANTHROPIC_AUTH_TOKEN", "ANTHROPIC_API_KEY", "ANTHROPIC_BASE_URL", "ANTHROPIC_PROFILE"]

    /// --safe-mode 不加载你的 hooks、插件和 MCP，--no-session-persistence 不留会话记录。
    private static func usage(_ program: Launch) -> Launch {
        program.with("-p", "/usage", "--output-format", "stream-json", "--verbose", "--safe-mode", "--no-session-persistence")
    }

    static func alone(_ program: Launch) -> Launch {
        var program = program
        for name in overrides { program.environment[name] = .some(nil) }
        return program
    }

    private func claude(_ account: Account, _ program: Launch, _ plan: String?) async -> Answer {
        // CC Switch 之类把别家的地址写在用户设置里。这里只问订阅额度，所以先不读用户设置，切走了也照样问得到
        var result = await Commands.run(Self.usage(Self.alone(program)).with("--setting-sources", "local"), timeout: 60)
        var readings = ClaudeUsage.parse(result?.out ?? "", account.id, at: .now)
        var said = (result?.out ?? "") + (result?.err ?? "")
        if readings?.isEmpty ?? true {
            // 这样问不出来，就照它平时的设置再问一次
            let again = await Commands.run(Self.usage(program), timeout: 60)
            result = again ?? result
            said += (again?.out ?? "") + (again?.err ?? "")
            readings = ClaudeUsage.parse(again?.out ?? "", account.id, at: .now) ?? readings
        }
        guard result != nil else { return Answer(.failed, L("Claude Code 没有回应")) }
        if let readings {
            if readings.isEmpty { return Answer(.failed, L("Claude Code 暂时查不到套餐用量，过几分钟会再试")) }
            // 套餐不会天天变，知道了就不再问
            guard plan == nil else { return Answer(readings) }
            return Answer(readings, plan: Plans.claude(await status(program)))
        }
        if ClaudeUsage.isTooOld(said) { return Answer(.tooOld, L("Claude Code 的版本太旧"), fix: Fixes.updateClaude(program)) }
        return switch ClaudeUsage.login(await status(program)) {
        case nil: Answer(.signedOut, L("Claude Code 还没登录"), fix: Fixes.login(.claudeCode, program))
        case "claude.ai": Answer(.failed, L("Claude Code 没给出套餐用量"))
        default: Answer(.otherProvider, L("Claude Code 正在用其他供应商"), fix: Fixes.login(.claudeCode, program))
        }
    }

    private func status(_ program: Launch) async -> String { await Commands.run(program.with("auth", "status"), timeout: 30)?.out ?? "" }

    // MARK: Codex

    /// 问官方 CLI 自带的 app-server 要当前额度，登录由 Codex 自己处理，我们拿不到也不需要令牌。
    private func codex(_ account: Account, _ program: Launch) async -> Answer {
        enum Reply: Sendable { case said(String), nothing }
        let reply = await Commands.talk(program.with("app-server"), timeout: 25) { dialog -> Reply in
            func wait(_ id: Int) -> String? {
                while let line = dialog.line() { if CodexUsage.replyId(line) == id { return line } }
                return nil
            }
            dialog.send(#"{"id":1,"method":"initialize","params":{"clientInfo":{"name":"yuanque","title":"Yuanque","version":"2"}}}"# + "\n")
            guard wait(1) != nil else { return .nothing }
            dialog.send(#"{"method":"initialized"}"# + "\n" + #"{"id":2,"method":"account/rateLimits/read"}"# + "\n")
            return wait(2).map(Reply.said) ?? .nothing
        }
        guard let reply else { return Answer(.failed, L("codex 启动不了")) }
        guard case let .said(text) = reply else { return Answer(.failed, L("codex 没有回应")) }
        let readings = CodexUsage.rateLimits(text, account.id, at: .now)
        if !readings.isEmpty { return Answer(readings, plan: Plans.codex(text)) }
        return text.contains("authentication required") ? Answer(.signedOut, L("Codex 还没登录 ChatGPT 账号"), fix: Fixes.login(.codex, program)) : Answer(.failed, L("codex 没给出额度"))
    }

    // MARK: Grok、Copilot、Kiro

    private func grok(_ account: Account, _ program: Launch) async -> Answer {
        guard let result = await Commands.run(program.with("usage", "--json"), timeout: 15) else { return Answer(.failed, L("grok 没有回应")) }
        if let readings = GrokUsage.parse(result.out, account.id, at: .now) {
            return readings.isEmpty ? Answer(.failed, L("没认出 grok 给出的用量")) : Answer(readings, plan: GrokUsage.plan(result.out))
        }
        let said = (result.out + result.err).lowercased()
        if said.contains("unknown command") || said.contains("unrecognized") || said.contains("unexpected argument") {
            return Answer(.tooOld, L("Grok 的版本太旧"), fix: Fix(button: L("更新"), title: L("更新 \("Grok")"), explain: L("会打开“终端”，让官方的 \("Grok") 更新到最新版。"), command: program.typed("update")))
        }
        if said.contains("not logged in") || said.contains("grok login") || said.contains("unauthenticated") { return Answer(.signedOut, L("Grok 还没登录"), fix: Fixes.login(.grok, program)) }
        return Answer(.failed, L("grok 没给出额度"))
    }

    /// 和官方程序自己说话，问完就让它退出。
    private func copilot(_ account: Account, _ program: Launch) async -> Answer {
        let reply = await Commands.talk(program.with("--headless", "--stdio", "--no-auto-update"), timeout: 30) { dialog -> String? in
            let ask = #"{"jsonrpc":"2.0","id":1,"method":"account.getQuota","params":{}}"#
            dialog.send("Content-Length: \(ask.utf8.count)\r\n\r\n\(ask)")
            while let text = dialog.message() { if CodexUsage.replyId(text) == 1 { return text } }
            return nil
        }
        guard let text = reply ?? nil else { return Answer(.failed, L("copilot 没有回应")) }
        if CopilotUsage.isSignedOut(text) { return Answer(.signedOut, L("GitHub Copilot 还没登录"), fix: Fixes.login(.copilot, program)) }
        guard let readings = CopilotUsage.parse(text, account.id, at: .now) else { return Answer(.failed, L("copilot 没给出额度")) }
        return readings.isEmpty ? Answer(.noPlan, L("这个账号的 Copilot 不限量")) : Answer(readings)
    }

    /// kiro-cli 没有专门的用量命令，只能让它执行 /usage。--v2 保证这是本地命令，不会当成提问发给模型。
    private func kiro(_ account: Account, _ program: Launch) async -> Answer {
        guard let result = await Commands.run(program.with("chat", "--no-interactive", "/usage", "--v2"), timeout: 40) else { return Answer(.failed, L("kiro-cli 没有回应")) }
        let readings = KiroUsage.parse(result.out + "\n" + result.err, account.id, at: .now)
        if !readings.isEmpty { return Answer(readings) }
        if (result.out + result.err).lowercased().contains("not logged in") { return Answer(.signedOut, L("Kiro 还没登录"), fix: Fixes.login(.kiro, program)) }
        return Answer(.failed, result.code != 0 ? L("kiro-cli 报错，可能没登录或版本太旧") : L("没认出 kiro-cli 打印的用量"))
    }

    // MARK: 登录和退出

    /// 这个账户登录好了没有。只有能分开登录的两家用得上。
    func isSignedIn(_ account: Account) async -> Bool {
        guard let program = await program(account) else { return false }
        if account.provider == .codex { return await Commands.run(program.with("login", "status"), timeout: 15)?.code == 0 }
        return ClaudeUsage.login(await Commands.run(Self.alone(program).with("auth", "status", "--json"), timeout: 15)?.out ?? "") != nil
    }

    func signOut(_ account: Account) async {
        guard let program = await program(account) else { return }
        _ = account.provider == .codex ? await Commands.run(program.with("logout"), timeout: 30) : await Commands.run(Self.alone(program).with("auth", "logout"), timeout: 30)
    }
}

/// Codex 的会话日志里也有额度。只从最近的几个里找最新的一条，日志可能很大，只读末尾。
final class CodexLogs: @unchecked Sendable {
    private static let tail: UInt64 = 1_000_000
    private let account: Account
    private let lock = NSLock()
    private var seen = ""

    init(_ account: Account) { self.account = account }

    static func home(_ account: Account) -> String { account.folder ?? ProcessInfo.processInfo.environment["CODEX_HOME"] ?? NSHomeDirectory() + "/.codex" }

    func poll() -> [Reading] {
        lock.withLock {
            let files = recent()
            guard let newest = files.first else { return [] }
            let mark = "\(newest.path):\(newest.size)"
            guard mark != seen else { return [] }
            seen = mark
            return files.map { last($0.path) }.filter { !$0.isEmpty }.max { $0[0].observedAt < $1[0].observedAt } ?? []
        }
    }

    private func recent() -> [(path: String, size: UInt64)] {
        let files = FileManager.default
        func newestFirst(_ folder: String) -> [String] {
            ((try? files.contentsOfDirectory(atPath: folder)) ?? []).filter { $0.allSatisfy(\.isNumber) }.sorted(by: >).map { "\(folder)/\($0)" }
        }
        let days = newestFirst(Self.home(account) + "/sessions").lazy.flatMap(newestFirst).flatMap(newestFirst).prefix(8)
        return days.flatMap { day in ((try? files.contentsOfDirectory(atPath: day)) ?? []).filter { $0.hasSuffix(".jsonl") }.map { "\(day)/\($0)" } }
            .compactMap { path -> (path: String, size: UInt64, at: Date)? in
                guard let about = try? files.attributesOfItem(atPath: path) else { return nil }
                return (path, (about as NSDictionary).fileSize(), (about as NSDictionary).fileModificationDate() ?? .distantPast)
            }
            .sorted { $0.at > $1.at }.prefix(5).map { ($0.path, $0.size) }
    }

    private func last(_ path: String) -> [Reading] {
        guard let file = FileHandle(forReadingAtPath: path) else { return [] }
        defer { try? file.close() }
        let size = (try? file.seekToEnd()) ?? 0
        try? file.seek(toOffset: size > Self.tail ? size - Self.tail : 0)
        let text = String(decoding: (try? file.readToEnd()) ?? Data(), as: UTF8.self)
        return text.split(separator: "\n").reversed().lazy.map { CodexUsage.logLine($0, self.account.id) }.first { !$0.isEmpty } ?? []
    }
}
#endif
