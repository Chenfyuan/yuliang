import Foundation

public enum Look: String, Codable, CaseIterable, Sendable {
    case system = "SYSTEM", light = "LIGHT", dark = "DARK"

    public var label: String {
        switch self {
        case .system: "跟随系统"
        case .light: "浅色"
        case .dark: "深色"
        }
    }
}

/// 用户的设置。不含 Key 和令牌，那些在钥匙串里。
public struct Config: Codable, Equatable, Sendable {
    /// 添加了的账户。没添加的不查，以前的读数也不再显示和提醒。
    public var accounts: [AccountID]
    /// 照样查，只是不放在概览、菜单栏和小组件里。
    public var hidden: [AccountID] = []
    /// 快用完时不提醒的账户。
    public var muted: [AccountID] = []
    public var alerts = true
    /// 用完过的额度重置后说一声。
    public var back = true
    public var look = Look.system
    /// 菜单栏的圆环旁边写不写还能用多久。
    public var menuBarTime = true
    /// 第一次打开的介绍看过了。
    public var welcomed = false
    /// 自己的后端的地址，没有就是空的。
    public var server = ""
    /// 同步时别的设备上看到的名字。空的就用系统里的名字。
    public var deviceName = ""

    public init(accounts: [AccountID] = []) { self.accounts = accounts }

    public init(from decoder: any Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        func read<T: Decodable>(_ key: CodingKeys, _ fallback: T) -> T { (try? c.decode(T.self, forKey: key)) ?? fallback }
        accounts = read(.accounts, [])
        hidden = read(.hidden, [])
        muted = read(.muted, [])
        alerts = read(.alerts, true)
        back = read(.back, true)
        look = read(.look, .system)
        menuBarTime = read(.menuBarTime, true)
        welcomed = read(.welcomed, false)
        server = read(.server, "")
        deviceName = read(.deviceName, "")
    }

    public func shows(_ account: AccountID) -> Bool { !hidden.contains(account) }
    public func alerts(for account: AccountID) -> Bool { !muted.contains(account) }

    public mutating func track(_ account: AccountID, _ on: Bool) {
        Self.set(&accounts, account, on)
        Self.set(&hidden, account, false)
        if !on { Self.set(&muted, account, false) }
    }

    public mutating func show(_ account: AccountID, _ on: Bool) { Self.set(&hidden, account, !on) }
    public mutating func alert(_ account: AccountID, _ on: Bool) { Self.set(&muted, account, !on) }

    private static func set(_ list: inout [AccountID], _ account: AccountID, _ on: Bool) {
        list.removeAll { $0 == account }
        if on { list.append(account) }
    }
}

/// 一件用户点一下就能解决的事：在终端里运行官方工具自己的安装或登录命令。
/// 登录全程由官方工具完成，圆缺不碰密码和令牌。
public struct Fix: Codable, Hashable, Sendable, Identifiable {
    /// 按钮上的字。
    public var button: String
    public var title: String
    /// 运行之前说明会发生什么。
    public var explain: String
    public var command: String
    public var id: String { command }

    public init(button: String, title: String, explain: String, command: String) {
        (self.button, self.title, self.explain, self.command) = (button, title, explain, command)
    }
}

/// 一个账户的数据来源现在怎么样。problem 为空就是正常。
public struct Link: Codable, Equatable, Sendable {
    public var problem: String?
    public var okAt: Date?
    /// 这台电脑上没装，不算出错。
    public var missing = false
    /// 被切到了别的供应商，问不到订阅的额度。
    public var switched = false
    /// 问不到，但还有日志可看，不算读不到。
    public var partial = false
    public var plan: String?
    public var fix: Fix?
    /// 手机上：数据是哪几台电脑报的。
    public var from: [String] = []

    public init(problem: String? = nil, okAt: Date? = nil, missing: Bool = false, switched: Bool = false, partial: Bool = false, plan: String? = nil, fix: Fix? = nil, from: [String] = []) {
        (self.problem, self.okAt, self.missing, self.switched) = (problem, okAt, missing, switched)
        (self.partial, self.plan, self.fix, self.from) = (partial, plan, fix, from)
    }
}

/// 界面、菜单栏和小组件看的全部数据。小组件拿到的是存下来的一份，到点自己重算。
public struct AppState: Codable, Equatable, Sendable {
    public var config: Config
    /// 现在跟踪的账户：这台设备上添加的，加上电脑同步来的。
    public var accounts: [AccountID]
    public var readings: [Reading] = []
    public var links: [AccountID: Link] = [:]
    public var ranOut: [RanOut] = []
    /// 手机上：报数据的电脑。
    public var devices: [DeviceInfo] = []
    /// Claude Code 的设置里填了别家的地址或 Key。额度照样问得到，但要说清楚现在用的不是它。
    public var elsewhere: [AccountID] = []
    public var isSample = false

    public init(config: Config, accounts: [AccountID]? = nil) { (self.config, self.accounts) = (config, accounts ?? config.accounts) }

    public func lastSeen(_ account: AccountID) -> Date? { readings.lazy.filter { $0.account == account }.map(\.observedAt).max() }

    /// 所有跟踪的账户。
    public func everything(_ now: Date) -> Overview { overview(now) { _ in true } }

    /// 概览、菜单栏和小组件里显示的。
    public func overview(_ now: Date) -> Overview { overview(now, config.shows) }

    private func overview(_ now: Date, _ which: (AccountID) -> Bool) -> Overview {
        let shown = Set(accounts.filter(which))
        return Overview(readings.filter { shown.contains($0.account) }, now: now) { isUnreadable($0, now) }
    }

    /// 读数旧了而且问不到，才算“读不到”。用别的供应商时一问就知道，不用等它变旧。
    /// Codex 没有命令、只能看日志时，平时不用它就不会有新读数，那不算出错。
    public func isUnreadable(_ account: AccountID, _ now: Date) -> Bool {
        guard let link = links[account] else { return false }
        if link.switched { return true }
        guard let seen = lastSeen(account), now.timeIntervalSince(seen) > Reading.staleAfter else { return false }
        return (link.problem != nil && !link.partial) || silent(account, now) != nil
    }

    /// 报这个账户的电脑都没消息了，返回最后有消息的那台。
    public func silent(_ account: AccountID, _ now: Date) -> DeviceInfo? {
        guard let from = links[account]?.from, !from.isEmpty else { return nil }
        let latest = devices.filter { from.contains($0.name) }.max { ($0.seenAt ?? .distantPast) < ($1.seenAt ?? .distantPast) }
        guard let latest, now.timeIntervalSince(latest.seenAt ?? .distantPast) > Reading.staleAfter else { return nil }
        return latest
    }

    /// 给小组件存的那份：只留算得出结论的读数。
    public func snapshot(_ now: Date) -> AppState {
        var copy = self
        let latest = Dictionary(readings.map { ([$0.account.id, $0.window.rawValue, $0.unit ?? ""], $0.observedAt) }, uniquingKeysWith: max)
        copy.readings = readings.filter { now.timeIntervalSince($0.observedAt) < ($0.window == .fiveHour ? 6 * .hour : 7 * .day) || latest[[$0.account.id, $0.window.rawValue, $0.unit ?? ""]] == $0.observedAt }
        copy.ranOut = []
        return copy
    }
}
