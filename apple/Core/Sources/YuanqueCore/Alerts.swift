import Foundation

public struct Alert: Codable, Hashable, Sendable {
    public enum Level: Int, Codable, Comparable, Sendable {
        /// 用完过的额度回来了。
        case back = 0
        /// 快用完了，大约还能用 1 小时。
        case soon = 80
        /// 只剩 5%。
        case low = 95
        case gone = 100

        public static func < (a: Level, b: Level) -> Bool { a.rawValue < b.rawValue }
    }

    public var account: AccountID
    public var window: WindowKind
    public var level: Level
    public var resetsAt: Date?

    public init(_ account: AccountID, _ window: WindowKind, _ level: Level, resetsAt: Date? = nil) {
        (self.account, self.window, self.level, self.resetsAt) = (account, window, level, resetsAt)
    }

    /// 刚开始用时速度忽高忽低，剩得还多就先不说。
    private static let soonBelow = 50.0

    /// memory 记住每个窗口已经提醒到哪一档，同一档只提醒一次。返回这一次该说的。
    public static func evaluate(_ memory: inout [Alert], _ tools: [ToolState], now: Date) -> [Alert] {
        var fired: [Alert] = []
        for tool in tools {
            for window in tool.windows {
                guard let left = window.leftPercent else { continue }
                var known = memory.first { $0.account == tool.account && $0.window == window.kind }
                if let old = known, hasReset(old, window, left, now) {
                    // 只有用完过才值得说一声“回来了”
                    if old.level >= .gone { fired.append(Alert(tool.account, window.kind, .back)) }
                    memory.removeAll { $0 == old }
                    known = nil
                }
                guard let level = level(window, left, now), level > known?.level ?? .back else { continue }
                let alert = Alert(tool.account, window.kind, level, resetsAt: window.resetsAt)
                memory.removeAll { $0 == known }
                memory.append(alert)
                fired.append(alert)
            }
        }
        return fired
    }

    private static func level(_ window: WindowState, _ left: Double, _ now: Date) -> Level? {
        if left <= 0 { return .gone }
        if left <= 5 { return .low }
        guard window.forecast.outlook == .runsOut, let at = window.forecast.runsOutAt else { return nil }
        return at.timeIntervalSince(now) <= .hour && left <= soonBelow ? .soon : nil
    }

    private static func hasReset(_ known: Alert, _ window: WindowState, _ left: Double, _ now: Date) -> Bool {
        guard let old = known.resetsAt else { return left > 20 }
        return old <= now || window.resetsAt.map { $0.timeIntervalSince(old) > 10 * .minute } ?? (left > 20)
    }

    /// 通知的标题和正文。
    public func text(_ overview: Overview, now: Date, zone: TimeZone = .current) -> (title: String, body: String) {
        let name = account.title
        let quota = window.quota
        let state = overview.tools.first { $0.account == account }?.windows.first { $0.kind == window }
        let back = resetsAt.flatMap { $0 > now ? Format.clock($0, now: now, zone: zone, then: "重置") : nil } ?? ""
        let other = overview.advice.switchTo.flatMap { $0 == account ? nil : $0.title }
        switch level {
        case .back: return ("\(name) 额度回来了", "\(quota)已重置，可以接着用。")
        case .gone: return ("\(name) 用完了", "\(Format.join("\(quota)用完了", back))。\(other.map { "可以先换 \($0)。" } ?? "")")
        case .soon, .low:
            // 两次读数之间可能一下跳过好几个点，通知里写真实的剩余，不写档位
            let left = Format.percent(state?.leftPercent ?? Double(100 - level.rawValue))
            let fate = state.flatMap { $0.forecast.outlook == .runsOut ? $0.forecast.runsOutAt : nil }
                .map { "照现在的速度 \(Format.clock($0, now: now, zone: zone, then: "用完"))" } ?? ""
            return (level == .low ? "\(name) 只剩 \(left)% 了" : "\(name) 快用完了",
                    "\(Format.join("\(quota)剩 \(left)%", fate, back))。\(other.map { "中间可以先换 \($0)。" } ?? "")")
        }
    }
}

/// 某个额度用完过一次。读数只留 9 天，这个留着，用量页看 30 天时才数得清。
public struct RanOut: Codable, Hashable, Sendable {
    public var provider: Provider
    public var name: String?
    public var window: WindowKind
    public var at: Date
    public var resetsAt: Date?

    public var account: AccountID { AccountID(provider, name) }

    enum CodingKeys: String, CodingKey { case provider, name = "account", window, at, resetsAt }

    public init(_ account: AccountID, _ window: WindowKind, at: Date, resetsAt: Date? = nil) {
        (self.provider, self.name, self.window, self.at, self.resetsAt) = (account.provider, account.name, window, at, resetsAt)
    }

    /// 从读数里找：已用比例到了 100% 的那几条。
    public static func found(in readings: [Reading]) -> [RanOut] {
        readings.filter { ($0.usedShare ?? 0) >= 100 }.map { RanOut($0.account, $0.window, at: $0.observedAt, resetsAt: $0.resetsAt) }
    }

    /// 同一个窗口里的合成一次。
    public static func join(_ items: [RanOut]) -> [RanOut] {
        items.sorted { $0.at < $1.at }.reduce(into: []) { once, item in
            if !once.contains(where: { $0.account == item.account && $0.window == item.window && same($0, item) }) { once.append(item) }
        }
    }

    private static func same(_ a: RanOut, _ b: RanOut) -> Bool {
        guard let x = a.resetsAt else { return b.at.timeIntervalSince(a.at) < .hour }
        return b.at <= x || b.resetsAt.map { abs($0.timeIntervalSince(x)) < 10 * .minute } ?? false
    }
}
