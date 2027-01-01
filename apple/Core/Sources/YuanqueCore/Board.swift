import Foundation

/// old 是上次读到的数字，现在问不到，只用灰色。
public enum Mood: Sendable { case normal, caution, critical, old }

/// 一个额度窗口在界面上的样子。
public struct Quota: Equatable, Sendable, Identifiable {
    public let kind: WindowKind
    public let left: Double
    public let leftText: String
    public let mood: Mood
    /// 卡片上的一句：快用完时说几点用完，不然说几点重置。
    public let hint: String
    /// 详情页上说全：几点用完，几点重置。
    public let detail: String
    public let resetsAt: Date?
    public let runsOutAt: Date?

    public var id: WindowKind { kind }
    public var spoken: String { Format.join("\(kind.quota)剩 \(leftText)", detail) }

    init(_ w: WindowState, old: Bool, now: Date, zone: TimeZone) {
        let left = w.leftPercent ?? 0
        kind = w.kind
        self.left = left
        leftText = w.leftPercent == nil ? "未知" : "\(Format.percent(left))%"
        mood = old ? .old : w.forecast.outlook == .exhausted || left <= 5 ? .critical : w.forecast.outlook == .runsOut || left <= 20 ? .caution : .normal
        resetsAt = w.idle ? nil : w.resetsAt
        runsOutAt = !old && w.forecast.outlook == .runsOut ? w.forecast.runsOutAt : nil
        let reset = w.resetsAt.map { Format.clock($0, now: now, zone: zone, then: "重置") } ?? ""
        let fate = old ? "" : w.forecast.outlook == .exhausted ? "用完了" : runsOutAt.map { Format.clock($0, now: now, zone: zone, then: "用完") } ?? ""
        let amount = Self.amount(w)
        hint = w.idle ? "用了才计时" : runsOutAt != nil ? fate : !reset.isEmpty ? reset : !fate.isEmpty ? fate : amount
        detail = w.idle ? "还没开始用，用了才计时" : Format.join(fate.isEmpty ? amount : fate, reset)
    }

    static func amount(_ w: WindowState) -> String {
        guard let used = w.used, let limit = w.limit else { return "" }
        return "剩 \(Format.count(max(0, limit - used)))，共 \(Format.count(limit))"
    }
}

/// 一个账户：概览上的卡片、菜单栏面板的一行、侧边栏的一项和详情页，看的都是它。
public struct AccountCard: Equatable, Sendable, Identifiable {
    public let account: AccountID
    /// 套餐名，不知道就是空的。
    public let plan: String
    public let updated: String
    public let quotas: [Quota]
    /// 最先卡住你的那个额度，卡片上放大的就是它。
    public let main: Quota?
    /// 只有一个额度时，最下面写剩多少、共多少。
    public let amount: String
    public let money: String
    /// 为什么还没有数字。
    public let note: String
    public let fix: Fix?
    public let unreadable: Bool
    public let observedAt: Date?

    public var id: AccountID { account }
    public var title: String { account.title }
    public var isPrepaid: Bool { account.provider.isPrepaid }
    public var others: [Quota] { quotas.filter { $0.kind != main?.kind } }
    public var hasData: Bool { main != nil || !money.isEmpty }
    public var mood: Mood { main?.mood ?? (unreadable ? .old : .normal) }
    /// 侧边栏最右边的字：22% 或 $12.40。
    public var short: String { main?.leftText ?? money }
    public var smallPrint: String { money.isEmpty ? updated : "余额，\(updated)" }
    /// 详情页标题下面的那行。
    public var about: String { Format.join(plan.isEmpty ? "" : "\(plan) 套餐", updated) }

    /// 列表里名字下面的那行。
    public var line: String {
        guard let main else { return isPrepaid ? "余额" : note }
        if unreadable { return updated }
        return others.isEmpty ? (amount.isEmpty ? main.kind.quota : amount) : others.map { "\($0.kind.label)剩 \($0.leftText)" }.joined(separator: "，")
    }

    init(_ account: AccountID, _ state: AppState, _ everything: Overview, now: Date, zone: TimeZone) {
        let link = state.links[account]
        let tool = everything.tools.first { $0.account == account }
        let balances = everything.balances.filter { $0.account == account }
        let lost = everything.unreadable.contains(account) || (account.provider.isPrepaid && state.isUnreadable(account, now))
        self.account = account
        unreadable = lost
        plan = link?.plan ?? ""
        observedAt = tool?.observedAt ?? balances.map(\.observedAt).max()
        updated = observedAt.map { lost ? "上次读到：\(Format.past($0, now: now, zone: zone))" : Format.ago($0, now: now) } ?? ""
        quotas = (tool?.windows ?? []).map { Quota($0, old: lost, now: now, zone: zone) }
        let tight = tool?.tightest
        main = quotas.first { $0.kind == tight?.kind }
        amount = quotas.count == 1 ? tight.map(Quota.amount) ?? "" : ""
        money = balances.map { Format.money($0.amount, $0.unit) }.joined(separator: "  ")
        let empty = tool == nil && balances.isEmpty
        note = empty ? link?.problem.map { $0 + "。" } ?? "" : ""
        fix = link?.fix
    }
}

/// 概览顶上的提示：哪个账户问不到，为什么，怎么办。
public struct Trouble: Equatable, Sendable, Identifiable {
    public let account: AccountID?
    public let title: String
    public let text: String
    public let fix: Fix?
    public var id: String { account?.id ?? title }
    public var button: String { fix?.button ?? "再问一次" }
}

/// 某一刻界面上该显示什么，全部从 AppState 算出来。窗口、菜单栏、小组件和手机看的是同一份。
public struct Board: Equatable, Sendable {
    public let now: Date
    public let headline: Headline
    public let overview: Overview
    public let ahead: Ahead
    /// 所有账户，侧边栏里列的。
    public let accounts: [AccountCard]
    /// 概览里有额度的账户，藏起来的不在里面。
    public let tools: [AccountCard]
    /// 概览里只有余额的账户。
    public let balances: [AccountCard]
    public let troubles: [Trouble]
    public let isSample: Bool

    public var isEmpty: Bool { tools.isEmpty && balances.isEmpty }

    /// 首屏说的那个账户，菜单栏和小组件的圆环画的就是它。
    public var focus: AccountCard? { tools.first { $0.account == headline.tool } ?? tools.first { $0.main != nil } }

    public subscript(_ account: AccountID) -> AccountCard? { accounts.first { $0.account == account } }

    public init(_ state: AppState, now: Date, zone: TimeZone = .current, onPhone: Bool = false) {
        let everything = state.everything(now)
        let overview = state.overview(now)
        // 添加了，而且查到过或者只差一步。没装的工具不占地方，在“添加账户”里能找到
        let accounts = state.accounts.sorted().map { AccountCard($0, state, everything, now: now, zone: zone) }
            .filter { card in card.hasData || state.links[card.account].map { $0.problem != nil && !$0.missing } ?? false }
        let shown = accounts.filter { state.config.shows($0.account) }
        // 手机上问不到的排在后面，先看能用的
        let tools = shown.filter { !$0.isPrepaid }
        let lost = tools.filter(\.unreadable)
        let silent = lost.compactMap { state.silent($0.account, now) }.max { ($0.seenAt ?? .distantPast) < ($1.seenAt ?? .distantPast) }

        self.now = now
        self.overview = overview
        self.accounts = accounts
        self.tools = onPhone || !lost.isEmpty ? tools.filter { !$0.unreadable } + lost : tools
        balances = shown.filter(\.isPrepaid)
        ahead = Ahead(overview, now: now, zone: zone)
        isSample = state.isSample
        if let silent, overview.readable.isEmpty, let seen = lost.compactMap(\.observedAt).max() {
            let name = silent.name.isEmpty ? "电脑" : silent.name
            // 一小时以上只说小时，不用精确到分
            let gap = silent.seenAt.map { at in
                let gone = now.timeIntervalSince(at)
                return Format.duration(gone < .hour ? gone : (gone / .hour).rounded(.down) * .hour)
            } ?? "很久"
            headline = Headline(offline: name, "\(gap)没有消息", "下面是 \(Format.past(seen, now: now, zone: zone).replacingOccurrences(of: "今天 ", with: "")) 读到的数字，现在可能变了。")
            let keyed = balances.filter { !$0.unreadable }.map(\.title)
            troubles = [Trouble(account: nil, title: "电脑可能关机或断网了",
                                text: "电脑一上线就会自动更新。" + (keyed.isEmpty ? "" : "\(keyed.joined(separator: " 和 ")) 由手机直接查，不受影响。"), fix: nil)]
        } else {
            headline = Headline(overview, now: now, zone: zone)
            troubles = shown.filter(\.unreadable).map { card in
                let link = state.links[card.account]
                let seen = card.observedAt.map { Format.past($0, now: now, zone: zone) } ?? ""
                if link?.switched == true {
                    return Trouble(account: card.account, title: "\(card.title) 正在用其他供应商",
                                   text: "你的订阅额度没丢，只是暂时问不到。\(onPhone ? "在电脑上" : "用 CC Switch 之类的工具")切回官方登录，几分钟内就会恢复。", fix: nil)
                }
                if let silent = state.silent(card.account, now) {
                    return Trouble(account: card.account, title: "\(silent.name) 没有消息", text: "\(card.title) 的数字是\(seen) 读到的，电脑一上线就会自动更新。", fix: nil)
                }
                return Trouble(account: card.account, title: link?.problem ?? "", text: "数字是\(seen) 读到的，过几分钟会再问一次。", fix: link?.fix)
            }
        }
    }
}

extension Trend {
    /// 一个账户详情页上画哪条线：5 小时的额度看半天，更长的看一周。
    public struct Chart: Equatable, Sendable {
        public let title: String
        public let points: [Point]
        public let ticks: [Tick]
        public let spoken: String

        public init?(_ state: AppState, _ card: AccountCard, now: Date, zone: TimeZone = .current) {
            guard let kind = card.quotas.contains(where: { $0.kind == .fiveHour }) ? .fiveHour : card.main?.kind else { return nil }
            let from = now - (kind == .fiveHour ? 12 * .hour : 7 * .day)
            let points = Trend.points(state.readings.filter { $0.account == card.account && $0.window == kind }, from: from, now: now)
            guard points.count > 2, let first = points.first, let last = points.last else { return nil }
            let span = kind == .fiveHour ? "过去 12 小时" : "过去 7 天"
            self.points = points
            title = "\(kind.quota)，\(span)"
            ticks = Trend.ticks(from: from, now: now, zone: zone)
            spoken = "\(kind.quota)\(span)的走势，从 \(Format.percent(first.left))% 到现在的 \(Format.percent(last.left))%"
        }
    }
}
