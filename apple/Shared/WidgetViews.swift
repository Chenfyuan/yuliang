import SwiftUI
import YuanqueCore

/// 小组件上的主角：还能用多久。撑得住就说撑到什么时候，用完了就说还要等多久。
struct WidgetWords: Equatable {
    let lead: String
    let big: String
    let note: String
    /// note 要不要上色。
    let isUrgent: Bool

    init?(_ card: AccountCard?, _ board: Board) {
        guard let card, let main = card.main else { return nil }
        let now = board.now
        if card.unreadable {
            self.init(L("暂时读不到"), main.leftText, card.updated, false)
        } else if let end = main.runsOutAt, end > now {
            let next = card.account == board.headline.tool ? board.overview.advice.switchTo : nil
            self.init(L("还能用"), Format.duration(end.timeIntervalSince(now)), next.map { L("到点换 \($0.shortTitle)") } ?? main.hint, true)
        } else if main.left <= 0, let back = main.resetsAt, back > now {
            self.init(L("用完了，还要等"), Format.duration(back.timeIntervalSince(now)), board.overview.advice.switchTo.map { L("先用 \($0.shortTitle)") } ?? "", true)
        } else {
            self.init(Format.capital(main.kind.quota), L("剩 \(Format.percent(main.left))%"), main.hint, false)
        }
    }

    private init(_ lead: String, _ big: String, _ note: String, _ isUrgent: Bool) { (self.lead, self.big, self.note, self.isUrgent) = (lead, big, Format.capital(note), isUrgent) }
}

enum WidgetSize { case small, medium, large }

/// 小组件哪些时刻要重画。倒计时走到分钟，头一个小时排密一点，往后每一刻钟一次；存下来的读数够用几个钟头。
enum WidgetTimes {
    static let steps: [TimeInterval] = {
        let soon: [TimeInterval] = (0 ..< 60).map { TimeInterval($0) * 60 }
        let later: [TimeInterval] = (4 ..< 24).map { TimeInterval($0) * 900 }
        return soon + later
    }()
}

struct QuotaWidgetView: View {
    let board: Board
    /// 小号可以选定看哪个账户。
    var account: AccountKey?
    let size: WidgetSize

    var body: some View {
        if board.isEmpty {
            VStack(alignment: .leading, spacing: 6) {
                Ring(width: 3).frame(width: 26, height: 26)
                Spacer(minLength: 0)
                Text(L("还没有额度数据")).font(.headline)
                Text(L("打开圆缺看看")).font(.caption).foregroundStyle(.secondary)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        } else {
            switch size {
            case .medium: MediumWidget(board: board)
            case .large: LargeWidget(board: board)
            case .small: SmallWidget(board: board, card: account.flatMap { board[$0] } ?? board.focus ?? board.balances.first)
            }
        }
    }
}

private struct SmallWidget: View {
    let board: Board
    let card: AccountCard?

    var body: some View {
        if let card {
            VStack(alignment: .leading, spacing: 0) {
                HStack(spacing: 8) {
                    if card.isPrepaid { Glyph(card.account.provider.glyph, size: 20) } else { Ring(left: card.main?.left, color: card.mood.color, width: 2.8).frame(width: 20, height: 20) }
                    Text(card.account.shortTitle).font(.subheadline).fontWeight(.semibold).lineLimit(1).truncationMode(.middle)
                }
                Spacer(minLength: 4)
                if let words = WidgetWords(card, board) {
                    Text(words.lead).font(.subheadline).foregroundStyle(.secondary)
                    Text(words.big).figures(24).minimumScaleFactor(0.7).lineLimit(1)
                    Text(words.note).font(.subheadline).fontWeight(words.isUrgent ? .medium : .regular).foregroundStyle(words.isUrgent ? card.mood.textColor : .secondary).lineLimit(2).minimumScaleFactor(0.8)
                } else {
                    Text(Format.capital(L("余额"))).font(.subheadline).foregroundStyle(.secondary)
                    Text(card.money).figures(24).minimumScaleFactor(0.6).lineLimit(1)
                    Text(card.updated).font(.caption).foregroundStyle(.secondary)
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .accessibilityElement(children: .combine)
        }
    }
}

private struct MediumWidget: View {
    let board: Board

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if board.headline.lines.count == 2 {
                Text(board.headline.lines[0]).font(.subheadline).foregroundStyle(.secondary).lineLimit(1)
                Text(board.headline.lines[1]).figures(22).lineLimit(1).minimumScaleFactor(0.7)
            } else {
                Text(board.headline.title).figures(20).lineLimit(1).minimumScaleFactor(0.7)
                Text(board.headline.detail).font(.caption).foregroundStyle(.secondary).lineLimit(1)
            }
            Spacer(minLength: 4)
            if board.ahead.lanes.isEmpty { Text(board.headline.detail).font(.subheadline).foregroundStyle(.secondary) }
            else { AheadView(ahead: board.ahead, nameWidth: 82, row: board.ahead.lanes.count > 2 ? 19 : 22, font: .caption, hasHead: true, most: 3) }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
    }
}

private struct LargeWidget: View {
    let board: Board

    var body: some View {
        let rows = Array(board.tools.prefix(4))
        VStack(alignment: .leading, spacing: 0) {
            Text(board.headline.title).font(.headline).lineLimit(1).minimumScaleFactor(0.75)
            Text(board.headline.detail).font(.caption).foregroundStyle(.secondary).lineLimit(2).padding(.top, 1)
            ForEach(rows) { card in
                Spacer(minLength: 4)
                HStack(spacing: 12) {
                    Gauge(card: card, size: 34)
                    VStack(alignment: .leading, spacing: 1) {
                        Text(card.account.shortTitle).font(.subheadline).fontWeight(.semibold).lineLimit(1).truncationMode(.middle)
                        Text(card.line).font(.caption).foregroundStyle(.secondary).lineLimit(1)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    if let main = card.main {
                        VStack(alignment: .trailing, spacing: 0) {
                            Text(main.leftText).figures(19).foregroundStyle(main.mood == .old ? .secondary : .primary)
                            if main.mood != .old { Text(main.hint).font(.caption).monospacedDigit().foregroundStyle(main.mood.textColor) }
                        }
                        .fixedSize()
                    }
                }
            }
            if !board.balances.isEmpty {
                Spacer(minLength: 6)
                HStack(spacing: 6) {
                    ForEach(board.balances.prefix(rows.isEmpty ? 6 : 2)) { card in
                        Text(card.account.shortTitle).foregroundStyle(.secondary).lineLimit(1)
                        Text(card.money).fontWeight(.semibold).monospacedDigit().fixedSize().padding(.trailing, 12)
                    }
                }
                .font(.caption)
            }
            if rows.count < 3 { Spacer(minLength: 0) }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
    }
}
