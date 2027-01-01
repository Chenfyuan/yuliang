import SwiftUI
import YuanqueCore

extension Color {
    /// 浅色和深色各一个。
    init(light: UInt32, dark: UInt32) {
        func part(_ hex: UInt32, _ shift: UInt32) -> CGFloat { CGFloat(hex >> shift & 0xFF) / 255 }
        #if os(macOS)
        self.init(nsColor: NSColor(name: nil) { look in
            let hex = look.bestMatch(from: [.aqua, .darkAqua]) == .darkAqua ? dark : light
            return NSColor(srgbRed: part(hex, 16), green: part(hex, 8), blue: part(hex, 0), alpha: 1)
        })
        #else
        self.init(uiColor: UIColor { look in
            let hex = look.userInterfaceStyle == .dark ? dark : light
            return UIColor(red: part(hex, 16), green: part(hex, 8), blue: part(hex, 0), alpha: 1)
        })
        #endif
    }

    #if os(macOS)
    static let caution = Color(light: 0xB05A00, dark: 0xFF9F0A)
    static let card = Color(light: 0xF6F6F8, dark: 0x29292C)
    static let cardRadius: CGFloat = 12
    #else
    static let caution = Color(light: 0xC06000, dark: 0xFF9F0A)
    static let card = Color(uiColor: .secondarySystemGroupedBackground)
    static let cardRadius: CGFloat = 26
    #endif
    /// 圆环和横条没满的那部分。
    static let track = Color.primary.opacity(0.17)
    static let hairline = Color.primary.opacity(0.09)
    static let noticeBack = Color(light: 0xFFF1D6, dark: 0x3A2D18)

    /// 图表里几个账户的颜色。蓝和橙色盲也分得开，后面几个只有账户很多时才用到。
    static let series = [Color(light: 0x257DE0, dark: 0x338CED), Color(light: 0xF47230, dark: 0xE76624), Color(light: 0x12A594, dark: 0x1DB5A3), Color(light: 0x8E4EC6, dark: 0xA66BDB), Color(light: 0xAD7F00, dark: 0xCFA11D)]
    static func series(_ place: Int) -> Color { series[place % series.count] }
}

extension Mood {
    var color: Color {
        switch self {
        case .normal: .blue
        case .caution: .caution
        case .critical: .red
        case .old: .secondary
        }
    }

    /// 平时的说明用灰字，只有快用完才上色。
    var textColor: Color { self == .normal || self == .old ? .secondary : color }
}

/// 细圆环：剩多少画多少。侧边栏、卡片、菜单栏和小组件用的是同一个。
struct Ring: View {
    /// 0 到 100，空的是只画底圈。
    var left: Double?
    var color: Color = .blue
    var width: CGFloat = 2.6

    var body: some View {
        ZStack {
            Circle().inset(by: width / 2).stroke(Color.track, lineWidth: width * 0.55)
            if let left {
                Circle().inset(by: width / 2).trim(from: 0, to: min(max(left / 100, 0), 1))
                    .stroke(color, style: StrokeStyle(lineWidth: width, lineCap: .round))
                    .rotationEffect(.degrees(-90))
            }
        }
        .accessibilityHidden(true)
    }
}

/// 圆环中间放工具的图标。
struct Gauge: View {
    let card: AccountCard
    var size: CGFloat = 32
    var width: CGFloat = 2.6

    var body: some View {
        Ring(left: card.main?.left, color: card.mood.color, width: width)
            .overlay { Glyph(card.account.provider.glyph, size: size * 0.42).foregroundStyle(card.mood == .old ? .secondary : .primary) }
            .frame(width: size, height: size)
    }
}

/// 一根细线，剩下的那段粗一点。
struct LevelLine: View {
    let left: Double
    var color: Color = .blue
    var height: CGFloat = 4

    var body: some View {
        GeometryReader { box in
            ZStack(alignment: .leading) {
                Rectangle().fill(Color.track).frame(height: 1)
                Capsule().fill(color).frame(width: left <= 0 ? 0 : max(height, box.size.width * min(left, 100) / 100), height: height)
            }
            .frame(maxHeight: .infinity)
        }
        .frame(height: height)
        .accessibilityHidden(true)
    }
}

/// 圆缺自己的图标：一个缺了一角的圆环。
struct Logo: View {
    var size: CGFloat
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        let ink = scheme == .dark ? Color(light: 0x16181B, dark: 0x16181B) : .white
        let w = size * 0.56 * 0.17
        ZStack {
            Circle().inset(by: w / 2).stroke(ink.opacity(0.28), lineWidth: w * 0.5)
            Circle().inset(by: w / 2).trim(from: 0, to: 255 / 360).stroke(ink, style: StrokeStyle(lineWidth: w, lineCap: .round)).rotationEffect(.degrees(-90))
        }
        .frame(width: size * 0.56, height: size * 0.56)
        .frame(width: size, height: size)
        .background(scheme == .dark ? .white : Color(light: 0x16181B, dark: 0x16181B), in: .rect(cornerRadius: size * 0.24, style: .continuous))
        .accessibilityHidden(true)
    }
}

extension View {
    /// 数字等宽，变的时候不左右晃。
    func figures(_ size: CGFloat, _ weight: Font.Weight = .semibold) -> some View { font(.system(size: size, weight: weight)).monospacedDigit() }
}

extension Tick {
    /// 刻度写在真实的位置上，两头不出界。
    func place(in width: CGFloat, _ own: CGFloat) -> CGFloat { min(max(width * at, own / 2), width - own / 2) }
}
