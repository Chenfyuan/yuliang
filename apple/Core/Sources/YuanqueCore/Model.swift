import Foundation

/// 支持的服务。写进文件和同步时用的名字和其他平台一致，几边才能互通。
public enum Provider: String, Codable, CaseIterable, Sendable {
    case claudeCode = "CLAUDE_CODE"
    case codex = "CODEX"
    case kiro = "KIRO"
    case openRouter = "OPENROUTER"
    case deepSeek = "DEEPSEEK"

    public static let metered: [Provider] = allCases.filter { !$0.isPrepaid }
    public static let prepaid: [Provider] = allCases.filter(\.isPrepaid)

    /// 只有余额，没有按时间重置的额度。
    public var isPrepaid: Bool { self == .openRouter || self == .deepSeek }

    /// 填 Key 就能直接查，不用电脑上装了什么。
    public var usesKey: Bool { isPrepaid }

    public var name: String {
        switch self {
        case .claudeCode: "Claude Code"
        case .codex: "Codex"
        case .kiro: "Kiro"
        case .openRouter: "OpenRouter"
        case .deepSeek: "DeepSeek"
        }
    }
}

/// 一个账户：哪个服务，加上用户起的名字。没有名字的是这个服务默认的那个账户。
/// 名字相同就是同一个账户，几台电脑报来的会合在一起。
public struct AccountID: Hashable, Sendable, Identifiable, Comparable {
    public let provider: Provider
    public let name: String?

    public init(_ provider: Provider, _ name: String? = nil) {
        self.provider = provider
        self.name = name?.isEmpty == true ? nil : name
    }

    /// 界面上写的名字：Claude Code，或者 Claude Code（公司）。
    public var title: String { name.map { "\(provider.name)（\($0)）" } ?? provider.name }

    public var id: String { name.map { "\(provider.rawValue)#\($0)" } ?? provider.rawValue }

    public init?(id: String) {
        let parts = id.split(separator: "#", maxSplits: 1).map(String.init)
        guard let first = parts.first, let provider = Provider(rawValue: first) else { return nil }
        self.init(provider, parts.count > 1 ? parts[1] : nil)
    }

    /// 服务按固定的顺序排，同一个服务里默认的账户在前。
    public static func < (a: AccountID, b: AccountID) -> Bool {
        let order = Provider.allCases
        let (x, y) = (order.firstIndex(of: a.provider)!, order.firstIndex(of: b.provider)!)
        return x != y ? x < y : (a.name ?? "") < (b.name ?? "")
    }
}

extension AccountID: Codable {
    public init(from decoder: any Decoder) throws {
        let text = try decoder.singleValueContainer().decode(String.self)
        guard let value = AccountID(id: text) else {
            throw DecodingError.dataCorrupted(.init(codingPath: decoder.codingPath, debugDescription: "不认识的账户 \(text)"))
        }
        self = value
    }

    public func encode(to encoder: any Encoder) throws {
        var container = encoder.singleValueContainer()
        try container.encode(id)
    }
}

// 当字典的键时，写成一个对象，不写成一长串数组
extension AccountID: CodingKeyRepresentable {
    private struct Key: CodingKey {
        let stringValue: String
        var intValue: Int? { nil }
        init(stringValue: String) { self.stringValue = stringValue }
        init?(intValue: Int) { nil }
    }

    public var codingKey: any CodingKey { Key(stringValue: id) }
    public init?(codingKey: some CodingKey) { self.init(id: codingKey.stringValue) }
}

public enum WindowKind: String, Codable, CaseIterable, Sendable {
    case fiveHour = "FIVE_HOUR"
    case week = "WEEK"
    case month = "MONTH"
    case balance = "BALANCE"

    public var label: String {
        switch self {
        case .fiveHour: "5 小时"
        case .week: "每周"
        case .month: "本月"
        case .balance: "余额"
        }
    }

    /// “5 小时额度”“每周额度”“本月额度”。
    public var quota: String { label + "额度" }

    /// 前面跟着汉字时，数字开头的要空一格。
    var gap: String { self == .fiveHour ? " " : "" }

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
public struct Reading: Hashable, Sendable {
    public var provider: Provider
    /// 用户给账户起的名字，默认的那个是空的。
    public var name: String?
    public var window: WindowKind
    public var observedAt: Date
    public var source: Source
    public var usedPercent: Double?
    public var used: Double?
    public var limit: Double?
    public var balance: Double?
    public var unit: String?
    public var resetsAt: Date?

    public init(_ account: AccountID, _ window: WindowKind, at observedAt: Date, from source: Source, usedPercent: Double? = nil,
                used: Double? = nil, limit: Double? = nil, balance: Double? = nil, unit: String? = nil, resetsAt: Date? = nil) {
        (self.provider, self.name, self.window, self.observedAt, self.source) = (account.provider, account.name, window, observedAt, source)
        (self.usedPercent, self.used, self.limit, self.balance, self.unit, self.resetsAt) = (usedPercent, used, limit, balance, unit, resetsAt)
    }

    public static let staleAfter: TimeInterval = 30 * .minute

    public var account: AccountID { AccountID(provider, name) }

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

extension Reading: Codable {
    enum CodingKeys: String, CodingKey {
        case provider, name = "account", window, observedAt, source, usedPercent, used, limit, balance, unit, resetsAt
    }
}

extension TimeInterval {
    public static let minute: TimeInterval = 60
    public static let hour: TimeInterval = 3600
    public static let day: TimeInterval = 86400
}
