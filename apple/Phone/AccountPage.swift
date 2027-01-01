import SwiftUI
import YuanqueCore

struct AccountPage: View {
    let key: AccountKey
    @Environment(Desk.self) private var desk
    @State private var removing: Account?

    var body: some View {
        Page { if let card = desk.board[key] { content(card) } }
            .navigationTitle(key.title).navigationBarTitleDisplayMode(.inline)
            .confirmationDialog(removing.map { L("移除 \($0.key.title)？") } ?? "", isPresented: Binding { removing != nil } set: { if !$0 { removing = nil } }, titleVisibility: .visible, presenting: removing) { account in
                Button(L("移除"), role: .destructive) {
                    desk.path.removeAll()
                    desk.store.remove(account.id)
                }
            } message: { _ in Text(L("这台设备上存的 Key 和它的历史会删掉，想加回来要再填一次。")) }
    }

    @ViewBuilder private func content(_ card: AccountCard) -> some View {
        if let notice = desk.board.notices.first(where: { $0.account == key }) { NoticeBar(title: notice.title, text: notice.text) }
        else if !card.hasData { NoticeBar(title: card.trouble?.sentence ?? card.note, text: L("会自动再试。")) }
        if !card.reason.isEmpty { Text(card.reason).font(.footnote).foregroundStyle(.secondary).frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 18) }
        if let main = card.main { MainQuota(card: card, main: main) }
        if card.isPrepaid, card.hasData {
            Panel {
                Text(Format.capital(L("余额"))).font(.subheadline).foregroundStyle(.secondary)
                Text(card.money).figures(40).minimumScaleFactor(0.6).lineLimit(1)
                Text(Format.capital(card.updated)).font(.subheadline).foregroundStyle(.secondary)
            }
        }
        ForEach(card.others) { quota in
            Panel {
                HStack(alignment: .firstTextBaseline) {
                    Text(Format.capital(quota.kind.quota)).foregroundStyle(.secondary)
                    Spacer()
                    Text(quota.hint).foregroundStyle(quota.mood.textColor)
                }
                .font(.subheadline)
                HStack(spacing: 16) {
                    Text(quota.leftText).figures(24).foregroundStyle(quota.mood == .old ? .secondary : .primary).fixedSize()
                    LevelLine(left: quota.left, color: quota.mood.color)
                }
                .padding(.top, 4)
            }
            .accessibilityElement(children: .ignore).accessibilityLabel(quota.spoken)
        }
        if let chart = Trend.Chart(desk.state, card, now: desk.board.now) {
            Panel {
                Text(chart.title).font(.subheadline).fontWeight(.semibold).padding(.bottom, 12)
                TrendView(lines: [chart.line], ticks: chart.ticks, height: 92)
            }
            .accessibilityElement(children: .ignore).accessibilityLabel(chart.spoken)
        }
        settings(card)
    }

    private func settings(_ card: AccountCard) -> some View {
        let own = desk.state.config.accounts.first { card.group.ids.contains($0.id) }
        let from = card.group.members.compactMap(\.from)
        return Rows {
            if !from.isEmpty, let seen = card.observedAt { Row(L("数据来自")) { Text(Format.join(Format.list(from), Format.ago(seen, now: desk.board.now))).font(.subheadline).foregroundStyle(.secondary).multilineTextAlignment(.trailing) } }
            if !card.plan.isEmpty { Row(L("套餐")) { Text(card.plan).foregroundStyle(.secondary) } }
            Row(L("快用完时提醒")) { toggle(card, \.muted).disabled(!desk.state.config.alerts) }
            Row(L("在概览里显示")) { toggle(card, \.hidden) }
            if let own, !desk.board.isSample {
                action(L("换一个 Key")) { desk.sheet = .key(own.provider, own) }
                action(L("改名")) { desk.sheet = .rename(own) }
                action(L("移除这个账户"), .red) { removing = own }
            }
        }
    }

    private func action(_ title: String, _ color: Color = .blue, _ act: @escaping () -> Void) -> some View {
        Button(action: act) { Text(title).foregroundStyle(color).frame(maxWidth: .infinity, minHeight: 52, alignment: .leading).padding(.horizontal, 18).contentShape(.rect) }
            .overlay(alignment: .top) { Rectangle().fill(Color.hairline).frame(height: 1).padding(.leading, 18).padding(.trailing, 16) }
    }

    private func toggle(_ card: AccountCard, _ set: WritableKeyPath<Config, Set<String>>) -> some View {
        let ids = card.group.ids
        return Toggle("", isOn: Binding { desk.state.config[keyPath: set].isDisjoint(with: ids) } set: { on in
            desk.configure { config in if on { config[keyPath: set].subtract(ids) } else { config[keyPath: set].formUnion(ids) } }
        })
        .labelsHidden().disabled(desk.board.isSample)
    }
}

/// 最先卡住你的那个额度，和“盯到重置”。
private struct MainQuota: View {
    let card: AccountCard
    let main: Quota
    @Environment(Desk.self) private var desk

    var body: some View {
        Panel {
            HStack(spacing: 22) {
                Gauge(card: card, size: 92, width: 6)
                VStack(alignment: .leading, spacing: 0) {
                    Text(Format.capital(main.kind.quota)).font(.subheadline).foregroundStyle(.secondary)
                    Text(main.leftText).figures(44).foregroundStyle(main.mood == .old ? .secondary : .primary)
                    Text(main.detail).font(.subheadline).fontWeight(.medium).monospacedDigit().foregroundStyle(main.mood.textColor).fixedSize(horizontal: false, vertical: true)
                }
            }
            .accessibilityElement(children: .ignore).accessibilityLabel(main.spoken)
            if desk.watching == card.account {
                WideButton(title: L("不盯了"), symbol: "bell.slash", isMain: false) { desk.stopWatching() }.padding(.top, 16)
                caption(L("锁屏和灵动岛上正在倒计时"))
            } else if desk.canWatch(card), let end = main.resetsAt {
                WideButton(title: L("盯到重置"), symbol: "bell") { desk.watch(card) }.padding(.top, 16)
                caption(L("在锁屏和灵动岛上倒计时，\(Format.clock(end, now: desk.board.now, .resets))"))
            }
        }
    }

    private func caption(_ text: String) -> some View { Text(text).font(.footnote).foregroundStyle(.secondary).multilineTextAlignment(.center).frame(maxWidth: .infinity).padding(.top, 9) }
}
