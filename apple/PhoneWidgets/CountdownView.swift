import ActivityKit
import SwiftUI
import WidgetKit
import YuanqueCore

/// 锁屏和灵动岛上的倒计时。到了预计用完的时候，系统会把它标成旧的，那以后只说离重置还有多久。
struct CountdownWidget: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: Countdown.self) { context in
            LockCountdown(now: Moment(context)).padding(16).activityBackgroundTint(nil)
        } dynamicIsland: { context in
            let now = Moment(context)
            return DynamicIsland {
                DynamicIslandExpandedRegion(.leading) { now.gauge(40).padding(.leading, 4) }
                DynamicIslandExpandedRegion(.trailing) { now.side.padding(.trailing, 4) }
                DynamicIslandExpandedRegion(.center) { now.main }
                DynamicIslandExpandedRegion(.bottom) { VStack(spacing: 4) { now.bar; now.times }.padding(.top, 6) }
            } compactLeading: {
                now.gauge(22, 2.6).padding(.leading, 2)
            } compactTrailing: {
                now.clock.font(.caption).fontWeight(.semibold).foregroundStyle(now.color).frame(maxWidth: 52)
            } minimal: {
                now.gauge(22, 2.6)
            }
            .keylineTint(now.color)
        }
    }
}

private struct LockCountdown: View {
    let now: Moment

    var body: some View {
        VStack(spacing: 10) {
            HStack(spacing: 12) {
                now.gauge(40)
                now.main.frame(maxWidth: .infinity, alignment: .leading)
                now.side
            }
            VStack(spacing: 5) { now.bar; now.times }
        }
    }
}

/// 某一刻该写什么。
private struct Moment {
    let account: AccountKey
    let state: Countdown.ContentState
    /// 还在往“用完”数。过了那一刻就改成往“重置”数。
    let isCounting: Bool

    init(_ context: ActivityViewContext<Countdown>) {
        Language.choose(context.attributes.language)
        (account, state) = (context.attributes.account, context.state)
        isCounting = context.state.runsOutAt != nil && !context.isStale
    }

    var end: Date { isCounting ? state.runsOutAt ?? state.resetsAt : state.resetsAt }
    var color: Color { isCounting ? .caution : .blue }
    private var start: Date { min(state.from, end) }

    func gauge(_ size: CGFloat, _ width: CGFloat = 3) -> some View {
        Ring(left: state.left, color: color, width: width).overlay { if size > 30 { Glyph(account.provider.glyph, size: size * 0.42) } }.frame(width: size, height: size)
    }

    var clock: some View { Text(timerInterval: start ... end, countsDown: true).monospacedDigit().multilineTextAlignment(.trailing) }

    var main: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(isCounting ? L("\(account.shortTitle) 还能用") : L("\(account.shortTitle) 离重置还有")).font(.subheadline).foregroundStyle(.secondary).lineLimit(1).minimumScaleFactor(0.8)
            Text(timerInterval: start ... end, countsDown: true).figures(24).lineLimit(1)
        }
    }

    var side: some View {
        VStack(alignment: .trailing, spacing: 2) {
            Text("\(Format.percent(state.left))%").figures(17)
            if isCounting, let next = state.next { Text(L("到点换 \(next)")).font(.footnote).foregroundStyle(.secondary).lineLimit(1).minimumScaleFactor(0.8) }
        }
        .fixedSize(horizontal: false, vertical: true)
    }

    /// 从开始盯到重置。预计用完的地方有一道竖线。
    var bar: some View {
        ProgressView(timerInterval: state.from ... max(state.resetsAt, state.from), countsDown: false) { EmptyView() } currentValueLabel: { EmptyView() }
            .progressViewStyle(.linear).tint(color)
            .overlay {
                GeometryReader { box in
                    if let out = state.runsOutAt {
                        Capsule().fill(Color.caution).frame(width: 3, height: 12).position(x: box.size.width * share(out), y: box.size.height / 2)
                    }
                }
            }
    }

    var times: some View {
        HStack {
            if !state.runsOutText.isEmpty { Text(state.runsOutText).fontWeight(.semibold).foregroundStyle(Color.caution) }
            Spacer()
            Text(state.resetsText).foregroundStyle(.secondary)
        }
        .font(.caption).monospacedDigit()
    }

    private func share(_ at: Date) -> Double { min(max(at.timeIntervalSince(state.from) / max(state.resetsAt.timeIntervalSince(state.from), 1), 0), 1) }
}
