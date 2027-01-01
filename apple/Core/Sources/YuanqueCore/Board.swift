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
    public var spoken: String { Format.join(L("\(kind.quota)剩 \(leftText)"), detail) }

    init(_ w: WindowState, old: Bool, now: Date, zone: TimeZone) {
        let left = w.leftPercent ?? 0
        kind = w.kind
        self.left = left
        leftText = w.leftPercent == nil ? L("未知") : "\(Format.percent(left))%"
        mood = old ? .old : w.forecast.outlook == .exhausted || left <= 5 ? .critical : w.forecast.outlook == .runsOut || left <= 20 ? .caution : .normal
        resetsAt = w.idle ? nil : w.resetsAt
        runsOutAt = !old && w.forecast.outlook == .runsOut ? w.forecast.runsOutAt : nil
        let reset = w.resetsAt.map { Format.clock($0, now: now, zone: zone, .resets) } ?? ""
        let fate = old ? "" : w.forecast.outlook == .exhausted ? L("用完了") : runsOutAt.map { Format.clock($0, now: now, zone: zone, .runsOut) } ?? ""
        let amount = Self.amount(w)
        hint = Format.capital(w.idle ? L("用了才计时") : runsOutAt != nil ? fate : !reset.isEmpty ? reset : !fate.isEmpty ? fate : amount)
        detail = w.idle ? L("还没开始用，用了才计时") : Format.join(fate.isEmpty ? amount : fate, reset)
    }

    static func amount(_ w: WindowState) -> String {
        guard let used = w.used, let limit = w.limit else { return "" }
        return L("剩 \(Format.count(max(0, limit - used)))，共 \(Format.count(limit))")
    }
}

/// 一个账户：概览上的卡片、菜单栏面板的一行、侧边栏的一项和详情页，看的都是它。
public struct AccountCard: Equatable, Sendable, Identifiable {
    public let account: AccountKey
    public let group: AccountGroup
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
    /// 现在读不到的那个来源。
    public let trouble: Tracked?
    public let fix: Fix?
    public let unreadable: Bool
    public let observedAt: Date?

    public var id: AccountKey { account }
    public var title: String { account.title }
    public var isPrepaid: Bool { account.provider.isPrepaid }
    /// 刚读不到，数字还新，照常显示，只在详情页说一句原因。
    public var reason: String { hasData && !unreadable ? trouble.map { Format.stop($0.sentence) } ?? "" : "" }
    public var others: [Quota] { quotas.filter { $0.kind != main?.kind } }
    public var hasData: Bool { main != nil || !money.isEmpty }
    public var mood: Mood { main?.mood ?? (unreadable ? .old : .normal) }
    /// 侧边栏最右边的字：22% 或 $12.40。
    public var short: String { main?.leftText ?? money }
    public var smallPrint: String { money.isEmpty ? Format.capital(updated) : Format.join(L("余额"), updated) }
    /// 详情页标题下面的那行。
    public var about: String { Format.join(plan.isEmpty ? "" : L("\(plan) 套餐"), updated) }

    /// 列表里名字下面的那行。
    public var line: String {
        guard let main else { return isPrepaid ? Format.capital(L("余额")) : note }
        if unreadable { return Format.capital(updated) }
        return others.isEmpty ? (amount.isEmpty ? Format.capital(main.kind.quota) : amount) : Format.join(others.map { L("\($0.kind.label)剩 \(Format.percent($0.left))%", "quota.windowLeft") })
    }

    init(_ group: AccountGroup, _ state: AppState, _ everything: Overview, now: Date, zone: TimeZone) {
        let tool = everything.tools.first { $0.account == group.key }
        let balances = everything.balances.filter { $0.account == group.key }
        account = group.key
        self.group = group
        observedAt = tool?.observedAt ?? balances.map(\.observedAt).max()
        let lost = observedAt != nil && state.isUnreadable(group, observedAt, now)
        unreadable = lost
        // 套餐名取最近有读数的那台的
        let latest = Dictionary(grouping: state.readings.filter { group.ids.contains($0.account) }, by: \.account).mapValues { $0.map(\.observedAt).max()! }
        plan = group.members.sorted { (latest[$0.id] ?? .distantPast) > (latest[$1.id] ?? .distantPast) }.compactMap(\.plan).first ?? ""
        updated = observedAt.map { lost ? L("上次读到：\(Format.past($0, now: now, zone: zone))") : Format.ago($0, now: now) } ?? ""
        quotas = (tool?.windows ?? []).map { Quota($0, old: lost, now: now, zone: zone) }
        let tight = tool?.tightest
        main = quotas.first { $0.kind == tight?.kind }
        amount = quotas.count == 1 ? tight.map(Quota.amount) ?? "" : ""
        money = balances.map { Format.money($0.amount, $0.unit) }.joined(separator: "  ")
        // 有一台读得到就不提毛病
        let stuck = group.members.contains { $0.asked && ($0.trouble == nil || $0.partial) } ? nil : group.members.first { $0.trouble != nil }
        trouble = stuck
        let empty = tool == nil && balances.isEmpty
        note = empty ? stuck.map { Format.stop($0.problem ?? $0.trouble!.text(group.key, at: $0.from)) } ?? "" : ""
        fix = stuck?.fix
    }
}

/// 概览顶上的提示：哪个账户问不到，为什么，怎么办。
public struct Notice: Equatable, Sendable, Identifiable {
    public let account: AccountKey?
    public let title: String
    public let text: String
    public let fix: Fix?
    public var id: String { title }
    public var button: String { fix?.button ?? L("再问一次") }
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
    public let notices: [Notice]
    public let isSample: Bool

    public var isEmpty: Bool { tools.isEmpty && balances.isEmpty }

    /// 首屏说的那个账户，菜单栏和小组件的圆环画的就是它。
    public var focus: AccountCard? { tools.first { $0.account == headline.tool } ?? tools.first { $0.main != nil } }

    public subscript(_ account: AccountKey) -> AccountCard? { accounts.first { $0.account == account } }

    public init(_ state: AppState, now: Date, zone: TimeZone = .current, onPhone: Bool = false) {
        let everything = state.everything(now)
        let overview = state.overview(now)
        // 添加了，而且查到过或者只差一步。没装的工具不占地方，在“添加账户”里能找到。手机上列出全部，电脑报了就有
        let accounts = state.groups.map { AccountCard($0, state, everything, now: now, zone: zone) }
            .filter { $0.hasData || ($0.trouble != nil && (onPhone || $0.trouble?.trouble != .notInstalled)) }
        let shown = accounts.filter { state.shows($0.group) }
        let tools = shown.filter { !$0.isPrepaid }
        let lost = tools.filter(\.unreadable)
        let silent = lost.compactMap { $0.group.members.compactMap { state.silent($0, now) }.max { ($0.seenAt ?? .distantPast) < ($1.seenAt ?? .distantPast) } }
            .max { ($0.seenAt ?? .distantPast) < ($1.seenAt ?? .distantPast) }

        self.now = now
        self.overview = overview
        self.accounts = accounts
        // 问不到的排在后面，先看能用的
        self.tools = tools.filter { !$0.unreadable } + lost
        balances = shown.filter(\.isPrepaid)
        ahead = Ahead(overview, now: now, zone: zone)
        isSample = state.isSample
        if let silent, overview.readable.isEmpty, let seen = lost.compactMap(\.observedAt).max() {
            // 一小时以上只说小时，不用精确到分
            let gap = silent.seenAt.map { at in
                let gone = now.timeIntervalSince(at)
                return Format.duration(gone < .hour ? gone : (gone / .hour).rounded(.down) * .hour)
            }
            let quiet = gap.map { L("\($0)没有消息") } ?? L("一直没有消息")
            headline = Headline("\(silent.name) \(quiet)", lines: [silent.name, quiet], L("下面是\(Format.past(seen, now: now, zone: zone)) 读到的数字，现在可能变了。"))
            let direct = balances.filter { card in !card.unreadable && card.group.members.contains { $0.from == nil } }.map(\.title)
            notices = [Notice(account: nil, title: L("电脑可能关机或断网了"),
                              text: Format.paragraph(L("电脑一上线就会自动更新。"), direct.isEmpty ? "" : L("\(Format.list(direct)) 由手机直接查，不受影响。")), fix: nil)]
        } else {
            headline = Headline(overview, now: now, zone: zone)
            notices = shown.filter(\.unreadable).map { card in
                let seen = card.observedAt.map { Format.past($0, now: now, zone: zone) } ?? ""
                guard let source = card.trouble, let trouble = source.trouble else {
                    return Notice(account: card.account, title: L("报 \(card.title) 的电脑没有消息"), text: L("数字是\(seen) 读到的，电脑一上线就会自动更新。"), fix: nil)
                }
                let text = trouble == .otherProvider ? L("你的订阅额度没丢，只是暂时问不到。用 CC Switch 之类的工具切回官方登录，几分钟内就会恢复。")
                    : source.from == nil ? L("数字是\(seen) 读到的，过几分钟会自动再试。") : L("数字是\(seen) 读到的，那边好了会自动恢复。")
                // 切走了的，登录也没用，要用户自己切回来
                return Notice(account: card.account, title: source.problem ?? trouble.text(card.account, at: source.from), text: text, fix: trouble == .otherProvider ? nil : source.fix)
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
            let points = Trend.points(state.readings.filter { card.group.ids.contains($0.account) && $0.window == kind }, from: from, now: now)
            guard points.count > 2, let first = points.first, let last = points.last else { return nil }
            let quota = Format.capital(kind.quota)
            self.points = points
            title = kind == .fiveHour ? L("\(quota)，过去 12 小时") : L("\(quota)，过去 7 天")
            ticks = Trend.ticks(from: from, now: now, zone: zone)
            spoken = L("\(title)的走势，从 \(Format.percent(first.left))% 到现在的 \(Format.percent(last.left))%")
        }
    }
}

extension Board {
    /// 菜单栏上圆环旁边的字：还能用多久，用完了就写还要等多久，撑得住就写剩多少。
    public var menuBarText: String? {
        guard let focus, let main = focus.main, !focus.unreadable else { return nil }
        if let end = main.runsOutAt, end > now { return Format.short(end.timeIntervalSince(now)) }
        if main.left <= 0, let back = main.resetsAt, back > now { return L("等 \(Format.short(back.timeIntervalSince(now)))") }
        return main.leftText
    }
}

extension Tracked {
    /// 为什么读不到，一句话。能读到是空的。
    public var sentence: String { trouble.map { problem ?? $0.text(key, at: from) } ?? "" }
}
