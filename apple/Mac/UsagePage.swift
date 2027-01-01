import SwiftUI
import YuanqueCore

struct UsagePage: View {
    @Environment(Desk.self) private var desk

    var body: some View {
        @Bindable var desk = desk
        let now = desk.board.now
        let spends = desk.board.isSample ? Sample.usage(now) : desk.store.spends
        let usage = UsageFacts(desk.state, spends, desk.range, now: now)
        PageView(title: L("用量")) {
            Picker("", selection: $desk.range) { ForEach(UsageRange.allCases) { Text($0.label).tag($0) } }
                .pickerStyle(.segmented).labelsHidden().fixedSize().controlSize(.large).padding(.bottom, 14)
            VStack(spacing: 12) {
                HStack(spacing: 12) {
                    ForEach(usage.facts) { fact in
                        Panel {
                            VStack(alignment: .leading, spacing: 3) {
                                Text(fact.title).font(.callout).foregroundStyle(.secondary)
                                Text(fact.value).figures(20).lineLimit(1).minimumScaleFactor(0.8)
                                Text(fact.note).font(.callout).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true)
                            }
                        }
                        .accessibilityElement(children: .combine)
                    }
                }
                .fixedSize(horizontal: false, vertical: true)
                Panel {
                    VStack(alignment: .leading, spacing: 14) {
                        HStack {
                            Text(usage.chartTitle).fontWeight(.semibold)
                            Spacer()
                            if usage.report.total > 0 { Legend(accounts: usage.report.accounts) }
                        }
                        if usage.report.total > 0 { BarsView(report: usage.report) } else { Text(usage.emptyText).foregroundStyle(.secondary).frame(maxWidth: .infinity, minHeight: 110) }
                    }
                }
                if let trend = TrendView.fiveHour(desk.state, desk.board) {
                    Panel {
                        VStack(alignment: .leading, spacing: 14) {
                            Text(trend.title).fontWeight(.semibold)
                            TrendView(lines: trend.lines, ticks: trend.ticks, height: 92, labelled: true)
                        }
                    }
                    .accessibilityElement(children: .ignore).accessibilityLabel(trend.title)
                }
            }
            Text(L("用量从这台电脑上 Claude Code 和 Codex 的日志算出来，不上传。重复读缓存的部分不算在内。")).font(.callout).foregroundStyle(.secondary).padding(.top, 14)
        }
        .onAppear { desk.engine.countUsage() }
    }
}
