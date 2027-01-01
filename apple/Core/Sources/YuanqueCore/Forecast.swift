import Foundation

public enum Outlook: Sendable {
    /// 已经用完。
    case exhausted
    /// 按现在的速度，重置前会用完。
    case runsOut
    /// 撑得到重置。
    case lasts
    /// 数据不够，不猜。
    case unknown
}

public struct Forecast: Equatable, Sendable {
    public var outlook: Outlook
    public var runsOutAt: Date?
    public var percentPerHour: Double?

    init(_ outlook: Outlook, _ runsOutAt: Date? = nil, _ percentPerHour: Double? = nil) {
        (self.outlook, self.runsOutAt, self.percentPerHour) = (outlook, runsOutAt, percentPerHour)
    }

    /// history 是同一账户、同一窗口的读数，顺序不限。几台电脑报来的混在一起也行。
    public static func run(_ history: [Reading], now: Date) -> Forecast {
        guard let latest = history.filter({ $0.observedAt <= now }).max(by: { $0.observedAt < $1.observedAt }) else { return .init(.unknown) }
        let current = latest.at(now)
        guard let used = current.usedShare else { return .init(.unknown) }
        if used >= 100 { return .init(.exhausted, latest.observedAt) }
        // 窗口刚重置过，旧速度不再适用
        if latest.resetsAt != nil, current.resetsAt == nil { return .init(.lasts, nil, 0) }
        guard let rate = recentRate(history, latest, now) ?? averageRate(latest, now) else { return .init(.unknown) }
        if rate < 0.01 { return .init(.lasts, nil, 0) }
        let runsOut = now + (100 - used) / rate * .hour
        guard let reset = current.resetsAt else { return .init(.unknown, nil, rate) }
        return runsOut < reset ? .init(.runsOut, runsOut, rate) : .init(.lasts, nil, rate)
    }

    private struct Span { let lookback, halfLife, minimum: TimeInterval }

    private static func span(_ kind: WindowKind) -> Span {
        switch kind {
        case .fiveHour: Span(lookback: .hour, halfLife: 20 * .minute, minimum: 5 * .minute)
        case .week: Span(lookback: 2 * .day, halfLife: .day, minimum: 3 * .hour)
        default: Span(lookback: 7 * .day, halfLife: 3 * .day, minimum: 12 * .hour)
        }
    }

    /// 最近一段时间的加权平均速度，越近的权重越大，单位是百分点每小时。
    /// 最后一次读数到现在没有新数据，说明没在用，这段按零消耗算进去。
    private static func recentRate(_ history: [Reading], _ latest: Reading, _ now: Date) -> Double? {
        let span = span(latest.window)
        let points = history.filter { $0.observedAt <= now && sameWindow($0, latest) && $0.usedShare != nil }.sorted { $0.observedAt < $1.observedAt }
        // 多取一个回看期之前的点，否则第一段消耗会丢
        let recent = Array(points[(points.lastIndex { now.timeIntervalSince($0.observedAt) >= span.lookback } ?? 0)...])
        guard recent.count >= 2, now.timeIntervalSince(recent[0].observedAt) >= span.minimum else { return nil }

        var spent = 0.0, hours = 0.0
        func add(_ start: Date, _ end: Date, _ percent: Double) {
            let begin = max(start, now - span.lookback)
            let length = end.timeIntervalSince(begin)
            guard length > 0 else { return }
            let share = length / end.timeIntervalSince(start)
            let weight = pow(0.5, (now.timeIntervalSince(begin) - length / 2) / span.halfLife)
            spent += max(0, percent) * share * weight
            hours += length / .hour * weight
        }
        for (a, b) in zip(recent, recent.dropFirst()) where b.observedAt > a.observedAt {
            add(a.observedAt, b.observedAt, b.usedShare! - a.usedShare!)
        }
        add(recent.last!.observedAt, now, 0)
        return hours > 0 ? spent / hours : nil
    }

    /// 样本不够时，用整个窗口到目前为止的平均速度。窗口刚开始的一成时间里不猜。
    private static func averageRate(_ latest: Reading, _ now: Date) -> Double? {
        guard let length = latest.window.length, let reset = latest.resetsAt else { return nil }
        let elapsed = now.timeIntervalSince(reset - length)
        return elapsed < length / 10 ? nil : latest.usedShare! / (elapsed / .hour)
    }

    /// 重置时间相差几分钟以内算同一个窗口，各家给的时间会抖动。
    private static func sameWindow(_ a: Reading, _ b: Reading) -> Bool {
        guard let x = a.resetsAt, let y = b.resetsAt else { return a.resetsAt == nil && b.resetsAt == nil }
        return abs(x.timeIntervalSince(y)) < 10 * .minute
    }
}
