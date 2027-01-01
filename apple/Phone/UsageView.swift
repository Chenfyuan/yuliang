import SwiftUI
import YuanqueCore

struct UsageView: View {
    @Environment(Desk.self) private var desk

    var body: some View {
        @Bindable var desk = desk
        let now = desk.board.now
        let usage = UsageFacts(desk.state, desk.board.isSample ? Sample.usage(now) : desk.store.spends, desk.range, now: now)
        Page {
            Picker("", selection: $desk.range) { ForEach(UsageRange.allCases) { Text($0.label).tag($0) } }.pickerStyle(.segmented).labelsHidden()
            Panel {
                if usage.report.total > 0, let total = usage.facts.first {
                    Group {
                        Text(total.title).font(.subheadline).foregroundStyle(.secondary)
                        Text(total.value).figures(28).minimumScaleFactor(0.7).lineLimit(1)
                        Text(total.note).font(.subheadline).foregroundStyle(.secondary)
                    }
                    .accessibilityElement(children: .combine)
                    BarsView(report: usage.report, height: 128, hasScale: false).padding(.top, 14)
                    Legend(accounts: usage.report.accounts).padding(.top, 10)
                } else { Text(usage.emptyText).foregroundStyle(.secondary).frame(maxWidth: .infinity, minHeight: 150) }
            }
            if let trend = TrendView.fiveHour(desk.state, desk.board) {
                Panel {
                    Text(trend.title).font(.subheadline).fontWeight(.semibold).padding(.bottom, 12)
                    TrendView(lines: trend.lines, ticks: trend.ticks, height: 92)
                    if trend.lines.count > 1 { Names(lines: trend.lines).padding(.top, 10) }
                }
                .accessibilityElement(children: .ignore).accessibilityLabel(trend.title)
            }
            Rows { ForEach(usage.facts.dropFirst()) { fact in Row(fact.title) { Text(fact.value).foregroundStyle(.secondary).monospacedDigit() } } }
            Text(L("用量由电脑上的圆缺从 Claude Code 和 Codex 的日志算出来，连上电脑才有。重复读缓存的部分不算在内。")).font(.footnote).foregroundStyle(.secondary).padding(.horizontal, 16)
        }
        .navigationTitle(L("用量"))
    }
}

/// 几条线分别是谁，现在剩多少。
private struct Names: View {
    let lines: [TrendView.Line]

    var body: some View {
        HStack(spacing: 16) {
            ForEach(lines) { line in
                HStack(spacing: 6) {
                    RoundedRectangle(cornerRadius: 2).fill(line.color).frame(width: 10, height: 10)
                    Text(line.name).lineLimit(1).truncationMode(.middle)
                }
            }
        }
        .font(.caption).foregroundStyle(.secondary)
    }
}
