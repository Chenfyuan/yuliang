import Foundation

/// 支持的服务，顺序就是显示的顺序。写进文件和同步时用的名字见 docs/功能清单.md。
public enum Provider: String, Codable, CaseIterable, Sendable {
    case claudeCode = "CLAUDE_CODE"
    case codex = "CODEX"
    case grok = "GROK"
    case copilot = "COPILOT"
    case kiro = "KIRO"
    case miniMax = "MINIMAX"
    case moonshot = "MOONSHOT"
    case siliconFlow = "SILICONFLOW"
    case openRouter = "OPENROUTER"
    case deepSeek = "DEEPSEEK"

    public var name: String {
        switch self {
        case .claudeCode: "Claude Code"
        case .codex: "Codex"
        case .grok: "Grok"
        case .copilot: "GitHub Copilot"
        case .kiro: "Kiro"
        case .miniMax: "MiniMax"
        case .moonshot: "Kimi API"
        case .siliconFlow: L("硅基流动")
        case .openRouter: "OpenRouter"
        case .deepSeek: "DeepSeek"
        }
    }

    /// 地方小时用的名字。
    public var shortName: String {
        switch self {
        case .claudeCode: "Claude"
        case .copilot: "Copilot"
        default: name
        }
    }

    /// 只有余额，没有按时间重置的额度。
    public var isPrepaid: Bool { [.moonshot, .siliconFlow, .openRouter, .deepSeek].contains(self) }

    /// 填 Key 就能直接查，手机上也能加。别的要问电脑上的官方程序。
    public var usesKey: Bool { isPrepaid || self == .miniMax }

    /// 国内版和国际版的账号、Key 互相不通，要让用户自己选。
    public var hasRegions: Bool { [.miniMax, .moonshot, .siliconFlow].contains(self) }

    /// 能不能分开登录几个账户。Kiro、Grok 和 Copilot 没找到官方的办法。
    public var allowsMany: Bool { usesKey || self == .claudeCode || self == .codex }

    public static let local: [Provider] = allCases.filter { !$0.usesKey }
    public static let keyed: [Provider] = allCases.filter(\.usesKey)
}

/// 界面上的一个账户：哪个服务，加上用户起的名字。几台电脑上这两样都相同的，当成一个显示。
public struct AccountKey: Codable, Hashable, Sendable {
    public let provider: Provider
    public let name: String?

    public init(_ provider: Provider, _ name: String? = nil) {
        self.provider = provider
        self.name = name?.isEmpty == true ? nil : name
    }

    /// Claude Code，或者 Claude Code · 公司。
    public var title: String { name.map { "\(provider.name) · \($0)" } ?? provider.name }
    public var shortTitle: String { name.map { "\(provider.shortName) · \($0)" } ?? provider.shortName }
}

public enum Region: String, Codable, CaseIterable, Sendable {
    case china = "CN", global = "GLOBAL"

    public var label: String { self == .china ? L("国内版") : L("国际版") }
}

/// 在这台设备上添加的一个账户。编号第一次添加时随机生成，以后不变，改名也不影响历史。
public struct Account: Codable, Hashable, Sendable, Identifiable {
    public let id: String
    public let provider: Provider
    public var name: String?
    public var region: Region?
    /// 分开登录时，官方程序的登录和设置放在哪个文件夹。空的就是它平时用的那个。
    public var folder: String?

    public init(_ provider: Provider, name: String? = nil, region: Region? = nil, folder: String? = nil, id: String = Account.newID()) {
        (self.id, self.provider, self.name, self.region, self.folder) = (id, provider, name, region, folder)
    }

    public var key: AccountKey { AccountKey(provider, name) }

    /// 钥匙串里 Key 的名字。
    public var secret: String { "key-\(id)" }

    public static func newID() -> String { String((0 ..< 10).map { _ in "abcdefghijklmnopqrstuvwxyz0123456789".randomElement()! }) }

    /// 名字 1 到 12 个字，同一个服务里不重名。可以用返回 nil，不然返回哪里不对。
    public static func problem(with name: String, for provider: Provider, among others: [Account]) -> String? {
        let name = name.trimmingCharacters(in: .whitespacesAndNewlines)
        if name.isEmpty { return L("起个名字，好和别的账户分开") }
        if name.count > 12 { return L("最多 12 个字") }
        return others.contains { $0.provider == provider && $0.name == name } ? L("已经有一个叫“\(name)”的了") : nil
    }
}

public enum WindowKind: String, Codable, CaseIterable, Sendable {
    case fiveHour = "FIVE_HOUR"
    case week = "WEEK"
    case month = "MONTH"
    case balance = "BALANCE"

    public var label: String {
        switch self {
        case .fiveHour: L("5 小时")
        case .week: L("每周")
        case .month: L("本月")
        case .balance: L("余额")
        }
    }

    /// “5 小时额度”“每周额度”“本月额度”。
    public var quota: String {
        switch self {
        case .fiveHour: L("5 小时额度")
        case .week: L("每周额度")
        case .month: L("本月额度")
        case .balance: L("余额")
        }
    }

    /// 放在句子中间的写法。中文里数字开头的，前面要空一格。
    var inlineQuota: String { Language.isChinese ? (self == .fiveHour ? " " : "") + quota : Format.inline(quota) }

    /// 自然月长度不固定，平均速度按 30 天估。
    public var length: TimeInterval? {
        switch self {
        case .fiveHour: 5 * .hour
        case .week: 7 * .day
        case .month: 30 * .day
        case .balance: nil
        }
    }
}

public enum Source: String, Codable, Sendable {
    case claudeStatusLine = "CLAUDE_STATUS_LINE"
    case codexLog = "CODEX_LOG"
    case codexAppServer = "CODEX_APP_SERVER"
    case kiroCli = "KIRO_CLI"
    /// 直接问来的：余额接口，和 Claude Code 自己的 /usage。
    case officialApi = "OFFICIAL_API"
    case sample = "SAMPLE"
}

/// 某个账户某个额度窗口在某一刻的读数。界面和提醒全部从读数算出来。
public struct Reading: Codable, Hashable, Sendable {
    /// 账户的编号。
    public var account: String
    public var window: WindowKind
    public var observedAt: Date
    public var source: Source
    public var usedPercent: Double?
    public var used: Double?
    public var limit: Double?
    public var balance: Double?
    public var unit: String?
    public var resetsAt: Date?

    public init(_ account: String, _ window: WindowKind, at observedAt: Date, from source: Source, usedPercent: Double? = nil,
                used: Double? = nil, limit: Double? = nil, balance: Double? = nil, unit: String? = nil, resetsAt: Date? = nil) {
        (self.account, self.window, self.observedAt, self.source) = (account, window, observedAt, source)
        (self.usedPercent, self.used, self.limit, self.balance, self.unit, self.resetsAt) = (usedPercent, used, limit, balance, unit, resetsAt)
    }

    public static let staleAfter: TimeInterval = 30 * .minute

    /// 已用比例，0 到 100。拿不到上限时是 nil。
    public var usedShare: Double? {
        let share: Double? = if let usedPercent { usedPercent } else if let used, let limit, limit > 0 { used / limit * 100 } else { nil }
        return share.map { min(max($0, 0), 100) }
    }

    /// 重置时间一到就按满额算。Claude Code 和 Codex 空闲时不会产生新读数，
    /// 不这样处理就会一直显示上个窗口的旧数字。
    public func at(_ now: Date) -> Reading {
        guard let resetsAt, resetsAt <= now, window != .balance else { return self }
        var copy = self
        copy.usedPercent = 0
        if used != nil { copy.used = 0 }
        copy.resetsAt = nil
        return copy
    }
}

extension TimeInterval {
    public static let minute: TimeInterval = 60
    public static let hour: TimeInterval = 3600
    public static let day: TimeInterval = 86400
}
