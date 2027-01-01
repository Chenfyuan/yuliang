import Foundation

public enum Look: String, Codable, CaseIterable, Sendable {
    case system = "SYSTEM", light = "LIGHT", dark = "DARK"

    public var label: String {
        switch self {
        case .system: L("跟随系统")
        case .light: L("浅色")
        case .dark: L("深色")
        }
    }
}

/// 用户的设置。不含 Key 和令牌，那些在钥匙串里。
public struct Config: Codable, Equatable, Sendable {
    /// 在这台设备上添加的账户，顺序是添加的先后。没添加的不查，以前的读数也不再显示和提醒。
    public var accounts: [Account]
    /// 照样查，只是不放在概览、菜单栏和小组件里。记的是编号。
    public var hidden: Set<String> = []
    /// 快用完时不提醒的。
    public var muted: Set<String> = []
    public var alerts = true
    /// 用完过的额度重置后说一声。
    public var back = true
    public var look = Look.system
    /// 空的是跟随系统。
    public var language: Language?
    /// 菜单栏的圆环旁边写不写还能用多久。
    public var menuBarTime = true
    /// 第一次打开的介绍看过了。
    public var welcomed = false
    /// 关掉窗口后程序还在菜单栏里，这句话说过了。
    public var toldAboutMenuBar = false
    /// 连着的端：手机连电脑或者后端，电脑连自己的后端。
    public var ends: [End] = []
    /// 让同一个局域网里配对过的手机读这台电脑的额度。
    public var sharing = false
    /// 手机从哪个端口来拿，记下来以后一直用。
    public var port: Int?
    /// 用户移除过的服务，电脑上又找到它也不自动加回来。
    public var dismissed: Set<Provider> = []

    public init(accounts: [Account] = []) { self.accounts = accounts }

    public init(from decoder: any Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        func read<T: Decodable>(_ key: CodingKeys, _ fallback: T) -> T { (try? c.decode(T.self, forKey: key)) ?? fallback }
        accounts = read(.accounts, [])
        hidden = read(.hidden, [])
        muted = read(.muted, [])
        alerts = read(.alerts, true)
        back = read(.back, true)
        look = read(.look, .system)
        language = read(.language, nil)
        menuBarTime = read(.menuBarTime, true)
        welcomed = read(.welcomed, false)
        toldAboutMenuBar = read(.toldAboutMenuBar, false)
        ends = read(.ends, [])
        sharing = read(.sharing, false)
        port = read(.port, nil)
        dismissed = read(.dismissed, [])
    }

    public mutating func remove(_ id: String) {
        accounts.removeAll { $0.id == id }
        hidden.remove(id)
        muted.remove(id)
    }
}

/// 连着的一个端。令牌在钥匙串里。
public struct End: Codable, Hashable, Sendable, Identifiable {
    public let id: String
    public var name: String
    public var os: String
    /// 几个都是它，从前往后试，第一个通的就用。
    public var addresses: [URL]

    public init(name: String, os: String = "", addresses: [URL], id: String = Account.newID()) { (self.id, self.name, self.os, self.addresses) = (id, name, os, addresses) }

    var secret: String { "end-\(id)" }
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

/// 现在为什么读不到。取值见 docs/同步.md，认不出的当 failed。
public enum Trouble: String, Codable, Sendable {
    case otherProvider = "OTHER_PROVIDER"
    case signedOut = "SIGNED_OUT"
    case notInstalled = "NOT_INSTALLED"
    case tooOld = "TOO_OLD"
    case badKey = "BAD_KEY"
    case noPlan = "NO_PLAN"
    case failed = "FAILED"

    public init(from decoder: any Decoder) throws { self = Trouble(rawValue: try decoder.singleValueContainer().decode(String.self)) ?? .failed }

    /// 为什么读不到，一句话。是别的电脑报来的，就说去哪台电脑上办。
    public func text(_ account: AccountKey, at computer: String? = nil) -> String {
        let (name, provider) = (account.title, account.provider.name)
        guard let computer else {
            return switch self {
            case .otherProvider: L("\(provider) 正在用其他供应商")
            case .signedOut: L("\(name) 还没登录")
            case .notInstalled: L("这台电脑上没找到 \(provider)")
            case .tooOld: L("\(provider) 的版本太旧")
            case .badKey: L("\(name) 的 Key 不对")
            case .noPlan: L("这个账号没有订阅额度")
            case .failed: L("暂时读不到 \(name)，会自动再试")
            }
        }
        return switch self {
        case .otherProvider: L("“\(computer)”上的 \(provider) 正在用其他供应商")
        case .signedOut: L("\(name) 要在“\(computer)”上重新登录")
        case .notInstalled: L("\(provider) 要在“\(computer)”上装好")
        case .tooOld: L("\(provider) 要在“\(computer)”上更新")
        case .badKey: L("\(name) 要在“\(computer)”上换一个 Key")
        case .noPlan: L("这个账号没有订阅额度")
        case .failed: L("“\(computer)”暂时读不到 \(name)")
        }
    }
}

/// 一台设备上跟踪的一个账户，和它的数据来源现在怎么样。
public struct Tracked: Codable, Equatable, Sendable, Identifiable {
    public var id: String
    public var key: AccountKey
    /// 是哪台电脑报的。这台设备自己查的是空的。
    public var from: String?
    public var plan: String?
    public var trouble: Trouble?
    /// 比 trouble 说得更具体的一句，只在这台设备自己查的时候有，没有就按 trouble 说。
    public var problem: String?
    public var fix: Fix?
    /// 问不到，但还有日志可看，不算读不到。
    public var partial = false
    /// 问过至少一次了。
    public var asked = true

    public init(_ id: String, _ key: AccountKey, from: String? = nil, plan: String? = nil, trouble: Trouble? = nil, problem: String? = nil, fix: Fix? = nil, partial: Bool = false, asked: Bool = true) {
        (self.id, self.key, self.from, self.plan) = (id, key, from, plan)
        (self.trouble, self.problem, self.fix, self.partial, self.asked) = (trouble, problem, fix, partial, asked)
    }
}

/// 界面上的一个账户：几台电脑上服务和名字都相同的合在一起。
public struct AccountGroup: Equatable, Sendable {
    public let key: AccountKey
    public let members: [Tracked]

    public var ids: Set<String> { Set(members.map(\.id)) }
}

/// 界面、菜单栏和小组件看的全部数据。小组件拿到的是存下来的一份，到点自己重算。
public struct AppState: Codable, Equatable, Sendable {
    public var config: Config
    /// 现在跟踪的账户：这台设备上添加的，加上电脑同步来的。
    public var tracked: [Tracked]
    public var readings: [Reading] = []
    public var ranOut: [RanOut] = []
    /// 手机上：报数据的电脑。
    public var devices: [DeviceInfo] = []
    /// Claude Code 的设置里填了别家的地址或 Key。额度照样问得到，但要说清楚现在用的不是它。
    public var elsewhere = false
    public var isSample = false

    public init(config: Config, tracked: [Tracked]? = nil) {
        self.config = config
        self.tracked = tracked ?? config.accounts.map { Tracked($0.id, $0.key, asked: false) }
    }

    /// 服务按固定的顺序，同一个服务里按添加的先后。
    public var groups: [AccountGroup] {
        var order: [AccountKey] = []
        for item in tracked where !order.contains(item.key) { order.append(item.key) }
        let rank = Dictionary(uniqueKeysWithValues: Provider.allCases.enumerated().map { ($1, $0) })
        return order.enumerated().sorted { (rank[$0.element.provider]!, $0.offset) < (rank[$1.element.provider]!, $1.offset) }
            .map { _, key in AccountGroup(key: key, members: tracked.filter { $0.key == key }) }
    }

    public func shows(_ group: AccountGroup) -> Bool { config.hidden.isDisjoint(with: group.ids) }
    public func alerts(_ group: AccountGroup) -> Bool { config.muted.isDisjoint(with: group.ids) }

    /// 编号和账户的对照。
    public var names: [(id: String, key: AccountKey)] { groups.flatMap { group in group.members.map { ($0.id, group.key) } } }

    /// 所有跟踪的账户。
    public func everything(_ now: Date) -> Overview { overview(groups, now) }

    /// 概览、菜单栏和小组件里显示的。
    public func overview(_ now: Date) -> Overview { overview(groups.filter(shows), now) }

    private func overview(_ groups: [AccountGroup], _ now: Date) -> Overview {
        let byID = Dictionary(grouping: readings, by: \.account)
        let accounts = groups.map { group in (key: group.key, readings: group.members.flatMap { byID[$0.id] ?? [] }) }
        let lost = Set(zip(groups, accounts).filter { isUnreadable($0, $1.readings.map(\.observedAt).max(), now) }.map(\.0.key))
        return Overview(accounts, now: now) { lost.contains($0) }
    }

    /// 没登录、用着别家的供应商这些，一问就知道，数字要标明是上次的。
    /// 只是一时问不到（failed），等读数旧了再说。有一台读得到就不算。
    func isUnreadable(_ group: AccountGroup, _ seen: Date?, _ now: Date) -> Bool {
        let old = seen.map { now.timeIntervalSince($0) > Reading.staleAfter } ?? false
        return group.members.allSatisfy { member in
            if let trouble = member.trouble, !member.partial { return trouble != .failed || old }
            return old && silent(member, now) != nil
        }
    }

    /// 报这个账户的电脑没消息了。
    func silent(_ member: Tracked, _ now: Date) -> DeviceInfo? {
        guard let from = member.from else { return nil }
        let device = devices.filter { $0.name == from }.max { ($0.seenAt ?? .distantPast) < ($1.seenAt ?? .distantPast) } ?? DeviceInfo(name: from, os: "")
        return now.timeIntervalSince(device.seenAt ?? .distantPast) > Reading.staleAfter ? device : nil
    }

    /// 用完过的，几台电脑报的同一次只算一次。
    public var ranOutOnce: [(key: AccountKey, window: WindowKind, at: Date)] {
        let names = Dictionary(names.map { ($0.id, $0.key) }) { a, _ in a }
        return RanOut.join(ranOut.filter { names[$0.account] != nil }) { names[$0] }.map { (names[$0.account]!, $0.window, $0.at) }
    }

    /// 从什么时候开始有记录的。
    public var since: Date? { (readings.map(\.observedAt) + ranOut.map(\.at)).min() }

    /// 给小组件存的那份：只留算得出结论的读数。
    public func snapshot(_ now: Date) -> AppState {
        struct Line: Hashable { let account: String, window: WindowKind, unit: String? }
        var copy = self
        let latest = Dictionary(readings.map { (Line(account: $0.account, window: $0.window, unit: $0.unit), $0.observedAt) }, uniquingKeysWith: max)
        copy.readings = readings.filter {
            now.timeIntervalSince($0.observedAt) < ($0.window == .fiveHour ? 6 * .hour : 7 * .day) || latest[Line(account: $0.account, window: $0.window, unit: $0.unit)] == $0.observedAt
        }
        copy.ranOut = []
        return copy
    }
}
