import CoreImage.CIFilterBuiltins
import SwiftUI
import YuanqueCore

struct SettingsView: View {
    @Environment(Desk.self) private var desk

    var body: some View {
        @Bindable var desk = desk
        TabView(selection: $desk.settingsTab) {
            GeneralTab().tabItem { Label(L("通用"), systemImage: "gearshape") }.tag(Desk.SettingsTab.general)
            SyncTab().tabItem { Label(L("同步"), systemImage: "arrow.triangle.2.circlepath") }.tag(Desk.SettingsTab.sync)
            AboutTab().tabItem { Label(L("关于"), systemImage: "info.circle") }.tag(Desk.SettingsTab.about)
        }
        .frame(width: 560)
    }
}

private struct GeneralTab: View {
    @Environment(Desk.self) private var desk

    private func bind<T>(_ path: WritableKeyPath<Config, T>) -> Binding<T> { Binding { desk.store.state.config[keyPath: path] } set: { value in desk.configure { $0[keyPath: path] = value } } }

    var body: some View {
        Form {
            Section(L("外观和行为")) {
                Picker(L("主题"), selection: bind(\.look)) { ForEach(Look.allCases, id: \.self) { Text($0.label).tag($0) } }
                Picker(L("语言"), selection: bind(\.language)) {
                    Text(L("跟随系统")).tag(Language?.none)
                    ForEach(Language.allCases, id: \.self) { Text($0.label).tag(Language?.some($0)) }
                }
                Toggle(isOn: Binding { desk.opensAtLogin } set: { desk.opensAtLogin = $0 }) {
                    Text(L("开机启动"))
                    Text(L("登录后只在菜单栏里，不弹窗口"))
                }
            }
            Section(L("提醒")) {
                Toggle(isOn: bind(\.alerts)) {
                    Text(L("快用完时提醒"))
                    Text(L("还剩约 1 小时、剩 5% 和用完时各一次"))
                }
                Toggle(isOn: bind(\.back)) {
                    Text(L("额度回来时"))
                    Text(L("只在用完过之后说一声"))
                }
            }
            Section(L("菜单栏")) { Toggle(L("在圆环旁边显示剩余时间"), isOn: bind(\.menuBarTime)) }
        }
        .formStyle(.grouped).fixedSize(horizontal: false, vertical: true)
    }
}

/// 电脑把额度推到用户自己的后端，手机从那里拿。
private struct SyncTab: View {
    @Environment(Desk.self) private var desk
    @State private var address = ""
    @State private var code = ""
    @State private var problem: String?
    @State private var busy = false
    @State private var link: PairLink?

    var body: some View {
        Form {
            if let end = desk.store.state.config.ends.first { connected(end) } else { connect }
        }
        .formStyle(.grouped).fixedSize(horizontal: false, vertical: true)
        .sheet(item: Binding { link.map(Code.init) } set: { link = $0?.link }) { PairSheet(link: $0.link) }
    }

    private struct Code: Identifiable {
        let link: PairLink
        var id: String { link.code }
    }

    private func connected(_ end: End) -> some View {
        let status = desk.store.ends[end.id]
        return Section(L("自己的后端")) {
            LabeledContent(end.name.isEmpty ? L("你自己的后端") : end.name) {
                Text(status?.problem ?? status?.okAt.map { L("已同步，\(Format.ago($0, now: desk.board.now))") } ?? L("正在同步")).foregroundStyle(status?.problem == nil ? AnyShapeStyle(.secondary) : AnyShapeStyle(Color.caution))
            }
            LabeledContent(L("地址")) { Text(end.addresses.first?.absoluteString ?? "").textSelection(.enabled) }
            LabeledContent(L("同步到手机")) {
                Button(L("显示二维码")) {
                    Task { do { link = try await desk.store.invite(end.id) } catch { desk.failure = Http.explain(error) } }
                }
            }
            Button(L("断开"), role: .destructive) { desk.store.disconnect(end.id) }
        }
    }

    private var connect: some View {
        Section {
            TextField(L("地址"), text: $address, prompt: Text("https://quota.example.com"))
            TextField(L("配对码"), text: $code, prompt: Text("K7QMR2XW9D")).monospaced()
            HStack {
                if let problem { Label(problem, systemImage: "exclamationmark.triangle").foregroundStyle(Color.caution).fixedSize(horizontal: false, vertical: true) }
                Spacer()
                if busy { ProgressView().controlSize(.small) }
                Button(L("连接"), action: save).disabled(address.isEmpty || code.isEmpty || busy)
            }
        } header: { Text(L("自己的后端")) } footer: {
            Text(L("可选。在你自己搭的后端上运行 yuanque-server pair computer，把它打印的配对码填在这里，手机和其他电脑就能看到同一份额度。只传数字、时间、套餐名和你起的名字，不传 Key 和对话。")).fixedSize(horizontal: false, vertical: true)
        }
    }

    private func save() {
        switch PairLink.typed(address: address, code: code) {
        case let .failure(error): problem = error.message
        case let .success(link):
            busy = true
            Task {
                problem = await desk.store.pair(link, name: desk.store.device?.name ?? "Mac", os: "mac")
                busy = false
                if problem == nil { (address, code) = ("", "") }
            }
        }
    }
}

private struct PairSheet: View {
    let link: PairLink
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        VStack(spacing: 12) {
            Text(L("用手机上的圆缺扫这个码")).font(.title3).fontWeight(.semibold)
            if let image = Self.code(link.text) { Image(nsImage: image).interpolation(.none).resizable().frame(width: 200, height: 200).padding(12).background(.white, in: .rect(cornerRadius: 12)).accessibilityLabel(L("二维码")) }
            Text(link.code).font(.title2.monospaced()).textSelection(.enabled)
            Text(L("10 分钟内有效，只能用一次")).foregroundStyle(.secondary)
            Button(L("好")) { dismiss() }.keyboardShortcut(.defaultAction).controlSize(.large)
        }
        .padding(24)
    }

    private static func code(_ text: String) -> NSImage? {
        let filter = CIFilter.qrCodeGenerator()
        (filter.message, filter.correctionLevel) = (Data(text.utf8), "M")
        guard let output = filter.outputImage else { return nil }
        let picture = NSCIImageRep(ciImage: output), image = NSImage(size: picture.size)
        image.addRepresentation(picture)
        return image
    }
}

private struct AboutTab: View {
    var body: some View {
        VStack(spacing: 10) {
            Logo(size: 72)
            Text(L("圆缺")).font(.title).fontWeight(.semibold)
            Text(L("额度还能用多久，一眼看到"))
            Text(Format.join(Bundle.main.version, L("免费开源"))).foregroundStyle(.secondary).monospacedDigit()
            Link(L("查看源代码"), destination: URL(string: "https://github.com/Chenfyuan/yuliang")!).buttonStyle(.bordered).buttonBorderShape(.capsule).padding(.top, 6)
        }
        .frame(maxWidth: .infinity).padding(.vertical, 32)
    }
}
