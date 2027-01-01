import Foundation

public struct WindowState: Equatable, Sendable {
    public let kind: WindowKind
    public let leftPercent: Double?
    public let used: Double?
    public let limit: Double?
    public let resetsAt: Date?
    public let forecast: Forecast
    /// 这个窗口还没开始计时：刚重置，或者一直没用过。
    public let idle: Bool
}

public struct ToolState: Equatable, Sendable {
    public let account: AccountKey
    public let windows: [WindowState]
    public let observedAt: Date
    public let stale: Bool
    /// 最近一次用量真的涨了的时间。定时查询会让 observedAt 一直是新的，看不出你在用谁。
    public let usedAt: Date?

    /// 最先卡住你的那个窗口：先看谁会先用完，都撑得住就看谁剩得少。
    public var tightest: WindowState? {
        func rank(_ w: WindowState) -> (Int, Date, Double) {
            (w.forecast.outlook == .exhausted ? 0 : w.forecast.outlook == .runsOut ? 1 : 2, w.forecast.runsOutAt ?? .distantFuture, w.leftPercent ?? 101)
        }
        return windows.min { rank($0) < rank($1) }
    }
}

public struct BalanceState: Equatable, Sendable {
    public let account: AccountKey
    public let amount: Double
    public let unit: String
    public let observedAt: Date
}

public struct Advice: Equatable, Sendable {
    public enum Kind: Sendable {
        /// 当前工具快用完，到点换另一个。
        case switchSoon
        /// 已经用完，现在就换。
        case switchNow
        /// 会用完或已用完，但没有别的可换。
        case wait
        /// 都撑得到重置。
        case fine
        /// 还没有数据。
        case empty
    }

    public var kind: Kind
    public var tool: AccountKey?
    public var runsOutAt: Date?
    public var backAt: Date?
    public var switchTo: AccountKey?

    static func of(_ tools: [ToolState], now: Date) -> Advice {
        guard !tools.isEmpty else { return Advice(kind: .empty) }
        // 你最近在用谁，就围着谁说。这个月早就用完的 Kiro 不该一直占着首屏
        let current = tools.filter { $0.usedAt != nil }.max { $0.usedAt! < $1.usedAt! }
        let pressed = (current.map { [$0] } ?? tools)
            .filter { [.runsOut, .exhausted].contains($0.tightest?.forecast.outlook) }
            .min { ($0.tightest!.forecast.runsOutAt ?? .distantFuture) < ($1.tightest!.forecast.runsOutAt ?? .distantFuture) }
        guard let pressed, let window = pressed.tightest else {
            let shown = current ?? tools.min { ($0.tightest?.leftPercent ?? 101) < ($1.tightest?.leftPercent ?? 101) }!
            return Advice(kind: .fine, tool: shown.account, backAt: shown.tightest?.resetsAt)
        }
        let exhausted = window.forecast.outlook == .exhausted
        let at = exhausted ? now : window.forecast.runsOutAt ?? now
        let next = tools.filter { $0.account != pressed.account && usable($0, at) }.max { ($0.tightest?.leftPercent ?? 0) < ($1.tightest?.leftPercent ?? 0) }
        return Advice(kind: next == nil ? .wait : exhausted ? .switchNow : .switchSoon, tool: pressed.account,
                      runsOutAt: window.forecast.runsOutAt, backAt: window.resetsAt, switchTo: next?.account)
    }

    /// 到那一刻还有得用：没有哪个窗口已经用完，也不会在那之后一小时内用完。
    private static func usable(_ tool: ToolState, _ at: Date) -> Bool {
        !tool.windows.isEmpty && tool.windows.allSatisfy { w in
            switch w.forecast.outlook {
            case .exhausted: w.resetsAt.map { $0 <= at } ?? false
            case .runsOut: w.forecast.runsOutAt! > at + .hour
            default: (w.leftPercent ?? 0) >= 5
            }
        }
    }
}

public struct Overview: Equatable, Sendable {
    public let tools: [ToolState]
    public let balances: [BalanceState]
    public let advice: Advice
    public let updatedAt: Date?
    /// 有以前的读数，但现在问不到的账户。数字照样给出来，只是不拿来算该用谁。
    public let unreadable: [AccountKey]

    /// 现在问得到的。
    public var readable: [ToolState] { tools.filter { !unreadable.contains($0.account) } }

    /// accounts 的顺序就是显示的顺序，每个账户带着自己的读数。
    public init(_ accounts: [(key: AccountKey, readings: [Reading])], now: Date, unreadable isLost: (AccountKey) -> Bool = { _ in false }) {
        var tools: [ToolState] = [], balances: [BalanceState] = []
        for (account, history) in accounts {
            let readings = history.filter { $0.observedAt <= now }
            if account.provider.isPrepaid {
                let wallets = Dictionary(grouping: readings.filter { $0.window == .balance }, by: { $0.unit ?? "USD" })
                for (unit, group) in wallets.sorted(by: { $0.key < $1.key }) {
                    let latest = group.max { $0.observedAt < $1.observedAt }!
                    if let amount = latest.balance { balances.append(BalanceState(account: account, amount: amount, unit: unit, observedAt: latest.observedAt)) }
                }
                continue
            }
            let windows = WindowKind.allCases.compactMap { kind -> (latest: Reading, readings: [Reading])? in
                let some = readings.filter { $0.window == kind }
                return some.max { $0.observedAt < $1.observedAt }.map { ($0, some) }
            }
            guard let seen = windows.map(\.latest.observedAt).max() else { continue }
            // 套餐变化后会少一个窗口，比同一账户最新读数旧一天以上的窗口不再显示
            let states = windows.filter { seen.timeIntervalSince($0.latest.observedAt) < .day }.map { latest, some in
                let current = latest.at(now)
                return WindowState(kind: latest.window, leftPercent: current.usedShare.map { 100 - $0 }, used: current.used, limit: current.limit,
                                   resetsAt: current.resetsAt, forecast: Forecast.run(some, now: now), idle: Self.isIdle(latest, now))
            }
            tools.append(ToolState(account: account, windows: states, observedAt: seen, stale: now.timeIntervalSince(seen) > Reading.staleAfter,
                                   usedAt: windows.compactMap { Self.lastRise($0.readings) }.max()))
        }
        let lost = tools.map(\.account).filter(isLost)
        self.tools = tools
        self.balances = balances
        self.unreadable = lost
        self.advice = Advice.of(tools.filter { !lost.contains($0.account) }, now: now)
        self.updatedAt = (tools.map(\.observedAt) + balances.map(\.observedAt)).max()
    }

    /// 一点没用时，服务端给的重置时间总是“现在起满一个窗口”，每问一次都往后挪。
    /// 这个时间不能当真，真正的倒计时从第一次用才开始。
    private static func isIdle(_ latest: Reading, _ now: Date) -> Bool {
        guard latest.window == .fiveHour || latest.window == .week else { return false }
        guard let reset = latest.resetsAt else { return latest.usedShare == 0 }
        return reset <= now || (latest.usedShare == 0 && abs(reset.timeIntervalSince(latest.observedAt) - latest.window.length!) < 2 * .minute)
    }

    private static func lastRise(_ readings: [Reading]) -> Date? {
        let sorted = readings.sorted { $0.observedAt < $1.observedAt }
        return sorted.indices.dropFirst().last { (sorted[$0].usedShare ?? 0) > (sorted[$0 - 1].at(sorted[$0].observedAt).usedShare ?? 0) }.map { sorted[$0].observedAt }
    }
}
