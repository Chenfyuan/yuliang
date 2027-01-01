import SwiftUI
import YuanqueCore
import YuanqueHost

struct AccountPage: View {
    let key: AccountKey
    @Environment(Desk.self) private var desk
    @State private var removing: Account?

    var body: some View {
        PageView(title: key.title) {
            if let card = desk.board[key] { content(card) }
        }
        .confirmationDialog(removing.map { L("移除 \($0.key.title)？") } ?? "", isPresented: Binding { removing != nil } set: { if !$0 { removing = nil } }, presenting: removing) { account in
            Button(L("移除"), role: .destructive) {
                desk.page = .overview
                Task { await desk.engine.remove(account.id) }
            }
            Button(L("取消"), role: .cancel) {}
        } message: { Text(warning($0)) }
    }

    private func warning(_ account: Account) -> String {
        if account.provider.usesKey { return L("这台设备上存的 Key 和它的历史会删掉，想加回来要再填一次。") }
        if desk.engine.isOurs(account), let name = account.name { return L("会退出“\(name)”的登录，并删掉圆缺里它的历史。你平时用的那个不受影响。") }
        return L("它的历史会删掉。\(account.provider.name) 本身不受影响，登录也还在。")
    }

    @ViewBuilder private func content(_ card: AccountCard) -> some View {
        if !card.about.isEmpty { Text(card.about).font(.title3).foregroundStyle(.secondary) }
        if !card.reason.isEmpty { Text(card.reason).foregroundStyle(.secondary).padding(.top, 4) }
        VStack(spacing: 12) {
            if let notice = desk.board.notices.first(where: { $0.account == key }) {
                NoticeBar(title: notice.title, text: notice.text, button: notice.button) { if let fix = notice.fix { desk.sheet = .fix(fix) } else { desk.engine.refresh() } }
            } else if !card.hasData {
                NoticeBar(title: card.trouble?.sentence ?? card.note, text: card.fix?.explain ?? L("会自动再试。"), button: card.fix?.button ?? L("再问一次")) { if let fix = card.fix { desk.sheet = .fix(fix) } else { desk.engine.refresh() } }
            }
            if desk.state.elsewhere, key.provider == .claudeCode, card.trouble == nil, own(card)?.folder == nil {
                NoticeBar(title: L("Claude Code 现在连的是别家"), text: L("你的设置里填了别家的地址或 Key，这会儿用的不是订阅额度。下面仍然是你的订阅额度。"), symbol: "info.circle.fill")
            }
            if card.isPrepaid, card.hasData {
                Panel(padding: 20) {
                    VStack(alignment: .leading, spacing: 4) {
                        Text(Format.capital(L("余额"))).foregroundStyle(.secondary)
                        Text(card.money).figures(36)
                    }
                }
            }
            if !card.quotas.isEmpty { Pairs(items: card.quotas) { QuotaPanel(quota: $0) } }
            if let chart = Trend.Chart(desk.state, card, now: desk.board.now) {
                Panel(padding: 20) {
                    VStack(alignment: .leading, spacing: 12) {
                        Text(chart.title).fontWeight(.semibold)
                        TrendView(lines: [chart.line], ticks: chart.ticks)
                    }
                }
                .accessibilityElement(children: .ignore).accessibilityLabel(chart.spoken)
            }
        }
        .padding(.top, 14)
        Heading(L("这个账户"))
        settings(card)
    }

    /// 这台电脑上添加的那个，几台电脑合在一起时才可能没有。
    private func own(_ card: AccountCard) -> Account? { desk.state.config.accounts.first { card.group.ids.contains($0.id) } }

    private func settings(_ card: AccountCard) -> some View {
        Rows {
            Row("eye", L("在概览里显示")) { toggle(card, \.hidden) }
            Row("bell", L("快用完时提醒"), desk.state.config.alerts ? "" : L("设置里把提醒整个关掉了")) { toggle(card, \.muted).disabled(!desk.state.config.alerts) }
            if key.provider == .claudeCode, own(card)?.folder == nil, !desk.board.isSample { StatusLineRow() }
            if let account = own(card), !desk.board.isSample {
                if account.provider.usesKey { Row("key", "API Key", L("Key 加密后存在这台设备上，只发给它自己的服务商。")) { Button(L("换一个")) { desk.sheet = .key(account.provider, account) } } }
                if account.provider.allowsMany {
                    Row("pencil", L("名字"), account.name ?? L("没起名字")) { Button(L("改名")) { desk.sheet = .rename(account) } }
                }
                Row("trash", L("移除这个账户")) { Button(L("移除")) { removing = account } }
            }
        }
        .buttonBorderShape(.capsule)
    }

    private func toggle(_ card: AccountCard, _ set: WritableKeyPath<Config, Set<String>>) -> some View {
        let ids = card.group.ids
        return Toggle("", isOn: Binding { desk.state.config[keyPath: set].isDisjoint(with: ids) } set: { on in
            desk.configure { config in if on { config[keyPath: set].subtract(ids) } else { config[keyPath: set].formUnion(ids) } }
        })
        .toggleStyle(.switch).labelsHidden().disabled(desk.board.isSample)
    }
}

private struct QuotaPanel: View {
    let quota: Quota

    var body: some View {
        Panel(padding: 20) {
            HStack(spacing: 22) {
                Ring(left: quota.left, color: quota.mood.color, width: 5.5).frame(width: 84, height: 84)
                VStack(alignment: .leading, spacing: 2) {
                    Text(Format.capital(quota.kind.quota)).foregroundStyle(.secondary)
                    Text(quota.leftText).figures(36)
                    Text(quota.detail).fontWeight(quota.mood == .caution || quota.mood == .critical ? .semibold : .regular).monospacedDigit().foregroundStyle(quota.mood.textColor).fixedSize(horizontal: false, vertical: true)
                }
            }
        }
        .accessibilityElement(children: .ignore).accessibilityLabel(quota.spoken)
    }
}

/// 接上 Claude Code 官方的状态栏，在终端里用的时候实时更新。
private struct StatusLineRow: View {
    @Environment(Desk.self) private var desk

    var body: some View {
        let line = desk.engine.statusLine
        if line != .notFound {
            Row("terminal", L("终端状态栏"), note(line)) {
                if line != .broken {
                    Button(line == .ready ? L("接入") : L("断开")) { desk.failure = desk.engine.connectStatusLine(line == .ready) }
                }
            }
        }
    }

    private func note(_ line: Engine.StatusLine) -> String {
        switch line {
        case .broken: L("它的 settings.json 不是有效的 JSON，先修好再接入")
        case .waiting: L("已接入，还没运行过。只有终端版会运行它，桌面 App 和 VS Code 不会")
        case .noLimits: L("已接入，运行过，但没收到额度。只有订阅账号有，要等它回完一条消息")
        case .working: L("已接入")
        default: L("可选。在终端里用的时候实时更新，你原来的状态栏照常显示")
        }
    }
}
