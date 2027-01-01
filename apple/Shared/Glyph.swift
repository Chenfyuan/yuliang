import SwiftUI
import YuanqueCore

/// 圆缺自己画的线条图标，都画在 16×16 的格子里。各家工具不用它们官方的标志。
struct Glyph: View {
    enum Kind { case prompt, code, checklist, route, coin, spark, pilot, wave, moon, stack }

    let kind: Kind
    let size: CGFloat

    init(_ kind: Kind, size: CGFloat = 16) { (self.kind, self.size) = (kind, size) }

    var body: some View {
        GlyphShape(kind: kind).stroke(style: StrokeStyle(lineWidth: 1.15 * size / 16, lineCap: .round, lineJoin: .round)).frame(width: size, height: size).accessibilityHidden(true)
    }
}

private struct GlyphShape: Shape {
    let kind: Glyph.Kind

    func path(in rect: CGRect) -> Path {
        var path = Path()
        func line(_ p: CGFloat..., close: Bool = false) {
            path.move(to: CGPoint(x: p[0], y: p[1]))
            for i in stride(from: 2, to: p.count, by: 2) { path.addLine(to: CGPoint(x: p[i], y: p[i + 1])) }
            if close { path.closeSubpath() }
        }
        func circle(_ x: CGFloat, _ y: CGFloat, _ r: CGFloat) { path.addEllipse(in: CGRect(x: x - r, y: y - r, width: 2 * r, height: 2 * r)) }
        func curve(_ x1: CGFloat, _ y1: CGFloat, _ x2: CGFloat, _ y2: CGFloat, _ x: CGFloat, _ y: CGFloat) { path.addCurve(to: CGPoint(x: x, y: y), control1: CGPoint(x: x1, y: y1), control2: CGPoint(x: x2, y: y2)) }
        switch kind {
        case .prompt:
            line(3.2, 4.4, 7, 8, 3.2, 11.6)
            line(8.6, 11.8, 13, 11.8)
        case .code:
            line(5.2, 4.2, 1.8, 8, 5.2, 11.8)
            line(10.8, 4.2, 14.2, 8, 10.8, 11.8)
            line(9, 3.4, 7, 12.6)
        case .checklist:
            line(2.6, 4.2, 3.6, 5.2, 5.4, 3)
            line(7.6, 4.2, 13.6, 4.2)
            line(2.6, 10.8, 3.6, 11.8, 5.4, 9.6)
            line(7.6, 10.8, 13.6, 10.8)
        case .route:
            circle(3.6, 8, 1.7)
            line(5.4, 8, 7.4, 8, 10, 4, 13.6, 4)
            line(7.4, 8, 10, 12, 13.6, 12)
        case .coin:
            circle(8, 8, 5.6)
            line(8, 5.2, 8, 10.8)
            line(5.2, 8, 10.8, 8)
        case .spark:
            // 四角星
            path.move(to: CGPoint(x: 8, y: 2))
            curve(8.5, 6, 10, 7.5, 14, 8)
            curve(10, 8.5, 8.5, 10, 8, 14)
            curve(7.5, 10, 6, 8.5, 2, 8)
            curve(6, 7.5, 7.5, 6, 8, 2)
        case .pilot:
            // 护目镜
            path.addRoundedRect(in: CGRect(x: 2, y: 5, width: 5.2, height: 5), cornerSize: CGSize(width: 2, height: 2))
            path.addRoundedRect(in: CGRect(x: 8.8, y: 5, width: 5.2, height: 5), cornerSize: CGSize(width: 2, height: 2))
            line(7.2, 7, 8.8, 7)
            line(5.4, 12.6, 10.6, 12.6)
        case .wave:
            line(2.4, 7, 2.4, 9)
            line(5.2, 4.4, 5.2, 11.6)
            line(8, 2.6, 8, 13.4)
            line(10.8, 5, 10.8, 11)
            line(13.6, 7, 13.6, 9)
        case .moon:
            path.move(to: CGPoint(x: 9.6, y: 2.4))
            curve(5.4, 4.8, 6.4, 11.4, 13.2, 10.8)
            curve(9.6, 15.6, 2.4, 12.8, 2.6, 7.6)
            curve(2.8, 4.4, 6.2, 1.8, 9.6, 2.4)
        case .stack:
            line(8, 2.4, 14, 5.4, 8, 8.4, 2, 5.4, close: true)
            line(2, 8.2, 8, 11.2, 14, 8.2)
            line(2, 11, 8, 14, 14, 11)
        }
        return path.applying(CGAffineTransform(scaleX: rect.width / 16, y: rect.height / 16))
    }
}

extension Provider {
    var glyph: Glyph.Kind {
        switch self {
        case .claudeCode: .prompt
        case .codex: .code
        case .grok: .spark
        case .copilot: .pilot
        case .kiro: .checklist
        case .miniMax: .wave
        case .moonshot: .moon
        case .siliconFlow: .stack
        case .openRouter: .route
        case .deepSeek: .coin
        }
    }

    /// 侧边栏里只有余额的那几个，图标上点颜色。
    var tint: Color {
        switch self {
        case .moonshot: .indigo
        case .siliconFlow: .purple
        case .openRouter: .teal
        case .deepSeek: .green
        default: .blue
        }
    }
}
