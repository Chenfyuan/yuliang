import SwiftUI
import YuanqueCore

struct HomeView: View {
    @Environment(Desk.self) private var desk

    var body: some View {
        let board = desk.board
        Page {
            Big(lines: board.headline.lines.isEmpty ? [board.headline.title] : board.headline.lines, detail: board.headline.detail).padding(.top, 8).padding(.bottom, 6)
            if board.isSample {
                NoticeBar(title: L("这是示例数据"), text: L("数字都是编的，只用来看看圆缺的样子。"), symbol: "info.circle", button: L("退出示例")) { desk.showSample(false) }
            }
            ForEach(board.notices) { notice in
                // Key 不对的，在手机上就能换；电脑上的毛病只能去电脑上办
                if let account = broken(notice.account) {
                    NoticeBar(title: notice.title, text: notice.text, button: L("换一个 Key")) { desk.sheet = .key(account.provider, account) }
                } else { NoticeBar(title: notice.title, text: notice.text) }
            }
            if board.notices.isEmpty, !board.ahead.lanes.isEmpty { Panel { AheadView(ahead: board.ahead, nameWidth: 92, row: 25, line: 4, font: .footnote) } }
            Rows {
                ForEach(board.tools + board.balances) { card in NavigationLink(value: Desk.Page.account(card.account)) { CardRow(card: card) }.buttonStyle(.plain) }
                ForEach(waiting) { card in NavigationLink(value: Desk.Page.account(card.account)) { Row(title: card.title, note: card.note, isQuiet: true) { Gauge(card: card, size: 38) } end: { EmptyView() } }.buttonStyle(.plain) }
                NavigationLink(value: Desk.Page.add) {
                    Row(title: L("添加账户")) { Image(systemName: "plus").font(.title3).foregroundStyle(.blue).frame(width: 38) } end: { EmptyView() }
                }
                .buttonStyle(.plain)
            }
        }
        .toolbar(.hidden, for: .navigationBar)
    }

    /// 添加了，还没有数字的。
    private var waiting: [AccountCard] { desk.board.accounts.filter { !$0.hasData && desk.state.shows($0.group) && !$0.isPrepaid } }

    private func broken(_ key: AccountKey?) -> Account? {
        guard let key, let bad = desk.board[key]?.trouble, bad.from == nil, bad.trouble == .badKey else { return nil }
        return desk.state.config.accounts.first { $0.id == bad.id }
    }
}

private struct CardRow: View {
    let card: AccountCard

    var body: some View {
        Row(title: card.title, note: card.hasData ? card.line : card.note, isQuiet: card.unreadable) {
            Gauge(card: card, size: 38, width: 3)
        } end: {
            if let main = card.main {
                VStack(alignment: .trailing, spacing: 0) {
                    Text(main.leftText).figures(22).foregroundStyle(card.unreadable ? .secondary : .primary)
                    if !card.unreadable { Text(main.hint).font(.footnote).monospacedDigit().foregroundStyle(main.mood.textColor) }
                }
                .fixedSize()
            } else if card.hasData { Text(card.money).figures(20).fixedSize() }
        }
        .accessibilityElement(children: .ignore).accessibilityAddTraits(.isButton)
        .accessibilityLabel(Format.join([card.title, card.main == nil ? Format.join(L("余额"), card.money) : ""] + card.quotas.map(\.spoken)))
    }
}
