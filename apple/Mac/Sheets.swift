import SwiftUI
import YuanqueCore
import YuanqueHost

/// 弹出来的小窗都是一个样子：标题、内容、右下角两个按钮。
private struct Dialog<Content: View>: View {
    let title: String
    let action: String
    var canAct = true
    var busy = false
    let act: () -> Void
    @ViewBuilder let content: Content
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text(title).font(.title3).fontWeight(.semibold)
            content
            HStack {
                if busy { ProgressView().controlSize(.small) }
                Spacer()
                Button(L("取消"), role: .cancel) { dismiss() }.keyboardShortcut(.cancelAction)
                Button(action, action: act).keyboardShortcut(.defaultAction).disabled(!canAct || busy)
            }
            .padding(.top, 4)
        }
        .padding(20).frame(width: 440)
    }
}

private struct Problem: View {
    let text: String?

    var body: some View { if let text { Label(text, systemImage: "exclamationmark.triangle").font(.callout).foregroundStyle(Color.caution).fixedSize(horizontal: false, vertical: true) } }
}

private struct Note: View {
    let text: String

    var body: some View { Text(text).font(.callout).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true) }
}

/// 打开终端之前，先说明会发生什么、运行的是哪一条命令。
struct FixSheet: View {
    let fix: Fix
    @Environment(Desk.self) private var desk
    @Environment(\.dismiss) private var dismiss
    @State private var copied = false

    var body: some View {
        Dialog(title: fix.title, action: L("打开并运行")) {
            do { try desk.engine.run(fix) } catch { desk.failure = error.localizedDescription }
            dismiss()
        } content: {
            Text(fix.explain).fixedSize(horizontal: false, vertical: true)
            HStack(alignment: .top) {
                Text(fix.command).font(.callout.monospaced()).textSelection(.enabled).fixedSize(horizontal: false, vertical: true).frame(maxWidth: .infinity, alignment: .leading)
                Button(copied ? L("已复制") : L("复制命令"), systemImage: copied ? "checkmark" : "doc.on.doc") {
                    NSPasteboard.general.clearContents()
                    NSPasteboard.general.setString(fix.command, forType: .string)
                    copied = true
                }
                .labelStyle(.iconOnly).buttonStyle(.borderless).help(L("复制命令"))
            }
            .padding(10).background(Color.primary.opacity(0.06), in: .rect(cornerRadius: 8))
        }
    }
}

/// 给账户起名字：再登录一个，或者改名。
struct NameSheet: View {
    let provider: Provider
    /// 不为空就是改名。
    let account: Account?
    @Environment(Desk.self) private var desk
    @Environment(\.dismiss) private var dismiss
    @State private var name = ""
    @State private var problem: String?
    @State private var folder: URL?
    @State private var busy = false

    private var others: [Account] { desk.store.state.config.accounts.filter { $0.id != account?.id } }
    /// 每个服务的第一个账户可以没有名字。
    private var canClear: Bool { account?.folder == nil && !others.contains { $0.provider == provider && $0.name == nil } }

    var body: some View {
        Dialog(title: account == nil ? L("再登录一个 \(provider.name) 账号") : L("改名"), action: account == nil ? L("下一步") : L("保存"), busy: busy, act: submit) {
            TextField(L("名字"), text: $name, prompt: Text(L("比如“公司”"))).textFieldStyle(.roundedBorder).labelsHidden().onSubmit(submit)
            Problem(text: problem)
            if account == nil {
                Note(text: folder == nil ? L("名字只有你自己看得到，用来和平时用的那个分开。接下来会打开“终端”，由官方的 \(provider.name) 让你登录。") : L("会直接读这个文件夹里登录过的账号，只读，不改里面的东西。"))
                HStack {
                    Button(folder == nil ? L("我已经分好文件夹了…") : folder!.lastPathComponent) { choose() }.buttonStyle(.link)
                    if folder != nil { Button(L("不用它"), systemImage: "xmark.circle.fill") { folder = nil }.labelStyle(.iconOnly).buttonStyle(.borderless) }
                }
            } else {
                Note(text: L("别的电脑上也有这个账户的话，那边也要改成一样的名字，才会合在一起。"))
            }
        }
        .onAppear { name = account?.name ?? "" }
    }

    private func choose() {
        let panel = NSOpenPanel()
        (panel.canChooseDirectories, panel.canChooseFiles, panel.showsHiddenFiles) = (true, false, true)
        panel.directoryURL = .homeDirectory
        if panel.runModal() == .OK { folder = panel.url }
    }

    private func submit() {
        let clean = name.trimmingCharacters(in: .whitespacesAndNewlines)
        problem = clean.isEmpty && account != nil && canClear ? nil : Account.problem(with: clean, for: provider, among: others)
        guard problem == nil else { return }
        if let account {
            desk.store.rename(account.id, clean)
            if desk.page == .account(account.key) { desk.page = .account(AccountKey(provider, clean)) }
            return dismiss()
        }
        busy = true
        Task {
            defer { busy = false }
            do {
                if let folder { try await desk.engine.use(folder, provider, name: clean) } else { try await desk.engine.signIn(provider, name: clean) }
                desk.page = .add
                dismiss()
            } catch { problem = error.localizedDescription }
        }
    }
}

/// 填 Key。先拿它问一次，问通了才存。
struct KeySheet: View {
    let provider: Provider
    let account: Account?
    @Environment(Desk.self) private var desk
    @Environment(\.dismiss) private var dismiss
    @State private var key = ""
    @State private var name = ""
    @State private var region = Region.china
    @State private var problem: String?
    @State private var busy = false

    /// 已经有一个了，再加的要起名字。
    private var others: [Account] { desk.store.state.config.accounts.filter { $0.provider == provider && $0.id != account?.id } }
    private var needsName: Bool { account == nil && !others.isEmpty }

    var body: some View {
        Dialog(title: provider.name, action: account == nil ? L("添加") : L("保存"), canAct: !key.isEmpty, busy: busy, act: submit) {
            if needsName { TextField(L("名字"), text: $name, prompt: Text(L("比如“公司”"))) }
            if provider.hasRegions, account == nil {
                Picker(L("在哪边注册的"), selection: $region) { ForEach(Region.allCases, id: \.self) { Text($0.label).tag($0) } }.pickerStyle(.segmented)
            }
            SecureField(provider == .miniMax ? L("订阅 Key") : "API Key", text: $key, prompt: Text(L("粘贴 Key"))).onSubmit(submit)
            Problem(text: problem)
            if provider == .miniMax { Note(text: L("要填套餐的订阅 Key，按量付费的普通 Key 查不到套餐额度。")) }
            if provider == .moonshot { Note(text: L("查的是开放平台的余额，不是 Kimi 会员的额度。")) }
            Note(text: L("Key 加密后存在这台设备上，只发给它自己的服务商。"))
        }
        .textFieldStyle(.roundedBorder)
    }

    private func submit() {
        let clean = name.trimmingCharacters(in: .whitespacesAndNewlines)
        if needsName, let wrong = Account.problem(with: clean, for: provider, among: others) { return problem = wrong }
        busy = true
        problem = nil
        Task {
            let wanted = account ?? Account(provider, name: needsName ? clean : nil, region: provider.hasRegions ? region : nil)
            problem = await desk.store.tryKey(wanted, key)
            busy = false
            if problem == nil { dismiss() }
        }
    }
}
