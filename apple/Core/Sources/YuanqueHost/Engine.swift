#if os(macOS)
import AppKit
import Foundation
import Observation
import YuanqueCore

/// Mac 上的采集：找官方程序，定时问额度，读会话日志，再登录一个账户。
@MainActor @Observable public final class Engine {
    public let store: Store

    /// 官方程序装了没有，还没找过的不在里面。
    public private(set) var installed: [Provider: Bool] = [:]
    /// Claude Code 的状态栏设置：没用过、没接、接了、设置文件是坏的。
    public enum StatusLine: Equatable, Sendable {
        case notFound, ready, broken
        /// 接上了，还没被运行过。
        case waiting
        /// 运行过，但没收到额度。
        case noLimits
        case working
    }
    public private(set) var statusLine = StatusLine.notFound

    /// 正在终端里登录的那个新账户。
    public private(set) var signingIn: Account?

    private let official: Official
    @ObservationIgnored private let setup: ClaudeSetup
    @ObservationIgnored private let usage = UsageLog()
    @ObservationIgnored private var logs: [String: CodexLogs] = [:]
    @ObservationIgnored private var login: Task<Void, Never>?
    @ObservationIgnored private var expectUntil = Date.distantPast
    @ObservationIgnored private var readAt: Date?
    @ObservationIgnored private var renewed = false

    public convenience init(_ store: Store) { self.init(store, Official(data: store.folder.url), ClaudeSetup(folder: store.folder)) }

    init(_ store: Store, _ official: Official, _ setup: ClaudeSetup) { (self.store, self.official, self.setup) = (store, official, setup) }

    public func start() {
        store.start()
        store.jobs.every(.minute, "look") { [weak self] in await self?.look() }
        store.jobs.every(3, "status-line") { [weak self] in self?.readStatusLine() }
        store.jobs.every(15, "codex-logs") { [weak self] in await self?.readCodexLogs() }
        store.jobs.every(10 * .minute, "usage-log", after: 5) { [weak self] in await self?.readUsage() }
        arrange()
    }

    /// 账户变了，把定时也跟着改。几个账户错开几秒问，同时只开一个官方程序。
    public func arrange() {
        let jobs = store.jobs
        let accounts = store.state.config.accounts.filter { !$0.provider.usesKey }
        for (place, account) in accounts.enumerated() where !jobs.names.contains("cli-\(account.id)") {
            jobs.every(self.gap(account), "cli-\(account.id)", after: Double(place) * 2, lane: "cli") { [weak self] in await self?.ask(account.id) }
        }
        for name in jobs.names where name.hasPrefix("cli-") && !accounts.contains(where: { "cli-\($0.id)" == name }) { jobs.drop(name) }
    }

    private func gap(_ account: Account) -> TimeInterval {
        let now = store.state.tracked.first { $0.id == account.id && $0.from == nil }
        // 差一步就能用的时候问得勤一点，装好、登录完很快就能看到
        if let now, now.fix != nil, now.trouble != .otherProvider {
            if Date.now < expectUntil { return 10 }
            if account.provider == .claudeCode || account.provider == .codex { return .minute }
        }
        return switch account.provider {
        case .codex: 10 * .minute
        // kiro-cli 每问一次会留下一条空会话，所以一小时才问一次
        case .kiro: .hour
        default: store.patience(account.id)
        }
    }

    private func ask(_ id: String) async {
        guard let account = store.state.config.accounts.first(where: { $0.id == id }) else { return }
        let plan = store.state.tracked.first { $0.id == id && $0.from == nil }?.plan
        store.take(id, await official.ask(account, plan: plan))
    }

    // MARK: 找工具

    private func look() async {
        let find = official.find
        let found = await Commands.background { Dictionary(uniqueKeysWithValues: Provider.local.map { ($0, find(Official.command($0)) != nil) }) }
        if found != installed { installed = found }
        let (setup, files) = (setup, FileManager.default)
        let (state, elsewhere) = await Commands.background { (setup.state(), setup.usesAnotherProvider()) }
        store.note(elsewhere: elsewhere)
        if state == .connected, !renewed {
            renewed = true
            try? setup.renew()
        }
        show(state)
        // 找到的自动加上；用户移除过的不再加
        let config = store.state.config
        let used: [Provider: String] = [.claudeCode: setup.claude, .codex: CodexLogs.home(Account(.codex)) + "/sessions"]
        for provider in Provider.local where !config.dismissed.contains(provider) && !config.accounts.contains(where: { $0.provider == provider }) {
            if found[provider] == true || used[provider].map(files.fileExists(atPath:)) ?? false { try? store.add(Account(provider)) }
        }
        arrange()
    }

    private func show(_ state: ClaudeSetup.State) {
        let now: StatusLine = switch state {
        case .notFound: .notFound
        case .broken: .broken
        case .ready: .ready
        case .connected:
            switch setup.heard() {
            case .never: .waiting
            case .noLimits: .noLimits
            case .working: .working
            }
        }
        if now != statusLine { statusLine = now }
    }

    // MARK: 读文件

    private func readStatusLine() {
        guard let first = store.state.config.accounts.first(where: { $0.provider == .claudeCode && $0.folder == nil }) else { return }
        let file = store.folder.file(ClaudeSetup.data)
        guard let at = try? FileManager.default.attributesOfItem(atPath: file.path)[.modificationDate] as? Date, at != readAt else { return }
        readAt = at
        store.accept(ClaudeStatusLine.parse(store.folder.read(ClaudeSetup.data) ?? "", first.id, at: at))
    }

    private func readCodexLogs() async {
        for account in store.state.config.accounts where account.provider == .codex {
            let log = logs[account.id] ?? CodexLogs(account)
            logs[account.id] = log
            store.accept(await Commands.background { log.poll() })
        }
    }

    private func readUsage() async { store.count(await usage.read(store.state.config.accounts)) }

    /// 打开用量页时马上读一次。
    public func countUsage() { store.jobs.wake("usage-log") }

    /// 马上全部再查一次。
    public func refresh() {
        store.refresh()
        store.jobs.wake("usage-log")
    }

    // MARK: 用户点的

    /// 接上或者断开终端里的状态栏。返回哪里不对。
    public func connectStatusLine(_ on: Bool) -> String? {
        defer { show(setup.state()) }
        do { try on ? setup.connect() : setup.disconnect() } catch { return error.localizedDescription }
        return nil
    }

    /// 在终端里运行官方程序自己的安装或登录命令，接下来几分钟盯紧一点。
    public func run(_ fix: Fix) throws {
        try Self.openTerminal(fix.command, in: store.folder)
        expectUntil = .now + 10 * .minute
        Commands.forgetShell()
        for name in store.jobs.names where name.hasPrefix("cli-") { store.jobs.wake(name) }
        store.jobs.wake("look")
    }

    private static func openTerminal(_ command: String, in folder: Folder) throws {
        let name = "yuanque.command"
        try folder.write(name, "#!/bin/zsh\nclear\n\(command)\necho\necho \(Launch.quote(L("办好以后可以关掉这个窗口，圆缺会自己接着读。")))\n")
        try FileManager.default.setAttributes([.posixPermissions: 0o700], ofItemAtPath: folder.file(name).path)
        guard NSWorkspace.shared.open(folder.file(name)) else { throw ApiError(0, L("打不开“终端”")) }
    }

    /// 再登录一个账户：建一个只给它用的文件夹，在终端里运行官方的登录，登录成了才加进来。
    public func signIn(_ provider: Provider, name: String) async throws {
        cancelSignIn()
        let id = Account.newID()
        let folder = store.folder.file(Self.place(provider)).appending(path: id)
        let account = Account(provider, name: name.trimmingCharacters(in: .whitespacesAndNewlines), folder: folder.path, id: id)
        guard let program = await official.program(account) else { throw ApiError(0, Trouble.notInstalled.text(account.key)) }
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true, attributes: [.posixPermissions: 0o700])
        do { try Self.openTerminal(Official.alone(program).typed(Fixes.loginCommand(provider)), in: store.folder) } catch {
            discard(account)
            throw error
        }
        watch(account)
    }

    func watch(_ account: Account, every gap: Duration = .seconds(3), for limit: TimeInterval = 10 * .minute) {
        signingIn = account
        let until = Date.now + limit
        login = Task { [weak self, official] in
            while !Task.isCancelled, Date.now < until {
                try? await Task.sleep(for: gap)
                guard !Task.isCancelled, await official.isSignedIn(account), !Task.isCancelled, let self else { continue }
                try? store.add(account)
                signingIn = nil
                arrange()
                return
            }
            self?.giveUp(account)
        }
    }

    /// 没登录成的不留空账户。
    public func cancelSignIn() {
        login?.cancel()
        login = nil
        if let account = signingIn { giveUp(account) }
    }

    private func giveUp(_ account: Account) {
        guard signingIn?.id == account.id else { return }
        signingIn = nil
        discard(account)
    }

    /// 已经自己分好文件夹的，直接用那个。只读，不删也不退出登录。
    public func use(_ folder: URL, _ provider: Provider, name: String) async throws {
        let account = Account(provider, name: name.trimmingCharacters(in: .whitespacesAndNewlines), folder: folder.path)
        if store.state.config.accounts.contains(where: { $0.folder == folder.path }) { throw ApiError(0, L("这个文件夹已经加过了")) }
        guard await official.isSignedIn(account) else { throw ApiError(0, L("这个文件夹里没有登录过的账号")) }
        try store.add(account)
        arrange()
    }

    /// 圆缺自己建的那种，移除时会退出登录。
    public func isOurs(_ account: Account) -> Bool { account.folder?.hasPrefix(store.folder.file(Self.place(account.provider)).path + "/") ?? false }

    public func remove(_ id: String) async {
        guard let account = store.state.config.accounts.first(where: { $0.id == id }) else { return }
        store.remove(id)
        arrange()
        if isOurs(account) {
            await official.signOut(account)
            discard(account)
        }
    }

    private static func place(_ provider: Provider) -> String { provider == .codex ? "codex" : "claude" }

    /// 只删圆缺自己建的文件夹：要正好是 claude/编号 或者 codex/编号。
    private func discard(_ account: Account) {
        let ours = store.folder.file(Self.place(account.provider)).appending(path: account.id)
        guard account.id.count == 10, account.folder == ours.path else { return }
        try? FileManager.default.removeItem(at: ours)
    }
}
#endif
