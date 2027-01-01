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

/// 手机怎么看到这台 Mac 的额度：同一个 Wi-Fi 里直接来读，或者经过用户自己的后端。
private struct SyncTab: View {
    @Environment(Desk.self) private var desk
    @State private var address = ""
    @State private var code = ""
    @State private var problem: String?
    @State private var busy = false
    @State private var link: PairLink?
    @State private var shows = false
    /// 刚打开开关，等开好了就把码拿出来。
    @State private var opening = false
    @State private var removing: PairedPhone?

    var body: some View {
        Form {
            if let end = desk.store.state.config.ends.first {
                remote(end)
                connected(end)
            } else {
                phones
                connect
            }
        }
        .formStyle(.grouped).fixedSize(horizontal: false, vertical: true)
        .sheet(item: Binding { link.map(Code.init) } set: { link = $0?.link }) { PairSheet(link: $0.link) }
        .onChange(of: desk.porter.port) { _, port in
            if opening, port != nil { (opening, shows) = (false, true) }
        }
        .sheet(isPresented: $shows) { LocalPairSheet().environment(desk) }
        .confirmationDialog(removing.map { L("断开“\($0.name)”？") } ?? "", isPresented: Binding { removing != nil } set: { if !$0 { removing = nil } }, presenting: removing) { phone in
            Button(L("断开"), role: .destructive) { desk.porter.door.remove(phone.id) }
        } message: { _ in Text(L("它马上就看不到新的额度了，想再看要重新扫码。")) }
    }

    private var phones: some View {
        let porter = desk.porter, door = porter.door, isOn = desk.store.state.config.sharing
        return Section {
            Toggle(isOn: Binding { isOn } set: { on in
                opening = on && door.phones.isEmpty
                desk.configure { $0.sharing = on }
            }) {
                Text(L("同步到手机"))
                Text(isOn ? L("这台电脑正在让局域网里配对过的手机读额度。") : L("打开后，连着同一个 Wi-Fi 的手机扫码就能看到这台电脑的额度"))
            }
            if let problem = porter.problem { Label(problem, systemImage: "exclamationmark.triangle").foregroundStyle(Color.caution) }
            if porter.port != nil {
                LabeledContent(door.phones.isEmpty ? L("还没有手机连上") : L("再连一部手机")) { Button(L("显示二维码")) { shows = true } }
                ForEach(door.phones) { phone in
                    LabeledContent {
                        Button(L("断开")) { removing = phone }
                    } label: {
                        Text(phone.name)
                        Text(phone.seenAt.map { L("上次来拿：\(Format.past($0, now: desk.board.now))") } ?? L("还没来过"))
                    }
                }
            }
        } footer: {
            if isOn { Text(L("系统问要不要让圆缺接受传入连接时，选允许，手机才连得上。这台 Mac 睡着的时候手机拿不到新数字。")).fixedSize(horizontal: false, vertical: true) }
        }
    }

    private struct Code: Identifiable {
        let link: PairLink
        var id: String { link.code }
    }

    /// 有自己的后端时手机直接连后端，这台 Mac 不用听，也就没有开关。
    private func remote(_ end: End) -> some View {
        Section {
            LabeledContent {
                Button(L("显示二维码")) {
                    Task { do { link = try await desk.store.invite(end.id) } catch { desk.failure = Http.explain(error) } }
                }
            } label: {
                Text(L("同步到手机"))
                Text(L("手机会连你自己的后端，不在家也能看。"))
            }
        }
    }

    private func connected(_ end: End) -> some View {
        let status = desk.store.ends[end.id]
        return Section(L("自己的后端")) {
            LabeledContent(end.name.isEmpty ? L("你自己的后端") : end.name) {
                Text(status?.problem ?? status?.okAt.map { L("已同步，\(Format.ago($0, now: desk.board.now))") } ?? L("正在同步")).foregroundStyle(status?.problem == nil ? AnyShapeStyle(.secondary) : AnyShapeStyle(Color.caution))
            }
            LabeledContent(L("地址")) { Text(end.addresses.first?.absoluteString ?? "").textSelection(.enabled) }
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

/// 手机直接来这台 Mac 拿时的二维码。扫上了自己收起来。
private struct LocalPairSheet: View {
    @Environment(Desk.self) private var desk
    @Environment(\.dismiss) private var dismiss
    @State private var before = 0

    var body: some View {
        let door = desk.porter.door
        VStack(spacing: 0) {
            if let link = desk.porter.link { PairSheet(link: link) { door.renew() } }
        }
        .onAppear {
            before = door.phones.count
            door.renew()
        }
        .onDisappear { door.forget() }
        .onChange(of: door.phones.count) { _, count in if count > before { dismiss() } }
    }
}

private struct PairSheet: View {
    let link: PairLink
    /// 能换码的才有。
    var renew: (() -> Void)?
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        VStack(spacing: 12) {
            Text(L("用手机上的圆缺扫这个码")).font(.title3).fontWeight(.semibold)
            if let image = Self.code(link.text) { Image(nsImage: image).interpolation(.none).resizable().frame(width: 200, height: 200).padding(12).background(.white, in: .rect(cornerRadius: 12)).accessibilityLabel(L("二维码")) }
            Text(L("10 分钟内有效，只能用一次")).foregroundStyle(.secondary)
            Grid(alignment: .leadingFirstTextBaseline, horizontalSpacing: 12, verticalSpacing: 6) {
                GridRow {
                    Text(L("地址")).foregroundStyle(.secondary)
                    Text(link.addresses.first?.absoluteString ?? "").textSelection(.enabled)
                }
                GridRow {
                    Text(L("配对码")).foregroundStyle(.secondary)
                    Text(link.code).monospaced().textSelection(.enabled)
                }
            }
            .padding(.top, 4)
            HStack {
                if let renew { Button(L("换一个码"), action: renew) }
                Button(L("好")) { dismiss() }.keyboardShortcut(.defaultAction)
            }
            .controlSize(.large).padding(.top, 6)
        }
        .padding(24).frame(minWidth: 320)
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
