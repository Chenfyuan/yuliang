import SwiftUI
import YuanqueCore

/// 横轴上的一排时刻。“现在”一定写，别的量一量宽度，挨得太近的就不写。
struct TickRow: View {
    let ticks: [Tick]
    /// “现在”写在哪头：往后看的在最左，往前看的在最右。
    let nowFirst: Bool
    var nowColor: Color = .secondary
    var color: Color = .secondary

    var body: some View {
        Canvas { context, size in
            let y = size.height / 2
            let now = context.resolve(Text(L("现在")).foregroundStyle(nowColor)), own = now.measure(in: size).width
            context.draw(now, at: CGPoint(x: nowFirst ? 0 : size.width, y: y), anchor: nowFirst ? .leading : .trailing)
            var free = nowFirst ? own + 8 : 0
            let end = nowFirst ? size.width : size.width - own - 8
            for tick in ticks {
                let text = context.resolve(Text(tick.text).monospacedDigit().foregroundStyle(color)), half = text.measure(in: size).width / 2
                // 刻度写在真实的位置上，两头不出界
                let x = min(max(size.width * tick.at, half), size.width - half)
                guard x - half >= free, x + half <= end else { continue }
                context.draw(text, at: CGPoint(x: x, y: y))
                free = x + half + 8
            }
        }
        .accessibilityHidden(true)
    }
}

/// 接下来 6 小时：有得用的画实线，用完到重置之间是虚线。
struct AheadView: View {
    let ahead: Ahead
    var nameWidth: CGFloat = 92
    var row: CGFloat = 24
    var line: CGFloat = 3
    var font: Font = .callout
    var hasHead = true
    /// 最多画几个，小组件里放不下那么多。
    var most = Int.max

    var body: some View {
        let lanes = Array(ahead.lanes.prefix(most))
        HStack(alignment: .top, spacing: 12) {
            VStack(alignment: .leading, spacing: 0) {
                if hasHead { Text(L("接下来 6 小时")).foregroundStyle(.secondary).frame(height: 22).fixedSize() }
                ForEach(lanes) { lane in Text(lane.account.shortTitle).lineLimit(1).truncationMode(.middle).frame(height: row) }
            }
            .frame(width: nameWidth, alignment: .leading)
            VStack(spacing: 0) {
                if hasHead {
                    TickRow(ticks: ahead.ticks, nowFirst: true, color: .secondary.opacity(0.7))
                    .frame(height: 22)
                }
                Canvas { context, size in draw(lanes, &context, size) }.frame(height: row * CGFloat(lanes.count))
            }
        }
        .font(font)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(lanes.map(\.spoken).joined(separator: Language.current == .chinese ? "。" : ". "))
    }

    private func draw(_ lanes: [Lane], _ context: inout GraphicsContext, _ size: CGSize) {
        func rule(_ x: CGFloat, _ color: Color) { context.stroke(Path { $0.move(to: CGPoint(x: x, y: 0)); $0.addLine(to: CGPoint(x: x, y: size.height)) }, with: .color(color), lineWidth: 1) }
        for tick in ahead.ticks { rule(size.width * tick.at, .hairline) }
        rule(0.5, .secondary.opacity(0.6))
        for (i, lane) in lanes.enumerated() {
            let y = row * (CGFloat(i) + 0.5)
            for part in lane.stretches {
                let from = size.width * part.from, to = size.width * part.to
                var path = Path()
                if part.kind == .gone {
                    path.move(to: CGPoint(x: from + 3, y: y))
                    path.addLine(to: CGPoint(x: max(from + 3, to - 2), y: y))
                    context.stroke(path, with: .color(.secondary.opacity(0.6)), style: StrokeStyle(lineWidth: 1, dash: [2, 3]))
                } else {
                    // 圆头要留出半个线宽，不然两段会叠在一起
                    path.move(to: CGPoint(x: from + line / 2 + (from > 0 ? 1 : 0), y: y))
                    path.addLine(to: CGPoint(x: max(from + line / 2 + 0.5, to - line / 2), y: y))
                    context.stroke(path, with: .color(part.kind == .tight ? .caution : .blue), style: StrokeStyle(lineWidth: line, lineCap: .round))
                }
            }
        }
    }
}

/// 一条或几条走势线，横轴是时间，纵轴是剩多少。
struct TrendView: View {
    struct Line: Identifiable {
        let id: Int
        let name: String
        let points: [Trend.Point]
        let color: Color
    }

    let lines: [Line]
    let ticks: [Tick]
    var height: CGFloat = 118
    /// 几条线放在一起时，纵轴写上数字，线尾写上名字。
    var labelled = false

    var body: some View {
        VStack(spacing: 6) {
            HStack(spacing: 8) {
                if labelled { scale }
                plot.frame(height: height)
                if labelled { names }
            }
            HStack(spacing: 8) {
                if labelled { Color.clear.frame(width: 38, height: 1) }
                TickRow(ticks: ticks, nowFirst: false)
                .frame(height: 16)
                if labelled { Color.clear.frame(width: nameWidth, height: 1) }
            }
            .font(.caption).monospacedDigit().foregroundStyle(.secondary)
        }
    }

    private let nameWidth: CGFloat = 130

    private var scale: some View {
        VStack(alignment: .leading) {
            Text("100%").offset(y: -2)
            Spacer()
            Text("50%")
            Spacer()
            Text("0").offset(y: 2)
        }
        .font(.caption).foregroundStyle(.tertiary).frame(width: 38, height: height, alignment: .leading)
    }

    /// 两个名字挨得太近时错开。
    private var names: some View {
        let sorted = lines.filter { !$0.points.isEmpty }.sorted { $0.points.last!.left > $1.points.last!.left }
        var at: [CGFloat] = []
        for line in sorted { at.append(max(height * (1 - line.points.last!.left / 100), (at.last ?? -20) + 16)) }
        let over = max(0, (at.last ?? 0) - height)
        return ZStack(alignment: .topLeading) {
            ForEach(Array(sorted.enumerated()), id: \.element.id) { i, line in
                HStack(spacing: 5) {
                    Text(line.name).lineLimit(1).truncationMode(.middle)
                    Text("\(Format.percent(line.points.last!.left))%").monospacedDigit().fixedSize()
                }
                .offset(y: at[i] - over - 8)
            }
        }
        .font(.caption).frame(width: nameWidth, height: height, alignment: .topLeading)
    }

    private var plot: some View {
        Canvas { context, size in
            let w = size.width - 5, top: CGFloat = 4, h = size.height - 8
            for i in 0 ... 2 {
                let y = top + h * CGFloat(i) / 2
                context.stroke(Path { $0.move(to: CGPoint(x: 0, y: y)); $0.addLine(to: CGPoint(x: size.width, y: y)) }, with: .color(.hairline), lineWidth: 1)
            }
            for line in lines.reversed() {
                let points = line.points.map { CGPoint(x: w * $0.x, y: top + h * (1 - $0.left / 100)) }
                guard let last = points.last else { continue }
                context.stroke(Path { $0.addLines(points) }, with: .color(line.color), style: StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round))
                context.fill(Path(ellipseIn: CGRect(x: last.x - 4, y: last.y - 4, width: 8, height: 8)), with: .color(line.color))
            }
        }
        .accessibilityHidden(true)
    }
}

/// 每天或每小时用了多少，几个账户叠在一根柱子上。
struct BarsView: View {
    let report: UsageReport
    var height: CGFloat = 118
    var hasScale = true
    @State private var pointed: Int?

    var body: some View {
        let scale = report.scale
        VStack(spacing: 6) {
            HStack(alignment: .top, spacing: 8) {
                if hasScale { axis(scale) }
                plot(scale).frame(height: height)
            }
            HStack(spacing: 8) {
                if hasScale { Color.clear.frame(width: 46, height: 1) }
                labels
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(report.bars.filter { $0.total > 0 }.map { "\($0.title) \(L("\(Format.tokens($0.total)) token"))" }.joined(separator: ", "))
    }

    private func axis(_ scale: (top: Int, step: Int)) -> some View {
        let steps = Array(stride(from: 0, through: scale.top, by: scale.step))
        return ZStack(alignment: .topLeading) {
            ForEach(steps, id: \.self) { n in Text(Format.tokens(n)).fixedSize().offset(y: height * (1 - CGFloat(n) / CGFloat(scale.top)) - 7) }
        }
        .font(.caption).monospacedDigit().foregroundStyle(.tertiary).frame(width: 46, height: height, alignment: .topLeading)
    }

    private func plot(_ scale: (top: Int, step: Int)) -> some View {
        GeometryReader { box in
            let slot = box.size.width / CGFloat(max(report.bars.count, 1))
            let width = min(24, max(3, slot * 0.58))
            ZStack(alignment: .topLeading) {
                ForEach(Array(stride(from: 0, through: scale.top, by: scale.step)), id: \.self) { n in
                    Rectangle().fill(Color.hairline).frame(height: 1).offset(y: height * (1 - CGFloat(n) / CGFloat(scale.top)) - 0.5)
                }
                ForEach(report.bars) { bar in
                    VStack(spacing: bar.parts.filter { $0 > 0 }.count > 1 ? 1.5 : 0) {
                        ForEach(Array(bar.parts.enumerated().filter { $0.element > 0 }.reversed()), id: \.offset) { place, tokens in
                            Rectangle().fill(Color.series(place)).frame(height: max(1, height * CGFloat(tokens) / CGFloat(scale.top) - 1))
                        }
                    }
                    .frame(width: width).clipShape(.rect(topLeadingRadius: min(4, width / 3), topTrailingRadius: min(4, width / 3)))
                    .opacity(pointed == nil || pointed == bar.id ? 1 : 0.45)
                    .frame(width: slot, height: height, alignment: .bottom)
                    .offset(x: slot * CGFloat(bar.id))
                }
                if let pointed, let bar = report.bars.first(where: { $0.id == pointed }), bar.total > 0 { tip(bar, slot, box.size.width) }
            }
            .contentShape(.rect)
            #if os(macOS)
            .onContinuousHover { phase in
                if case let .active(at) = phase { pointed = min(max(Int(at.x / slot), 0), report.bars.count - 1) } else { pointed = nil }
            }
            #elseif os(iOS)
            .gesture(DragGesture(minimumDistance: 0).onChanged { pointed = min(max(Int($0.location.x / slot), 0), report.bars.count - 1) }.onEnded { _ in pointed = nil })
            #endif
        }
    }

    private func tip(_ bar: UsageReport.Bar, _ slot: CGFloat, _ width: CGFloat) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(bar.title).foregroundStyle(.secondary)
            ForEach(Array(bar.parts.enumerated().filter { $0.element > 0 }), id: \.offset) { place, tokens in
                HStack(spacing: 6) {
                    RoundedRectangle(cornerRadius: 2).fill(Color.series(place)).frame(width: 8, height: 8)
                    Text(report.accounts[place].shortTitle)
                    Text(Format.tokens(tokens)).fontWeight(.semibold).monospacedDigit()
                }
            }
        }
        .font(.caption).fixedSize().padding(8)
        .background(.regularMaterial, in: .rect(cornerRadius: 8)).overlay { RoundedRectangle(cornerRadius: 8).stroke(Color.hairline) }
        .alignmentGuide(.leading) { own in
            let middle = slot * (CGFloat(bar.id) + 0.5)
            return -min(max(middle - own.width / 2, 0), max(0, width - own.width))
        }
        .allowsHitTesting(false)
    }

    private var labels: some View {
        GeometryReader { box in
            let slot = box.size.width / CGFloat(max(report.bars.count, 1))
            ForEach(report.bars.filter { !$0.label.isEmpty }) { bar in
                let isLast = report.range != .today && bar.id == report.bars.count - 1
                Text(bar.label).foregroundStyle(isLast ? .primary : .secondary).fixedSize()
                    .position(x: min(max(slot * (CGFloat(bar.id) + 0.5), 14), box.size.width - 14), y: 8)
            }
        }
        .font(.caption).monospacedDigit().frame(height: 16)
    }
}

/// 图例里的一项。
struct Legend: View {
    let accounts: [AccountKey]

    var body: some View {
        HStack(spacing: 16) {
            ForEach(Array(accounts.enumerated()), id: \.element) { place, account in
                HStack(spacing: 6) {
                    RoundedRectangle(cornerRadius: 2).fill(Color.series(place)).frame(width: 10, height: 10)
                    Text(account.shortTitle).lineLimit(1)
                }
            }
        }
        .font(.caption).foregroundStyle(.secondary)
    }
}
