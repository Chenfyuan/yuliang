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

    /// 当天只写时刻，明天写“明天 09:00”，一周内写“周一 09:00”，更远只写日子“2 月 1 日”。
    public static func clock(_ at: Date, now: Date, zone: TimeZone = .current, _ event: Event) -> String {
        let day = Day(zone)
        let time = day.time(at)
        let (when, isDate) = switch day.between(now, at) {
        case ...0: (Language.isChinese ? time : "at \(time)", false)
        case 1: (L("明天 \(time)"), false)
        case ..<7: ("\(day.weekday(at)) \(time)", false)
        default: (Language.isChinese ? day.date(at) : "on \(day.date(at))", true)
        }
        // 中文里数字和汉字之间空一格，日子后面不用空
        return switch (event, isDate) {
        case (.reset, false): L("\(when) 重置")
        case (.reset, true): L("\(when)重置")
        case (.runsOut, false): L("\(when) 用完")
        case (.runsOut, true): L("\(when)用完")
        case (.usable, false): L("\(when) 又能用")
        case (.usable, true): L("\(when)又能用")
        }
    }

    /// 过去的某一刻：今天 16:12、昨天 23:40、1 月 2 日 09:00。
    /// brief 是 true 时，今天的只写时刻。
    public static func past(_ at: Date, now: Date, zone: TimeZone = .current, brief: Bool = false) -> String {
        let day = Day(zone)
        let time = day.time(at)
        return switch day.between(at, now) {
        case 0: brief ? time : L("今天 \(time)")
        case 1: L("昨天 \(time)")
        default: "\(day.date(at)) \(time)"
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

    /// 1,112 万、1.2 亿，英文是 11.1M、120M。看用量知道个大概就够。
    public static func tokens(_ n: Int) -> String {
        let n = Double(n)
        guard Language.isChinese else {
            return switch n {
            case ..<10_000: count(n)
            case ..<1_000_000: count(n / 1000) + "K"
            case ..<100_000_000: decimals(n / 1_000_000, 1) + "M"
            case ..<1_000_000_000: count(n / 1_000_000) + "M"
            default: decimals(n / 1_000_000_000, 1) + "B"
            }
        }
        return switch n {
        case ..<10_000: count(n)
        case ..<100_000: decimals(n / 10_000, 1) + " 万" // 只有中文用
        case ..<100_000_000: count((n / 10_000).rounded(.down)) + " 万" // 只有中文用
        default: decimals(n / 100_000_000, 1) + " 亿" // 只有中文用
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

    /// 把几小段连起来，空的跳过。中文用逗号，英文用点隔开，免得大小写别扭。
    public static func join(_ parts: String...) -> String { join(parts) }
    public static func join(_ parts: [String]) -> String { parts.filter { !$0.isEmpty }.joined(separator: Language.isChinese ? "，" : " · ") }

    /// 几个名字并列：甲、乙。
    public static func list(_ names: [String]) -> String { names.joined(separator: Language.isChinese ? "、" : ", ") }

    /// 连成一句话：中文逗号连着，句号收尾；英文每段各是一句。
    public static func sentence(_ parts: String...) -> String {
        let parts = parts.filter { !$0.isEmpty }
        guard !parts.isEmpty else { return "" }
        return Language.isChinese ? parts.joined(separator: "，") + "。" : parts.joined(separator: ". ") + "."
    }

    /// 几句话接在一起，英文句子之间空一格。
    public static func paragraph(_ sentences: String...) -> String { sentences.filter { !$0.isEmpty }.joined(separator: Language.isChinese ? "" : " ") }

    /// 放在句子中间时，英文开头不大写。
    static func inline(_ text: String) -> String { Language.isChinese ? text : text.prefix(1).lowercased() + text.dropFirst() }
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
