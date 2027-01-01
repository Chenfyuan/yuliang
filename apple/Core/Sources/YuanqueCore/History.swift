import Foundation

/// 读数的流水。规则和其他平台、后端完全一致，几边算出来的结果才一样。
public struct History: Sendable {
    private struct Key: Hashable { let account: AccountID, window: WindowKind, unit: String? }

    private static let keep: TimeInterval = 9 * .day
    private static let sameWindow: TimeInterval = 10 * .minute

    private var byKey: [Key: [Reading]] = [:]

    public init(_ initial: [Reading] = []) {
        for reading in initial.sorted(by: { $0.observedAt < $1.observedAt }) { add(reading) }
    }

    public var all: [Reading] { byKey.values.flatMap(\.self) }

    public var latest: [Reading] { byKey.values.compactMap(\.last) }

    /// 返回 true 表示收下了，false 表示是重复或过时的读数。
    @discardableResult
    public mutating func add(_ incoming: Reading) -> Bool {
        // 后端按毫秒存，这里先对齐，同一条读数转一圈回来才认得出
        var reading = incoming
        reading.observedAt = Date(timeIntervalSince1970: (incoming.observedAt.timeIntervalSince1970 * 1000).rounded(.down) / 1000)
        let key = Key(account: reading.account, window: reading.window, unit: reading.unit)
        var list = byKey[key] ?? []
        defer { byKey[key] = list }
        if let last = list.last {
            if reading.observedAt <= last.observedAt { return Self.insertOlder(&list, reading) }
            if Self.isLeftover(last, reading) { return false }
            // 数字没变就只把上一条的时间往后挪，流水不会越攒越长；中间至少每 10 分钟留一个点
            if list.count > 1, Self.sameValue(last, reading), Self.sameValue(list[list.count - 2], last),
               reading.observedAt.timeIntervalSince(list[list.count - 2].observedAt) < Self.sameWindow {
                list[list.count - 1] = reading
                return true
            }
        }
        list.append(reading)
        return true
    }

    public mutating func prune(_ now: Date) {
        for (key, list) in byKey {
            guard let last = list.last else { continue }
            byKey[key] = list.dropLast().filter { now.timeIntervalSince($0.observedAt) <= Self.keep } + [last]
        }
    }

    /// 移除一个账户的全部读数。
    public mutating func forget(_ account: AccountID) { byKey = byKey.filter { $0.key.account != account } }

    /// 从后端补来的旧读数插回原位。
    private static func insertOlder(_ list: inout [Reading], _ reading: Reading) -> Bool {
        guard let place = list.firstIndex(where: { $0.observedAt >= reading.observedAt }), list[place].observedAt != reading.observedAt else { return false }
        // 比它更早的读数反而用得更多，说明它是某个闲置会话报的旧数字
        if place > 0, isLeftover(list[place - 1], reading) { return false }
        list.insert(reading, at: place)
        return true
    }

    /// 同时开着几个 Claude Code 会话时，闲着的那个会把几小时前的旧数字再报一遍。
    /// 同一个窗口里用量只增不减，所以变小了就是旧数字；重置时间往回退也是。
    /// Codex 日志同理。直接问来的读数以最新为准。
    private static func isLeftover(_ last: Reading, _ next: Reading) -> Bool {
        guard next.source == .claudeStatusLine || next.source == .codexLog, let a = last.resetsAt, let b = next.resetsAt else { return false }
        if b < a - sameWindow { return true }
        if b > a + sameWindow { return false }
        return (next.usedShare ?? 0) < (last.usedShare ?? 0) - 0.01
    }

    private static func sameValue(_ a: Reading, _ b: Reading) -> Bool {
        guard a.usedPercent == b.usedPercent, a.used == b.used, a.limit == b.limit, a.balance == b.balance else { return false }
        if a.resetsAt == b.resetsAt { return true }
        guard let x = a.resetsAt, let y = b.resetsAt else { return false }
        return abs(x.timeIntervalSince(y)) < 90
    }
}
