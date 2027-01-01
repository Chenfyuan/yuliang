import Foundation
import YuanqueCore

extension TrendView {
    /// 用量页上的走势：有 5 小时额度的几个账户放在一起看。
    static func fiveHour(_ state: AppState, _ board: Board) -> (title: String, lines: [Line], ticks: [Tick])? {
        let from = board.now - 12 * .hour
        let lines = board.tools.filter { $0.quotas.contains { $0.kind == .fiveHour } }.enumerated().compactMap { place, card -> Line? in
            let points = Trend.points(state.readings.filter { card.group.ids.contains($0.account) && $0.window == .fiveHour }, from: from, now: board.now)
            return points.count > 2 ? Line(id: place, name: card.account.shortTitle, points: points, color: .series(place)) : nil
        }
        guard !lines.isEmpty else { return nil }
        return (L("\(Format.capital(WindowKind.fiveHour.quota))，过去 12 小时"), lines, Trend.ticks(from: from, now: board.now))
    }
}

extension Trend.Chart {
    var line: TrendView.Line { TrendView.Line(id: 0, name: "", points: points, color: .blue) }
}

/// 用量页上的三个数。
struct UsageFacts {
    struct Fact: Identifiable {
        let title: String
        let value: String
        let note: String
        var id: String { title }
    }

    let report: UsageReport
    let facts: [Fact]

    init(_ state: AppState, _ spends: [Spend], _ range: UsageRange, now: Date) {
        report = UsageReport(spends, state.names, range, now: now)
        let ranOut = RanOutSummary(state.ranOutOnce, range, since: state.since, now: now)
        let busy = report.busiest
        facts = [
            Fact(title: range.span, value: L("\(Format.tokens(report.total)) token"), note: range == .today ? L("到现在为止") : L("平均每天 \(Format.tokens(report.dailyAverage))")),
            Fact(title: L("用完过"), value: L("\(ranOut.count) 次"), note: ranOut.note),
            Fact(title: L("最忙的时候"), value: busy?.text ?? L("还看不出来"),
                 note: busy.map { range == .today ? L("今天\(UsageReport.tenths($0.share))的用量") : L("一天里\(UsageReport.tenths($0.share))的用量") } ?? L("用起来以后就有了")),
        ]
    }

    var chartTitle: String { report.range == .today ? L("每小时用了多少") : L("每天用了多少") }
    var emptyText: String { report.range == .today ? L("今天还没用") : L("这段时间没有用量") }
}
