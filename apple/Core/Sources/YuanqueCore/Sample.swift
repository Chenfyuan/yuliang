import Foundation

/// “先用示例数据看看”用的数字。不存盘，也不和真的读数混在一起。
public enum Sample {
    public static let accounts: [Account] = [Provider.claudeCode, .codex, .kiro, .openRouter, .deepSeek].map { Account($0, id: id($0)) }

    static func id(_ provider: Provider) -> String { "sample-\(provider.rawValue)" }

    /// switched：Claude Code 被切到别的供应商的样子。offline：手机上电脑 3 小时没消息的样子。
    public static func state(_ now: Date, _ config: Config = Config(), onPhone: Bool = false, switched: Bool = false, offline: Bool = false) -> AppState {
        let now = offline ? now - 3 * .hour - 2 * .minute : now
        var readings: [Reading] = []
        func used(_ provider: Provider, _ kind: WindowKind, _ reset: Date, _ points: [(Double, Double)]) {
            readings += points.map { Reading(id(provider), kind, at: now - $0.0 * .minute, from: .sample, usedPercent: $0.1, resetsAt: reset) }
        }
        // 上一个 5 小时用完过，这一个照现在的速度也撑不到重置
        used(.claudeCode, .fiveHour, now - 215 * .minute, [(510, 2), (470, 11), (430, 26), (390, 48), (350, 71), (310, 90), (285, 100)])
        used(.claudeCode, .fiveHour, now + 85 * .minute, [(205, 2), (170, 12), (140, 24), (110, 39), (80, 51), (60, 57), (45, 62), (30, 67.5), (15, 73), (0.5, 78)])
        used(.claudeCode, .week, now + 98 * .hour, [(4000, 4), (2900, 15), (1500, 27), (400, 36), (0.5, 39)])
        used(.codex, .fiveHour, now - 91 * .minute, [(400, 3), (330, 14), (260, 20), (120, 21)])
        used(.codex, .fiveHour, now + 209 * .minute, [(85, 1), (50, 5), (25, 9), (0.5, 12)])
        used(.codex, .week, now + 77 * .hour, [(5000, 6), (3600, 18), (2000, 27), (500, 34), (0.5, 36)])
        let month = KiroUsage.nextMonth(now)
        readings += [(8000.0, 540.0), (4000, 566), (0.5, 590)].map {
            Reading(id(.kiro), .month, at: now - $0.0 * .minute, from: .sample, used: $0.1, limit: 1000, unit: "credits", resetsAt: month)
        }
        let fresh = offline ? now + 3 * .hour : now
        readings.append(Reading(id(.openRouter), .balance, at: fresh - 6 * .minute, from: .sample, balance: 12.4, unit: "USD"))
        readings.append(Reading(id(.deepSeek), .balance, at: fresh - 6 * .minute, from: .sample, balance: 36.8, unit: "CNY"))

        var shown = Config(accounts: accounts)
        (shown.look, shown.alerts, shown.back, shown.menuBarTime, shown.welcomed) = (config.look, config.alerts, config.back, config.menuBarTime, true)
        var state = AppState(config: shown)
        state.readings = readings
        state.isSample = true
        let plans: [Provider: String] = [.claudeCode: "Max", .codex: "Plus"]
        state.tracked = accounts.map { Tracked($0.id, $0.key, from: onPhone && !$0.provider.usesKey ? L("书房电脑") : nil, plan: plans[$0.provider]) }
        if switched { state.tracked[0].trouble = .otherProvider }
        state.devices = [DeviceInfo(name: L("书房电脑"), os: "windows", seenAt: now)]
        state.ranOut = [285 * TimeInterval.minute, 2 * .day, 4 * .day, 12 * .day].map { RanOut(id(.claudeCode), .fiveHour, at: now - $0) }
        return state
    }

    public static func usage(_ now: Date, zone: TimeZone = .current) -> [Spend] {
        let day = Day(zone)
        let start = day.calendar.dateInterval(of: .hour, for: now)!.start
        return (0 ..< 31 * 24).flatMap { i -> [Spend] in
            let at = start - Double(i) * .hour
            let hour = day.hour(at)
            // 白天忙，下午最忙，周末少
            let busy = switch hour {
            case ..<9, 23...: 0.0
            case ..<12: 9.0
            case ..<14: 4.0
            case ..<18: 21.0
            case ..<20: 8.0
            default: 5.0
            }
            guard busy > 0 else { return [] }
            let parts = day.calendar.dateComponents([.day, .weekday], from: at)
            let week = [1, 7].contains(parts.weekday) ? 0.2 : 1.0
            let wave = 0.75 + Double((parts.day! * 7 + hour * 3) % 11) / 20
            let claude = Spend(id(.claudeCode), hour: at, tokens: Int(busy * week * wave * 11_000))
            return hour % 3 == 0 ? [claude] : [claude, Spend(id(.codex), hour: at, tokens: Int(busy * week * wave * 5_000))]
        }
    }
}
