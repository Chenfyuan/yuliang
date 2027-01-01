import SwiftUI
import YuanqueCore

struct SettingsView: View {
    @Environment(Desk.self) private var desk

    private func bind<T>(_ path: WritableKeyPath<Config, T>) -> Binding<T> { Binding { desk.store.state.config[keyPath: path] } set: { value in desk.configure { $0[keyPath: path] = value } } }

    var body: some View {
        List {
            if desk.board.isSample { Section { Button(L("退出示例")) { desk.showSample(false) } } footer: { Text(L("数字都是编的，只用来看看圆缺的样子。")) } }
            Section(L("提醒")) {
                Toggle(isOn: bind(\.alerts)) { Line(symbol: "bell", title: L("快用完时提醒"), note: L("还剩约 1 小时、剩 5% 和用完时各一次")) }
                Toggle(isOn: bind(\.back)) { Line(symbol: "arrow.clockwise", title: L("额度回来时"), note: L("只在用完过之后说一声")) }
            }
            Section(L("外观")) {
                Picker(selection: bind(\.look)) { ForEach(Look.allCases, id: \.self) { Text($0.label).tag($0) } } label: { Line(symbol: "circle.lefthalf.filled", title: L("主题")) }
                Picker(selection: bind(\.language)) {
                    Text(L("跟随系统")).tag(Language?.none)
                    ForEach(Language.allCases, id: \.self) { Text($0.label).tag(Language?.some($0)) }
                } label: { Line(symbol: "globe", title: L("语言")) }
                NavigationLink(value: Desk.Page.widgets) { Line(symbol: "square.grid.2x2", title: L("小组件")) }
            }
            Section(L("电脑和后端")) {
                ForEach(desk.store.state.config.ends) { end in
                    NavigationLink(value: Desk.Page.end(end.id)) { Line(symbol: end.os == "server" ? "cloud" : "laptopcomputer", title: end.name.isEmpty ? L("你自己的后端") : end.name, note: status(end)) }
                }
                Button { desk.sheet = .scan } label: { Line(symbol: "qrcode.viewfinder", title: desk.store.state.config.ends.isEmpty ? L("扫码连接电脑") : L("再连一台电脑")) }.foregroundStyle(.primary)
            }
            Section(L("关于")) {
                Link(destination: URL(string: "https://github.com/Chenfyuan/yuliang")!) {
                    HStack(spacing: 14) {
                        Logo(size: 34).frame(width: 30)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(L("圆缺")).foregroundStyle(.primary)
                            Text(Format.join(Bundle.main.version, L("免费开源"))).font(.subheadline).foregroundStyle(.secondary)
                        }
                    }
                }
            }
        }
        .navigationTitle(L("设置"))
    }

    private func status(_ end: End) -> String {
        let status = desk.store.ends[end.id]
        let system = DeviceInfo(name: "", os: end.os).system
        return Format.join(end.name.isEmpty ? "" : system, status?.problem ?? status?.okAt.map { Format.ago($0, now: desk.board.now) } ?? L("正在同步"))
    }

    /// 图标、标题和小字说明。
    private struct Line: View {
        let symbol: String
        let title: String
        var note = ""

        var body: some View {
            HStack(spacing: 14) {
                Icon(symbol)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title)
                    if !note.isEmpty { Text(note).font(.subheadline).foregroundStyle(.secondary) }
                }
            }
            .padding(.vertical, 2)
        }
    }
}

/// 连着的一台电脑或者后端。
struct EndView: View {
    let id: String
    @Environment(Desk.self) private var desk
    @Environment(\.dismiss) private var dismiss
    @State private var asks = false

    var body: some View {
        let end = desk.store.state.config.ends.first { $0.id == id }, status = desk.store.ends[id]
        List {
            if let end {
                Section {
                    LabeledContent(L("地址")) { Text(end.addresses.first?.absoluteString ?? "").textSelection(.enabled) }
                    LabeledContent(L("上次同步")) { Text(status?.okAt.map { Format.past($0, now: desk.board.now) } ?? L("还没有")) }
                } footer: { if let problem = status?.problem { Text(problem).foregroundStyle(Color.caution) } }
                Section { Button(L("断开"), role: .destructive) { asks = true } } footer: { Text(L("断开后，从它同步来的账户就不再显示。想再看，重新配对就行。")) }
            }
        }
        .navigationTitle(end.map { $0.name.isEmpty ? L("你自己的后端") : $0.name } ?? "").navigationBarTitleDisplayMode(.inline)
        .confirmationDialog(L("断开“\(end?.name ?? "")”？"), isPresented: $asks, titleVisibility: .visible) {
            Button(L("断开"), role: .destructive) {
                dismiss()
                desk.store.disconnect(id)
            }
        }
    }
}

/// 小组件长什么样，怎么放到桌面上。
struct WidgetsPage: View {
    @Environment(Desk.self) private var desk

    var body: some View {
        Page {
            Rows {
                ForEach(Array([L("长按桌面空白处，点左上角的“编辑”，再点“添加小组件”"), L("搜“圆缺”，选一个大小"), L("小号的长按后可以选看哪个账户")].enumerated()), id: \.offset) { i, step in
                    Row(title: step) { StepNumber(i + 1) } end: { EmptyView() }
                }
            }
            HStack(spacing: 12) { preview(.small); preview(.small, desk.board.tools.dropFirst().first?.account ?? desk.board.balances.first?.account) }
            preview(.medium)
            preview(.large)
            Text(L("锁屏上也能放：长按锁屏，点“自定”，再点时间下面那一块。")).font(.footnote).foregroundStyle(.secondary).padding(.horizontal, 16)
        }
        .navigationTitle(L("小组件")).navigationBarTitleDisplayMode(.inline)
    }

    private func preview(_ size: WidgetSize, _ account: AccountKey? = nil) -> some View {
        QuotaWidgetView(board: desk.board.isEmpty ? Board(Sample.state(.now, onPhone: true), now: .now, onPhone: true) : desk.board, account: account, size: size).padding(16)
            .frame(maxWidth: .infinity).frame(height: size == .large ? 354 : 164)
            .background(Color.card, in: .rect(cornerRadius: 24)).clipped()
    }
}

struct StepNumber: View {
    private let number: Int
    init(_ number: Int) { self.number = number }

    var body: some View { Text("\(number)").font(.callout).fontWeight(.semibold).foregroundStyle(.blue).frame(width: 34, height: 34).background(Color.blue.opacity(0.14), in: .circle).frame(width: 38) }
}
