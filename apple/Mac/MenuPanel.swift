import SwiftUI
import YuanqueCore

/// 菜单栏上的圆环，旁边写还能用多久。
struct MenuBarLabel: View {
    let board: Board
    let withTime: Bool

    var body: some View {
        let focus = board.focus
        Image(nsImage: Self.ring(focus?.main?.left))
            .accessibilityLabel(board.headline.title)
        if withTime, let text = board.menuBarText { Text(text).monospacedDigit() }
    }

    /// 菜单栏的图标要用模板图，系统才会按壁纸深浅换颜色。
    static func ring(_ left: Double?) -> NSImage {
        let image = NSImage(size: NSSize(width: 16, height: 16), flipped: false) { rect in
            let width = 2.2, box = rect.insetBy(dx: 1.6, dy: 1.6)
            let center = NSPoint(x: box.midX, y: box.midY), radius = box.width / 2
            let track = NSBezierPath(ovalIn: box)
            track.lineWidth = width * 0.55
            NSColor.black.withAlphaComponent(0.4).setStroke()
            track.stroke()
            if let left, left > 0 {
                let arc = NSBezierPath()
                arc.appendArc(withCenter: center, radius: radius, startAngle: 90, endAngle: 90 - 360 * min(left, 99.99) / 100, clockwise: true)
                (arc.lineWidth, arc.lineCapStyle) = (width, .round)
                NSColor.black.setStroke()
                arc.stroke()
            }
            return true
        }
        image.isTemplate = true
        return image
    }
}

/// 点开菜单栏看到的面板。
struct MenuPanel: View {
    @Environment(Desk.self) private var desk
    @Environment(\.openWindow) private var openWindow
    @Environment(\.openSettings) private var openSettings

    var body: some View {
        let board = desk.board
        VStack(alignment: .leading, spacing: 0) {
            VStack(alignment: .leading, spacing: 3) {
                Text(board.headline.title).font(.title2).fontWeight(.semibold).fixedSize(horizontal: false, vertical: true)
                Text(board.headline.detail).font(.callout).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true)
            }
            .padding(.horizontal, 16).padding(.top, 16).padding(.bottom, 14)
            if board.tools.count > 5 {
                ScrollView { tools(board) }.frame(height: 5 * 68)
            } else { tools(board) }
            if !board.balances.isEmpty { balances(board) }
            footer
        }
        .frame(width: 360)
    }

    private func tools(_ board: Board) -> some View {
        VStack(spacing: 0) {
            ForEach(board.tools) { card in
                Divider()
                Button { show(.account(card.account)) } label: { MenuRow(card: card) }.buttonStyle(HoverStyle())
            }
        }
    }

    private func balances(_ board: Board) -> some View {
        VStack(spacing: 0) {
            Divider()
            LazyVGrid(columns: [GridItem(.flexible(), alignment: .leading), GridItem(.flexible(), alignment: .leading)], alignment: .leading, spacing: 8) {
                ForEach(board.balances) { card in
                    HStack(spacing: 8) {
                        Text(card.account.shortTitle).foregroundStyle(.secondary).lineLimit(1).truncationMode(.middle)
                        Text(card.hasData ? card.money : "—").fontWeight(.semibold).monospacedDigit().fixedSize()
                    }
                }
            }
            .font(.callout).padding(.horizontal, 16).padding(.vertical, 12)
        }
    }

    private var footer: some View {
        HStack(spacing: 16) {
            Button(L("打开圆缺")) { show(desk.page ?? .overview) }.foregroundStyle(.blue)
            Spacer()
            Button(L("刷新"), systemImage: "arrow.clockwise") { desk.engine.refresh() }.help(L("刷新"))
            Menu {
                Button(L("设置…")) {
                    NSApp.setActivationPolicy(.regular)
                    openSettings()
                    NSApp.activate()
                }
                Divider()
                Button(L("退出圆缺")) { NSApp.terminate(nil) }
            } label: { Label(L("设置"), systemImage: "slider.horizontal.2.square") }
                .menuStyle(.button).menuIndicator(.hidden).fixedSize().help(L("设置"))
        }
        .labelStyle(.iconOnly).buttonStyle(.plain)
        .padding(.horizontal, 16).frame(height: 42).background(Color.primary.opacity(0.05))
        .overlay(alignment: .top) { Divider() }
    }

    private func show(_ page: Desk.Page) {
        desk.page = page
        // 点了以后面板要收起来
        NSApp.keyWindow?.close()
        openWindow.bringMain()
    }
}

private struct HoverStyle: ButtonStyle {
    private struct Hovering: View {
        let configuration: Configuration
        @State private var hovered = false

        var body: some View {
            configuration.label.background(Color.primary.opacity(configuration.isPressed ? 0.1 : hovered ? 0.05 : 0)).onHover { hovered = $0 }
        }
    }

    func makeBody(configuration: Configuration) -> some View { Hovering(configuration: configuration) }
}

private struct MenuRow: View {
    let card: AccountCard

    var body: some View {
        HStack(spacing: 14) {
            Gauge(card: card, size: 36)
            VStack(alignment: .leading, spacing: 2) {
                Text(card.title).font(.headline).lineLimit(1).truncationMode(.middle)
                Text(card.line).font(.callout).foregroundStyle(.secondary).lineLimit(1)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            if let main = card.main {
                VStack(alignment: .trailing, spacing: 1) {
                    Text(main.leftText).figures(20).foregroundStyle(main.mood == .old ? .secondary : .primary)
                    if main.mood != .old { Text(main.hint).font(.callout).monospacedDigit().foregroundStyle(main.mood.textColor) }
                }
                .fixedSize()
            }
        }
        .padding(.horizontal, 16).frame(height: 67).contentShape(.rect)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Format.join([card.title] + card.quotas.map(\.spoken)))
    }
}
