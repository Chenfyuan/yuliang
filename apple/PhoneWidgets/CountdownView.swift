import ActivityKit
import SwiftUI
import WidgetKit
import YuanqueCore

/// 锁屏和灵动岛上的倒计时。到了预计用完的时候，系统会把它标成旧的，那以后只说离重置还有多久。
struct CountdownWidget: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: Countdown.self) { context in
            LockCountdown(now: Moment(context)).padding(16)
        } dynamicIsland: { context in
            let now = Moment(context)
            return DynamicIsland {
                DynamicIslandExpandedRegion(.leading) { Dial(now: now, size: 40).padding(.leading, 4) }
                DynamicIslandExpandedRegion(.trailing) { Side(now: now).padding(.trailing, 4) }
                DynamicIslandExpandedRegion(.center) { Main(now: now) }
                DynamicIslandExpandedRegion(.bottom) { Track(now: now).padding(.top, 6) }
            } compactLeading: {
                Dial(now: now, size: 22).padding(.leading, 2)
            } compactTrailing: {
                Text(timerInterval: now.span, countsDown: true).monospacedDigit().multilineTextAlignment(.trailing)
                    .font(.caption).fontWeight(.semibold).foregroundStyle(now.color).frame(maxWidth: 52)
            } minimal: {
                Dial(now: now, size: 22)
            }
            .keylineTint(now.color)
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

    var color: Color { isCounting ? .caution : .blue }
    var span: ClosedRange<Date> {
        let end = isCounting ? state.runsOutAt ?? state.resetsAt : state.resetsAt
        return min(state.from, end) ... end
    }
}

private struct LockCountdown: View {
    let now: Moment

    var body: some View {
        VStack(spacing: 10) {
            HStack(spacing: 12) {
                Dial(now: now, size: 40)
                Main(now: now).frame(maxWidth: .infinity, alignment: .leading)
                Side(now: now)
            }
            Track(now: now)
        }
    }
}

private struct Dial: View {
    let now: Moment
    let size: CGFloat

    var body: some View {
        Ring(left: now.state.left, color: now.color, width: size > 30 ? 3 : 2.6).overlay { if size > 30 { Glyph(now.account.provider.glyph, size: size * 0.42) } }.frame(width: size, height: size)
    }
}

private struct Main: View {
    let now: Moment

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(now.isCounting ? L("\(now.account.shortTitle) 还能用") : L("\(now.account.shortTitle) 离重置还有")).font(.subheadline).foregroundStyle(.secondary).lineLimit(1).minimumScaleFactor(0.8)
            Text(timerInterval: now.span, countsDown: true).figures(24).lineLimit(1)
        }
    }
}

private struct Side: View {
    let now: Moment

    var body: some View {
        VStack(alignment: .trailing, spacing: 2) {
            Text("\(Format.percent(now.state.left))%").figures(17)
            if now.isCounting, let next = now.state.next { Text(L("到点换 \(next)")).font(.footnote).foregroundStyle(.secondary).lineLimit(1).minimumScaleFactor(0.8) }
        }
        .fixedSize(horizontal: false, vertical: true)
    }
}

/// 从开始盯到重置。预计用完的地方有一道竖线。
private struct Track: View {
    let now: Moment

    var body: some View {
        let state = now.state
        VStack(spacing: 5) {
            ProgressView(timerInterval: min(state.from, state.resetsAt) ... state.resetsAt, countsDown: false) { EmptyView() } currentValueLabel: { EmptyView() }
                .progressViewStyle(.linear).tint(now.color)
                .overlay {
                    GeometryReader { box in
                        if let out = state.runsOutAt {
                            Capsule().fill(Color.caution).frame(width: 3, height: 12).position(x: box.size.width * share(out), y: box.size.height / 2)
                        }
                    }
                }
            HStack {
                if !state.runsOutText.isEmpty { Text(state.runsOutText).fontWeight(.semibold).foregroundStyle(Color.caution) }
                Spacer()
                Text(state.resetsText).foregroundStyle(.secondary)
            }
            .font(.caption).monospacedDigit()
        }
    }

    private func share(_ at: Date) -> Double { min(max(at.timeIntervalSince(now.state.from) / max(now.state.resetsAt.timeIntervalSince(now.state.from), 1), 0), 1) }
}
