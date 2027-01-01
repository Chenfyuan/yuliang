@preconcurrency import AVFoundation
import SwiftUI
import YuanqueCore

/// 填 Key 的表，弹出来用，也放在选服务的那一页后面用。
struct KeyForm: View {
    @State private var entry: KeyEntry
    private let done: () -> Void
    @Environment(Desk.self) private var desk

    init(_ provider: Provider, _ account: Account?, done: @escaping () -> Void) {
        _entry = State(initialValue: KeyEntry(provider, account, Desk.shared.store.state.config))
        self.done = done
    }

    var body: some View {
        Form {
            if entry.needsName { Section(L("名字")) { TextField(L("名字"), text: $entry.name, prompt: Text(L("比如“公司”"))).accessibilityLabel(L("名字")) } }
            if entry.asksRegion {
                Section(L("在哪边注册的")) { Picker("", selection: $entry.region) { ForEach(Region.allCases, id: \.self) { Text($0.label).tag($0) } }.pickerStyle(.segmented).labelsHidden() }
            }
            Section {
                SecureField(entry.label, text: $entry.key, prompt: Text(L("粘贴 Key"))).accessibilityLabel(entry.label).textInputAutocapitalization(.never).autocorrectionDisabled().onSubmit(submit)
            } header: { Text(entry.label) } footer: {
                VStack(alignment: .leading, spacing: 6) {
                    if let problem = entry.problem { Problem(text: problem) }
                    ForEach(entry.notes, id: \.self) { Text($0) }
                }
            }
        }
        .navigationTitle(entry.provider.name).navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .confirmationAction) {
                if entry.busy { ProgressView() } else { Button(entry.account == nil ? L("添加") : L("保存"), action: submit).disabled(entry.key.isEmpty) }
            }
        }
        .interactiveDismissDisabled(entry.busy)
    }

    private func submit() {
        Task {
            guard await entry.submit(desk.store) else { return }
            desk.askToNotify()
            done()
        }
    }
}

struct KeySheet: View {
    private let provider: Provider
    private let account: Account?
    @Environment(\.dismiss) private var dismiss

    init(_ provider: Provider, _ account: Account?) { (self.provider, self.account) = (provider, account) }

    var body: some View {
        NavigationStack { KeyForm(provider, account) { dismiss() }.toolbar { ToolbarItem(placement: .cancellationAction) { Button(L("取消")) { dismiss() } } } }
    }
}

private struct Problem: View {
    let text: String

    var body: some View { Label(text, systemImage: "exclamationmark.triangle").foregroundStyle(Color.caution) }
}

struct RenameSheet: View {
    let account: Account
    @Environment(Desk.self) private var desk
    @Environment(\.dismiss) private var dismiss
    @State private var name = ""
    @State private var problem: String?

    var body: some View {
        NavigationStack {
            Form {
                Section { TextField(L("名字"), text: $name, prompt: Text(L("比如“公司”"))).accessibilityLabel(L("名字")).onSubmit(save) } footer: {
                    VStack(alignment: .leading, spacing: 6) {
                        if let problem { Problem(text: problem) }
                        Text(L("别的电脑上也有这个账户的话，那边也要改成一样的名字，才会合在一起。"))
                    }
                }
            }
            .navigationTitle(L("改名")).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(L("取消")) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button(L("保存"), action: save) }
            }
        }
        .presentationDetents([.medium]).onAppear { name = account.name ?? "" }
    }

    private func save() {
        let clean = name.trimmingCharacters(in: .whitespacesAndNewlines)
        let others = desk.store.state.config.accounts.filter { $0.id != account.id }
        // 每个服务的第一个账户可以没有名字
        let canClear = !others.contains { $0.provider == account.provider && $0.name == nil }
        problem = clean.isEmpty && canClear ? nil : Account.problem(with: clean, for: account.provider, among: others)
        guard problem == nil else { return }
        desk.store.rename(account.id, clean)
        desk.path = desk.path.map { $0 == .account(account.key) ? .account(AccountKey(account.provider, clean.isEmpty ? nil : clean)) : $0 }
        dismiss()
    }
}

// MARK: 连电脑

/// 扫电脑上的二维码。
struct ScanSheet: View {
    @Environment(Desk.self) private var desk
    @Environment(\.dismiss) private var dismiss
    @State private var access: Access?
    @State private var problem: String?
    @State private var busy = false

    private enum Access { case ready, denied, missing }

    var body: some View {
        NavigationStack {
            VStack(spacing: 16) {
                ZStack {
                    RoundedRectangle(cornerRadius: 26).fill(Color.card)
                    switch access {
                    case .ready: Camera(isOn: !busy) { found($0) }.clipShape(.rect(cornerRadius: 26)).accessibilityLabel(L("相机"))
                    case .denied: message("camera", L("圆缺不能用相机")) { Button(L("打开设置")) { UIApplication.shared.open(URL(string: UIApplication.openSettingsURLString)!) } }
                    case .missing: message("camera", L("这台设备没有相机，手动输入也一样")) { EmptyView() }
                    case nil: EmptyView()
                    }
                    if busy { ProgressView(L("正在连接")).padding(20).background(.regularMaterial, in: .rect(cornerRadius: 16)) }
                }
                .aspectRatio(1, contentMode: .fit)
                if let problem { Problem(text: problem).font(.subheadline) }
                Text(L("在电脑上打开圆缺，点“设置 > 同步到手机”，扫那里的码。")).font(.callout).foregroundStyle(.secondary).multilineTextAlignment(.center)
                Spacer(minLength: 0)
                Button(L("手动输入")) { desk.sheet = .type }.buttonStyle(.bordered).buttonBorderShape(.capsule).controlSize(.large)
            }
            .padding(16).background(Color(uiColor: .systemGroupedBackground))
            .navigationTitle(L("扫码连接电脑")).navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button(L("取消")) { dismiss() } } }
        }
        .task {
            guard AVCaptureDevice.default(for: .video) != nil else { return access = .missing }
            access = await AVCaptureDevice.requestAccess(for: .video) ? .ready : .denied
        }
    }

    private func message(_ symbol: String, _ text: String, @ViewBuilder _ button: () -> some View) -> some View {
        VStack(spacing: 12) {
            Image(systemName: symbol).font(.largeTitle).foregroundStyle(.secondary)
            Text(text).multilineTextAlignment(.center)
            button()
        }
        .padding(24)
    }

    private func found(_ text: String) {
        guard !busy else { return }
        guard let link = PairLink(text) else { return problem = L("这不是圆缺的配对码") }
        busy = true
        Task {
            problem = await desk.pair(link)
            busy = false
            if problem == nil { dismiss() }
        }
    }
}

/// 没有相机，或者码在别的屏幕上：手填地址和配对码。
struct TypeSheet: View {
    @Environment(Desk.self) private var desk
    @Environment(\.dismiss) private var dismiss
    @State private var address = ""
    @State private var code = ""
    @State private var problem: String?
    @State private var busy = false

    var body: some View {
        NavigationStack {
            Form {
                Section(L("地址")) { TextField(L("地址"), text: $address, prompt: Text("http://192.168.1.5:8787")).accessibilityLabel(L("地址")).keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled() }
                Section {
                    TextField(L("配对码"), text: $code, prompt: Text("K7QMR2XW9D")).accessibilityLabel(L("配对码")).monospaced().textInputAutocapitalization(.characters).autocorrectionDisabled().onSubmit(submit)
                } header: { Text(L("配对码")) } footer: {
                    VStack(alignment: .leading, spacing: 6) {
                        if let problem { Problem(text: problem) }
                        Text(L("地址和配对码都写在电脑上那个二维码的下面。自己搭了后端的，运行 yuanque-server pair phone 也会打印一个。"))
                    }
                }
            }
            .navigationTitle(L("手动输入")).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(L("取消")) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { if busy { ProgressView() } else { Button(L("连接"), action: submit).disabled(address.isEmpty || code.isEmpty) } }
            }
        }
    }

    private func submit() {
        switch PairLink.typed(address: address, code: code) {
        case let .failure(error): problem = error.message
        case let .success(link):
            busy = true
            Task {
                problem = await desk.pair(link)
                busy = false
                if problem == nil { dismiss() }
            }
        }
    }
}

/// 从别的 App 或网页点过来的配对链接，问清楚再连。
struct ConfirmSheet: View {
    let link: PairLink
    @Environment(Desk.self) private var desk
    @Environment(\.dismiss) private var dismiss
    @State private var problem: String?
    @State private var busy = false

    var body: some View {
        VStack(spacing: 14) {
            Logo(size: 56).padding(.top, 28)
            Text(link.name.isEmpty ? L("连接这台电脑？") : L("连接“\(link.name)”？")).font(.title2).fontWeight(.bold).multilineTextAlignment(.center)
            Text(link.addresses.map(\.absoluteString).joined(separator: "\n")).font(.footnote).foregroundStyle(.secondary).multilineTextAlignment(.center)
            Text(L("只连你自己的电脑。连上后，它报来的额度会显示在这里。")).font(.callout).foregroundStyle(.secondary).multilineTextAlignment(.center)
            if let problem { Problem(text: problem).font(.subheadline) }
            Spacer(minLength: 0)
            WideButton(title: busy ? L("正在连接") : L("连接"), symbol: "link") {
                busy = true
                Task {
                    problem = await desk.pair(link)
                    busy = false
                    if problem == nil { dismiss() }
                }
            }
            .disabled(busy)
            Button(L("取消")) { dismiss() }.padding(.vertical, 6)
        }
        .padding(20).presentationDetents([.medium])
    }
}

/// 相机画面，认出二维码就报上来。
private struct Camera: UIViewRepresentable {
    let isOn: Bool
    let found: (String) -> Void

    func makeCoordinator() -> Scanner { Scanner() }

    func makeUIView(context: Context) -> Screen {
        let view = Screen()
        view.backgroundColor = .black
        (view.video.session, view.video.videoGravity) = (context.coordinator.session, .resizeAspectFill)
        context.coordinator.start()
        return view
    }

    func updateUIView(_ view: Screen, context: Context) { context.coordinator.found = isOn ? found : { _ in } }

    static func dismantleUIView(_ view: Screen, coordinator: Scanner) { coordinator.stop() }

    final class Screen: UIView {
        override class var layerClass: AnyClass { AVCaptureVideoPreviewLayer.self }
        var video: AVCaptureVideoPreviewLayer { layer as! AVCaptureVideoPreviewLayer }
    }

    final class Scanner: NSObject, AVCaptureMetadataOutputObjectsDelegate {
        let session = AVCaptureSession()
        var found: (String) -> Void = { _ in }
        private var last: (text: String, at: Date)?
        private let queue = DispatchQueue(label: "camera")

        func start() {
            guard let device = AVCaptureDevice.default(for: .video), let input = try? AVCaptureDeviceInput(device: device), session.canAddInput(input) else { return }
            session.addInput(input)
            let output = AVCaptureMetadataOutput()
            guard session.canAddOutput(output) else { return }
            session.addOutput(output)
            output.setMetadataObjectsDelegate(self, queue: .main)
            output.metadataObjectTypes = [.qr]
            queue.async { [session] in session.startRunning() }
        }

        func stop() { queue.async { [session] in session.stopRunning() } }

        nonisolated func metadataOutput(_ output: AVCaptureMetadataOutput, didOutput objects: [AVMetadataObject], from connection: AVCaptureConnection) {
            guard let text = (objects.first as? AVMetadataMachineReadableCodeObject)?.stringValue else { return }
            MainActor.assumeIsolated {
                // 对着同一个码不动，一秒会报几十次
                if let last, last.text == text, Date.now.timeIntervalSince(last.at) < 3 { return }
                last = (text, .now)
                found(text)
            }
        }
    }
}
