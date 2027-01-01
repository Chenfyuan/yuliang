import Foundation

/// 界面上的时间、数量和钱怎么写。规则和其他平台一样。
public enum Format {
    /// 48 分钟、1 小时 26 分、3 天。天以上只说天，够用。
    public static func duration(_ seconds: TimeInterval) -> String {
        let minutes = minutes(seconds)
        return switch minutes {
        case ..<1: L("不到 1 分钟")
        case ..<60: L("\(minutes) 分钟")
        case ..<(24 * 60): minutes % 60 == 0 ? L("\(minutes / 60) 小时") : L("\(minutes / 60) 小时 \(minutes % 60) 分")
        default: L("\(minutes / (24 * 60)) 天")
        }
    }

    /// 菜单栏里地方小，两小时以内只说分钟。
    public static func short(_ seconds: TimeInterval) -> String {
        let minutes = minutes(seconds)
        return minutes >= 1 && minutes < 120 ? L("\(minutes) 分钟") : minutes < 24 * 60 && minutes > 0 ? L("\(minutes / 60) 小时") : duration(seconds)
    }

    /// 到那一刻会发生什么。
    public enum Event: Sendable {
        case reset, runsOut, usable
    }

    /// 将来的时刻。当天只写时刻，明天写“明天 09:00”，一周内写“周一 09:00”，更远只写日子“2 月 1 日”。
    static func when(_ at: Date, now: Date, zone: TimeZone) -> String {
        let day = Day(zone)
        let time = day.time(at)
        return switch day.between(now, at) {
        case ...0: L("\(time)")
        case 1: L("明天 \(time)")
        case ..<7: L("\(day.weekday(at)) \(time)")
        default: L("\(day.date(at))")
        }
    }

    /// 到那一刻会发生什么。
    public enum Event: Sendable {
        case resets, runsOut, usableAgain
    }

    /// 18:03 重置、明天 09:00 用完、2 月 1 日重置。英文是小写开头的半句。
    public static func clock(_ at: Date, now: Date, zone: TimeZone = .current, _ event: Event) -> String {
        let when = when(at, now: now, zone: zone)
        let text = switch event {
        case .resets: L("\(when) 重置")
        case .runsOut: L("\(when) 用完")
        case .usableAgain: L("\(when) 又能用")
        }
        // 中文里数字后面空一格，日子后面不用
        return when.hasSuffix("日") ? text.replacing("日 ", with: "日") : text // 只有中文用
    }

    /// 过去的某一刻：今天 16:12、昨天 23:40、1 月 2 日 09:00。
    public static func past(_ at: Date, now: Date, zone: TimeZone = .current) -> String {
        let day = Day(zone)
        let time = day.time(at)
        return switch day.between(at, now) {
        case 0: L("今天 \(time)")
        case 1: L("昨天 \(time)")
        default: L("\(day.date(at)) \(time)")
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
    public static func ago(_ at: Date, now: Date) -> String { now.timeIntervalSince(at) < 2 * .minute ? L("刚刚更新") : L("\(duration(now.timeIntervalSince(at)))前更新") }

    /// 1,112 万、1.2 亿，英文是 11.1M、120M。看用量知道个大概就够，往下取整。
    public static func tokens(_ n: Int) -> String {
        func one(_ unit: Int) -> String { "\(n / unit).\(n % unit * 10 / unit)" }
        func whole(_ unit: Int) -> String { count(Double(n / unit)) }
        return switch (Language.isChinese, n) {
        case (true, ..<10_000), (false, ..<1_000): whole(1)
        case (true, ..<100_000): one(10_000) + " 万" // 只有中文用
        case (true, ..<100_000_000): whole(10_000) + " 万" // 只有中文用
        case (true, _): one(100_000_000) + " 亿" // 只有中文用
        case (_, ..<100_000): one(1_000) + "K"
        case (_, ..<1_000_000): whole(1_000) + "K"
        case (_, ..<100_000_000): one(1_000_000) + "M"
        case (_, ..<1_000_000_000): whole(1_000_000) + "M"
        default: one(1_000_000_000) + "B"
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

    /// 英文的半句放到开头时，第一个字母大写。
    public static func capital(_ text: String) -> String { Language.isChinese ? text : text.prefix(1).uppercased() + text.dropFirst() }

    /// 几个半句连成一行，空的跳过。
    public static func join(_ parts: String...) -> String { join(parts) }
    public static func join(_ parts: [String]) -> String { capital(parts.filter { !$0.isEmpty }.joined(separator: Language.isChinese ? "，" : ", ")) }

    /// 加上句号。
    static func stop(_ text: String) -> String { text.isEmpty ? "" : text + (Language.isChinese ? "。" : ".") }

    /// 提醒的正文：中文的半句用逗号连成一句，英文每个半句各成一句。
    static func clauses(_ parts: String...) -> String {
        let parts = parts.filter { !$0.isEmpty }
        return Language.isChinese ? stop(parts.joined(separator: "，")) : parts.map { stop(capital($0)) }.joined(separator: " ")
    }

    /// 几句话接在一起，英文句子之间空一格。
    public static func paragraph(_ sentences: String...) -> String { sentences.filter { !$0.isEmpty }.joined(separator: Language.isChinese ? "" : " ") }

    /// 几个名字并列：甲、乙；A, B and C。
    public static func list(_ names: [String]) -> String {
        guard !Language.isChinese, names.count > 1 else { return names.joined(separator: "、") }
        return names.dropLast().joined(separator: ", ") + " and " + names.last!
    }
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

    func weekday(_ date: Date) -> String {
        [L("周日"), L("周一"), L("周二"), L("周三"), L("周四"), L("周五"), L("周六")][calendar.component(.weekday, from: date) - 1]
    }

    func date(_ date: Date) -> String {
        let (month, day) = (calendar.component(.month, from: date), calendar.component(.day, from: date))
        let names = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"]
        return Language.isChinese ? "\(month) 月 \(day) 日" : "\(names[month - 1]) \(day)" // 只有中文用
    }

    func slash(_ date: Date) -> String { "\(calendar.component(.month, from: date))/\(calendar.component(.day, from: date))" }

    func time(_ date: Date) -> String {
        let parts = calendar.dateComponents([.hour, .minute], from: date)
        return Self.time(parts.hour ?? 0, parts.minute ?? 0)
    }

    static func time(_ hour: Int, _ minute: Int = 0) -> String { "\(hour < 10 ? "0" : "")\(hour):\(minute < 10 ? "0" : "")\(minute)" }
}
