import Foundation

/// 时间线上的一段，位置是 0 到 1。
public struct Stretch: Hashable, Sendable {
    public enum Kind: Sendable {
        /// 有得用。
        case free
        /// 有得用，但照现在的速度会用完。
        case tight
        /// 用完了，等重置。
        case gone
    }

    public let from: Double
    public let to: Double
    public let kind: Kind
}

public struct Lane: Equatable, Sendable, Identifiable {
    public let account: AccountKey
    public let stretches: [Stretch]
    /// 给读屏软件念的。
    public let spoken: String
    public var id: AccountKey { account }
}

public struct Tick: Hashable, Sendable {
    public let at: Double
    public let text: String
}

/// 接下来 6 小时，每个账户什么时候有得用，什么时候要等。
public struct Ahead: Equatable, Sendable {
    public static let span: TimeInterval = 6 * .hour

    public let lanes: [Lane]
    public let ticks: [Tick]

    public init(_ overview: Overview, now: Date, zone: TimeZone = .current) {
        lanes = overview.readable.map { Self.lane($0, now, zone) }
        ticks = Self.ticks(now, zone)
    }

    private static func lane(_ tool: ToolState, _ now: Date, _ zone: TimeZone) -> Lane {
        let end = now + span
        var gaps: [(from: Date, to: Date)] = tool.windows.compactMap { w -> (from: Date, to: Date)? in
            let from: Date? = switch w.forecast.outlook {
            case .exhausted: now
            case .runsOut: w.forecast.runsOutAt
            default: nil
            }
            guard let from, from < end else { return nil }
            let to = min(w.resetsAt ?? end, end)
            return to > from ? (from, to) : nil
        }.sorted { $0.from < $1.from }
        // 两个额度同时用完时，等的是晚的那个
        gaps = gaps.reduce(into: []) { merged, gap in
            if let last = merged.last, gap.from <= last.to { merged[merged.count - 1].to = max(last.to, gap.to) } else { merged.append(gap) }
        }
        func place(_ date: Date) -> Double { min(max(date.timeIntervalSince(now) / span, 0), 1) }
        var stretches: [Stretch] = [], spoken: [String] = []
        var at = now
        for gap in gaps {
            if gap.from > at {
                stretches.append(Stretch(from: place(at), to: place(gap.from), kind: stretches.isEmpty ? .tight : .free))
                spoken.append(Format.clock(gap.from, now: now, zone: zone, .runsOut))
            }
            stretches.append(Stretch(from: place(gap.from), to: place(gap.to), kind: .gone))
            spoken.append(gap.to < end ? Format.clock(gap.to, now: now, zone: zone, .usableAgain) : L("6 小时内回不来"))
            at = gap.to
        }
        if at < end { stretches.append(Stretch(from: place(at), to: 1, kind: .free)) }
        return Lane(account: tool.account, stretches: stretches, spoken: tool.account.title + (Language.isChinese ? "：" : ": ") + (spoken.isEmpty ? L("接下来 6 小时都能用") : spoken.joined(separator: Language.isChinese ? "，" : ", ")))
    }

    /// 每两小时一个刻度，紧挨着“现在”的不写。
    private static func ticks(_ now: Date, _ zone: TimeZone) -> [Tick] {
        let day = Day(zone)
        let hour = day.calendar.dateInterval(of: .hour, for: now)!.start
        return (1 ... 6).map { hour + Double($0) * .hour }.filter { day.hour($0) % 2 == 0 }
            .map { Tick(at: $0.timeIntervalSince(now) / span, text: day.time($0)) }
            .filter { $0.at > 0.1 && $0.at < 0.97 }
    }
}

/// 一个额度过去是怎么走的，画折线用。x 是 0 到 1，left 是剩余百分比。
public enum Trend {
    public struct Point: Hashable, Sendable {
        public let x: Double
        public let left: Double
    }

    public static func points(_ history: [Reading], from: Date, now: Date) -> [Point] {
        var points: [Point] = []
        func add(_ at: Date, _ left: Double) {
            if at >= from, at <= now { points.append(Point(x: at.timeIntervalSince(from) / now.timeIntervalSince(from), left: left)) }
        }
        func left(_ r: Reading) -> Double { 100 - (r.usedShare ?? 0) }
        var before: Reading?
        for r in history.filter({ $0.usedShare != nil && $0.observedAt <= now }).sorted(by: { $0.observedAt < $1.observedAt }) {
            if let before {
                // 起点之前的最后一条，挪到起点上
                if before.observedAt < from, r.observedAt >= from { add(from, left(before.at(from))) }
                if let reset = before.resetsAt, reset > before.observedAt, reset <= r.observedAt {
                    add(reset, left(before))
                    add(reset, 100)
                } else if left(r) > left(before) + 0.5 {
                    // 提前重置或者换了套餐：直上直下，不画成慢慢涨回来
                    add(r.observedAt, left(before))
                }
            }
            add(r.observedAt, left(r))
            before = r
        }
        guard let before else { return [] }
        if before.observedAt < from { add(from, left(before.at(from))) }
        if let last = before.resetsAt, last > before.observedAt, last <= now {
            add(last, left(before))
            add(last, 100)
        }
        add(now, left(before.at(now)))
        return points
    }

    /// 横轴上的刻度：半天以内按小时，更长按天。
    public static func ticks(from: Date, now: Date, zone: TimeZone = .current) -> [Tick] {
        let day = Day(zone)
        let long = now.timeIntervalSince(from) > 2 * .day
        var ticks: [Tick] = []
        var at = long ? day.start(from) : day.calendar.dateInterval(of: .hour, for: from)!.start
        while at < now {
            let x = at.timeIntervalSince(from) / now.timeIntervalSince(from)
            if x >= 0, x <= 0.94, long || day.hour(at) % 3 == 0 { ticks.append(Tick(at: x, text: long ? day.slash(at) : day.time(at))) }
            at = long ? day.add(1, to: at) : at + .hour
        }
        return ticks
    }
}
