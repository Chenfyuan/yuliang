import Foundation

/// 某个账户在某个钟头里用了多少 token。
public struct Spend: Codable, Hashable, Sendable {
    public var provider: Provider
    public var name: String?
    public var hour: Date
    public var tokens: Int

    public var account: AccountID { AccountID(provider, name) }

    enum CodingKeys: String, CodingKey { case provider, name = "account", hour, tokens }

    public init(_ account: AccountID, hour: Date, tokens: Int) {
        (self.provider, self.name, self.hour, self.tokens) = (account.provider, account.name, hour, tokens)
    }
}

public enum UsageRange: Int, CaseIterable, Sendable, Identifiable {
    case today, week, month

    public var id: Int { rawValue }
    public var days: Int { [1, 7, 30][rawValue] }
    public var label: String { ["今天", "7 天", "30 天"][rawValue] }
    public var span: String { ["今天", "这 7 天", "这 30 天"][rawValue] }
}

/// 一段时间里用了多少，什么时候用的。
public struct UsageReport: Equatable, Sendable {
    /// 柱状图的一根。parts 的顺序和 providers 一样。
    public struct Bar: Equatable, Sendable, Identifiable {
        public let id: Int
        public let label: String
        public let title: String
        public let parts: [Int]
        public var total: Int { parts.reduce(0, +) }
    }

    public struct Busiest: Equatable, Sendable {
        public let from: Int
        public let share: Double
        public var text: String { "\(Day.time(from)) 到 \(Day.time((from + 3) % 24))" }
    }

    public let range: UsageRange
    public let providers: [Provider]
    public let bars: [Bar]
    public let total: Int
    public let dailyAverage: Int
    /// 用得最多的连续三个钟头，和它占总数的几成。没用过时是 nil。
    public let busiest: Busiest?

    public init(_ spends: [Spend], _ range: UsageRange, now: Date, zone: TimeZone = .current) {
        let day = Day(zone)
        let today = day.start(now)
        let first = day.add(1 - range.days, to: today)
        let items = spends.filter { $0.hour >= first && $0.hour < day.add(1, to: today) }
            .map { (provider: $0.provider, day: day.between(first, $0.hour), hour: day.hour($0.hour), tokens: $0.tokens) }
        let providers = Provider.allCases.filter { p in items.contains { $0.provider == p } }
        func parts(_ match: (Int, Int) -> Bool) -> [Int] {
            providers.map { p in items.filter { $0.provider == p && match($0.day, $0.hour) }.reduce(0) { $0 + $1.tokens } }
        }
        self.range = range
        self.providers = providers
        bars = range == .today
            ? (0 ..< 24).map { h in Bar(id: h, label: h % 3 == 0 ? Day.time(h) : "", title: "\(Day.time(h)) 到 \(Day.time(h + 1))", parts: parts { $1 == h }) }
            : (0 ..< range.days).map { d in
                let date = day.add(d, to: first)
                let isToday = d == range.days - 1
                let label = isToday ? "今天" : range == .week ? day.weekday(date) : (range.days - 1 - d) % 5 == 0 ? day.slash(date) : ""
                return Bar(id: d, label: label, title: isToday ? "今天" : "\(day.date(date))，\(day.weekday(date))", parts: parts { of, _ in of == d })
            }
        total = items.reduce(0) { $0 + $1.tokens }
        dailyAverage = total / range.days
        var hours = [Int](repeating: 0, count: 24)
        for item in items { hours[item.hour] += item.tokens }
        var best = (from: 0, tokens: -1)
        for h in 0 ..< 24 {
            let sum = hours[h] + hours[(h + 1) % 24] + hours[(h + 2) % 24]
            if sum > best.tokens { best = (h, sum) }
        }
        busiest = total > 0 ? Busiest(from: best.from, share: Double(best.tokens) / Double(total)) : nil
    }

    /// “四成”“一半”“几乎全部”。
    public static func tenths(_ share: Double) -> String {
        let n = Int((share * 10).rounded(.toNearestOrEven))
        return n >= 10 ? "几乎全部" : n == 5 ? "一半" : n <= 1 ? "一成" : ["二", "三", "四", "五", "六", "七", "八", "九"][n - 2] + "成"
    }

    /// 纵轴挑一个整数刻度，三到五条线。
    public var scale: (top: Int, step: Int) {
        let most = bars.map(\.total).max() ?? 0
        guard most > 0 else { return (4, 1) }
        let unit = Int(pow(10, max(0, log10(Double(most)).rounded(.down) - 1)))
        for n in [5, 10, 20, 25, 50] where most <= n * unit * 4 {
            let step = n * unit
            return ((most + step - 1) / step * step, step)
        }
        return (most, most)
    }
}

/// 一段时间里用完过几次，怎么说。
public struct RanOutSummary: Equatable, Sendable {
    public let count: Int
    public let note: String

    /// since 是从什么时候开始有记录的。装上之前的不知道，要说清楚从哪天数起。
    public init(_ items: [RanOut], _ range: UsageRange, since: Date?, now: Date, zone: TimeZone = .current) {
        let day = Day(zone)
        let from = day.add(1 - range.days, to: day.start(now))
        let times = items.filter { $0.at >= from }
        count = times.count
        let kinds = Dictionary(grouping: times) { Alert($0.account, $0.window, .gone) }
        let accounts = Dictionary(grouping: times, by: \.account).sorted { ($0.value.count, $1.key) > ($1.value.count, $0.key) }
        if kinds.isEmpty {
            let since = since ?? now
            note = since <= from + .day ? "一直够用" : switch day.between(since, now) {
            case ...0: "从今天数起"
            case 1: "从昨天数起"
            default: "从 \(day.date(since))数起"
            }
        } else if kinds.count == 1, let only = kinds.keys.first {
            note = "都是 \(only.account.title) 的\(only.window.gap)\(only.window.quota)"
        } else {
            note = accounts.map { "\($0.key.title) \($0.value.count) 次" }.joined(separator: "，")
        }
    }
}
