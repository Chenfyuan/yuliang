import Foundation

/// 界面上的时间、数量和钱怎么写。规则和其他平台一样。
public enum Format {
    /// 48 分钟、1 小时 26 分、3 天。天以上只说天，够用。
    public static func duration(_ seconds: TimeInterval) -> String {
        let minutes = minutes(seconds)
        return switch minutes {
        case ..<1: "不到 1 分钟"
        case ..<60: "\(minutes) 分钟"
        case ..<(24 * 60): minutes % 60 == 0 ? "\(minutes / 60) 小时" : "\(minutes / 60) 小时 \(minutes % 60) 分"
        default: "\(minutes / (24 * 60)) 天"
        }
    }

    /// 菜单栏里地方小，两小时以内只说分钟。
    public static func short(_ seconds: TimeInterval) -> String {
        let minutes = minutes(seconds)
        return minutes >= 1 && minutes < 120 ? "\(minutes) 分钟" : minutes < 24 * 60 && minutes > 0 ? "\(minutes / 60) 小时" : duration(seconds)
    }

    static let weekdays = ["周日", "周一", "周二", "周三", "周四", "周五", "周六"]

    /// 当天只写时刻，明天写“明天 09:00”，一周内写“周一 09:00”，更远只写日子“2 月 1 日”。
    /// then 是跟在后面的词，比如“重置”。数字和汉字之间空一格。
    public static func clock(_ at: Date, now: Date, zone: TimeZone = .current, then: String = "") -> String {
        let day = Day(zone)
        let gap = then.isEmpty ? "" : " "
        return switch day.between(now, at) {
        case ...0: day.time(at) + gap + then
        case 1: "明天 \(day.time(at))\(gap)\(then)"
        case ..<7: "\(day.weekday(at)) \(day.time(at))\(gap)\(then)"
        default: day.date(at) + then
        }
    }

    /// 过去的某一刻：今天 16:12、昨天 23:40、1 月 2 日 09:00。
    public static func past(_ at: Date, now: Date, zone: TimeZone = .current) -> String {
        let day = Day(zone)
        return switch day.between(at, now) {
        case 0: "今天 \(day.time(at))"
        case 1: "昨天 \(day.time(at))"
        default: "\(day.date(at)) \(day.time(at))"
        }
    }

    /// 剩余百分比向下取整，宁可少说；不到 1% 但没用完时显示 1。
    public static func percent(_ left: Double) -> Int { left > 0 && left < 1 ? 1 : Int((left + 1e-6).rounded(.down)) }

    public static func money(_ amount: Double, _ unit: String) -> String {
        let body = decimals((amount * 100 + 0.5).rounded(.down) / 100, 2)
        return switch unit {
        case "USD": "$" + body
        case "CNY": "¥" + body
        default: "\(body) \(unit)"
        }
    }

    /// 数据有多新：刚刚更新、24 分钟前更新。
    public static func ago(_ at: Date, now: Date) -> String { now.timeIntervalSince(at) < 2 * .minute ? "刚刚更新" : "\(duration(now.timeIntervalSince(at)))前更新" }

    /// 1,112 万、1.2 亿。看用量知道个大概就够。
    public static func tokens(_ n: Int) -> String {
        switch n {
        case ..<10_000: count(Double(n))
        case ..<100_000: decimals(Double(n) / 10_000, 1) + " 万"
        case ..<100_000_000: count(Double(n / 10_000)) + " 万"
        default: decimals(Double(n) / 100_000_000, 1) + " 亿"
        }
    }

    /// 1,000。
    public static func count(_ n: Double) -> String {
        let digits = Array(String(Int(n.rounded())))
        var text = ""
        for (i, c) in digits.enumerated() {
            if i > 0, (digits.count - i) % 3 == 0, digits[i - 1] != "-" { text.append(",") }
            text.append(c)
        }
        return text
    }

    private static func decimals(_ n: Double, _ places: Int) -> String { String(format: "%.\(places)f", locale: Locale(identifier: "en_US_POSIX"), n) }

    static func minutes(_ seconds: TimeInterval) -> Int { max(0, Int((seconds / 60).rounded(.down))) }

    /// 把话用逗号连起来，空的跳过。
    public static func join(_ parts: String...) -> String { parts.filter { !$0.isEmpty }.joined(separator: "，") }
}

/// 某个时区里的日历，只做界面上要的几件事。
struct Day {
    let calendar: Calendar

    init(_ zone: TimeZone) {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = zone
        self.calendar = calendar
    }

    func start(_ date: Date) -> Date { calendar.startOfDay(for: date) }
    func between(_ from: Date, _ to: Date) -> Int { calendar.dateComponents([.day], from: start(from), to: start(to)).day ?? 0 }
    func add(_ days: Int, to date: Date) -> Date { calendar.date(byAdding: .day, value: days, to: date) ?? date }
    func hour(_ date: Date) -> Int { calendar.component(.hour, from: date) }
    func weekday(_ date: Date) -> String { Format.weekdays[calendar.component(.weekday, from: date) - 1] }
    func date(_ date: Date) -> String { "\(calendar.component(.month, from: date)) 月 \(calendar.component(.day, from: date)) 日" }
    func slash(_ date: Date) -> String { "\(calendar.component(.month, from: date))/\(calendar.component(.day, from: date))" }

    func time(_ date: Date) -> String {
        let parts = calendar.dateComponents([.hour, .minute], from: date)
        return Self.time(parts.hour ?? 0, parts.minute ?? 0)
    }

    static func time(_ hour: Int, _ minute: Int = 0) -> String { "\(hour < 10 ? "0" : "")\(hour):\(minute < 10 ? "0" : "")\(minute)" }
}
