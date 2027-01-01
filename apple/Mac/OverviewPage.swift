import SwiftUI
import YuanqueCore

struct OverviewPage: View {
    @Environment(Desk.self) private var desk

    var body: some View {
        let board = desk.board
        PageView(title: L("概览")) {
            Text(board.headline.title).font(.system(size: 28, weight: .semibold)).accessibilityAddTraits(.isHeader)
            Text(board.headline.detail).font(.title3).foregroundStyle(.secondary).padding(.top, 2).padding(.bottom, 18)
            VStack(spacing: 12) {
                if board.isSample {
                    NoticeBar(title: L("这是示例数据"), text: L("数字都是编的，只用来看看圆缺的样子。"), symbol: "info.circle.fill", button: L("退出示例")) { desk.showSample(false) }
                }
                ForEach(board.notices) { notice in
                    NoticeBar(title: notice.title, text: notice.text, button: notice.button) {
                        if let fix = notice.fix { desk.sheet = .fix(fix) } else { desk.engine.refresh() }
                    }
                }
                if board.isEmpty {
                    EmptyOverview()
                } else {
                    if !board.ahead.lanes.isEmpty { Panel { AheadView(ahead: board.ahead) }.fixedSize(horizontal: false, vertical: true) }
                    Pairs(items: Cell.all(board)) { cell in
                        switch cell {
                        case let .tool(card): ToolCard(card: card)
                        case let .money(cards): MoneyCard(cards: cards)
                        }
                    }
                }
            }
        }
    }

    /// 一格放一个有额度的账户，或者两个只有余额的。
    private enum Cell: Identifiable {
        case tool(AccountCard), money([AccountCard])

        var id: String {
            switch self {
            case let .tool(card): card.title
            case let .money(cards): "money-" + cards.map(\.title).joined()
            }
        }

        static func all(_ board: Board) -> [Cell] {
            board.tools.map(Cell.tool) + stride(from: 0, to: board.balances.count, by: 2).map { .money(Array(board.balances[$0 ..< min($0 + 2, board.balances.count)])) }
        }
    }
}

private struct EmptyOverview: View {
    @Environment(Desk.self) private var desk

    var body: some View {
        let waiting = desk.board.accounts.filter { !$0.hasData }
        VStack(alignment: .leading, spacing: 12) {
            if !waiting.isEmpty {
                Rows {
                    ForEach(waiting) { card in
                        Row(card.account.provider, card.title, card.note) { if let fix = card.fix { Button(fix.button) { desk.sheet = .fix(fix) }.buttonStyle(.borderedProminent).buttonBorderShape(.capsule) } }
                    }
                }
            }
            HStack {
                Button(L("添加账户")) { desk.page = .add }.buttonStyle(.borderedProminent)
                Button(L("先用示例数据看看")) { desk.showSample(true) }
            }
            .controlSize(.large).buttonBorderShape(.capsule)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

struct PlanTag: View {
    let text: String

    var body: some View {
        if !text.isEmpty { Text(text).font(.caption).foregroundStyle(.secondary).padding(.horizontal, 7).padding(.vertical, 2).background(Color.primary.opacity(0.07), in: .rect(cornerRadius: 5)).fixedSize() }
    }
}

private struct CardHead<End: View>: View {
    let card: AccountCard
    @ViewBuilder let end: End

    var body: some View {
        HStack(spacing: 12) {
            Gauge(card: card)
            VStack(alignment: .leading, spacing: 1) {
                Text(card.title).fontWeight(.semibold).lineLimit(1).truncationMode(.middle)
                Text(card.smallPrint).font(.callout).foregroundStyle(.secondary).lineLimit(1)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            end
        }
    }
}

struct ToolCard: View {
    let card: AccountCard
    @Environment(Desk.self) private var desk

    var body: some View {
        Button { desk.page = .account(card.account) } label: {
            Panel {
                VStack(alignment: .leading, spacing: 0) {
                    CardHead(card: card) { PlanTag(text: card.plan) }
                    if let main = card.main { figures(main) } else { Text(card.note).foregroundStyle(.secondary).padding(.top, 16) }
                }
            }
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .ignore).accessibilityAddTraits(.isButton)
        .accessibilityLabel(Format.join([card.title, card.smallPrint] + card.quotas.map(\.spoken)))
    }

    @ViewBuilder private func figures(_ main: Quota) -> some View {
        // 英文一行放不下时，什么时候重置写到下一行
        ViewThatFits(in: .horizontal) {
            HStack(alignment: .firstTextBaseline, spacing: 10) { number(main); Spacer(minLength: 8); hint(main) }
            VStack(alignment: .leading, spacing: 0) { HStack(alignment: .firstTextBaseline, spacing: 10) { number(main) }; hint(main) }
        }
        .padding(.top, 14)
        LevelLine(left: main.left, color: main.mood.color).padding(.top, 8)
        VStack(spacing: 6) {
            ForEach(card.others) { quota in
                HStack(spacing: 10) {
                    Text(Format.capital(quota.kind.label)).foregroundStyle(.secondary)
                    Text(quota.leftText).fontWeight(.semibold).monospacedDigit()
                    LevelLine(left: quota.left, color: quota.mood.color, height: 2.5).frame(minWidth: 30)
                    Text(quota.hint).foregroundStyle(quota.mood.textColor).monospacedDigit().fixedSize()
                }
            }
            if card.others.isEmpty { Text(card.amount.isEmpty ? " " : card.amount).foregroundStyle(.secondary).monospacedDigit().frame(maxWidth: .infinity, alignment: .leading) }
        }
        .font(.callout).padding(.top, 12)
    }

    private func number(_ main: Quota) -> some View {
        Group {
            Text(main.leftText).figures(36).foregroundStyle(main.mood == .old ? .secondary : .primary)
            Text(Format.capital(main.kind.quota)).font(.title3).foregroundStyle(.secondary)
        }
        .fixedSize()
    }

    private func hint(_ main: Quota) -> some View {
        Text(main.hint).fontWeight(main.mood == .normal || main.mood == .old ? .regular : .semibold).monospacedDigit().foregroundStyle(main.mood.textColor).fixedSize()
    }
}

struct MoneyCard: View {
    let cards: [AccountCard]
    @Environment(Desk.self) private var desk

    var body: some View {
        Panel {
            VStack(spacing: 0) {
                ForEach(Array(cards.enumerated()), id: \.element.id) { i, card in
                    if i > 0 {
                        Spacer(minLength: 14)
                        Divider()
                        Spacer(minLength: 14)
                    }
                    Button { desk.page = .account(card.account) } label: {
                        CardHead(card: card) { Text(card.hasData ? card.money : "—").figures(20).fixedSize() }.contentShape(.rect)
                    }
                    .buttonStyle(.plain)
                }
                if cards.count == 1 { Spacer(minLength: 0) }
            }
        }
    }
}
