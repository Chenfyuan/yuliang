import SwiftUI
import YuanqueCore

struct AddView: View {
    @Environment(Desk.self) private var desk

    var body: some View {
        let synced = desk.state.tracked.filter { $0.from != nil }
        List {
            Section {
                ForEach(synced) { item in
                    HStack(spacing: 14) {
                        Glyph(item.key.provider.glyph, size: 22).foregroundStyle(.blue).frame(width: 30)
                        label(item.key.title, item.from ?? "")
                        DoneMark()
                    }
                }
                Button { desk.sheet = .scan } label: {
                    HStack(spacing: 14) {
                        Icon("qrcode.viewfinder")
                        label(synced.isEmpty ? L("扫码连接电脑") : L("再连一台电脑"), L("扫电脑上圆缺里的二维码"))
                    }
                }
                .foregroundStyle(.primary)
            } header: { Text(L("从电脑同步")) } footer: { Text(L("电脑上加了哪些账户，这里就会出现哪些。")) }
            Section {
                ForEach(Provider.keyed, id: \.self) { provider in
                    let count = desk.state.config.accounts.count { $0.provider == provider }
                    HStack(spacing: 14) {
                        Glyph(provider.glyph, size: 22).foregroundStyle(.blue).frame(width: 30)
                        label(provider.name, count > 1 ? L("\(count) 个账户") : Format.capital(provider.offer))
                        Button(count > 0 ? L("再加一个") : L("填 Key")) { desk.sheet = .key(provider, nil) }.buttonStyle(.bordered).buttonBorderShape(.capsule).fixedSize().disabled(desk.board.isSample)
                    }
                }
            } header: { Text(L("填 Key 直接查")) } footer: { Text(L("Key 加密后存在这台设备上，只发给它自己的服务商。")) }
        }
        .navigationTitle(L("添加账户")).navigationBarTitleDisplayMode(.inline)
    }

    private func label(_ title: String, _ note: String) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title)
            if !note.isEmpty { Text(note).font(.subheadline).foregroundStyle(.secondary) }
        }
        .frame(maxWidth: .infinity, alignment: .leading).padding(.vertical, 2)
    }
}

struct WelcomeView: View {
    @Environment(Desk.self) private var desk
    @State private var adds = false

    var body: some View {
        VStack(spacing: 0) {
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    Logo(size: 72).padding(.top, 44).padding(.horizontal, 4)
                    Big(lines: [L("额度还能用多久，一眼看到")], detail: L("Claude Code 这类工具的额度记在电脑上，先把手机和电脑连起来。")).padding(.top, 26).padding(.bottom, 22)
                    Rows {
                        step(1, L("在电脑上装好圆缺"), L("Windows、Mac 和 Linux 都有"))
                        step(2, L("打开“设置”里的“同步到手机”"), L("屏幕上会出现一个二维码"))
                        step(3, L("用这台手机扫一下"), L("以后自动更新，不用再开电脑上的窗口"))
                    }
                }
                .padding(.horizontal, 16).padding(.bottom, 24)
            }
            VStack(spacing: 10) {
                WideButton(title: L("扫二维码"), symbol: "qrcode.viewfinder") { desk.sheet = .scan }
                WideButton(title: L("不连电脑，只查余额"), symbol: "key", isMain: false) { adds = true }
                Button(L("先用示例数据看看")) { desk.showSample(true) }.fontWeight(.semibold).padding(.vertical, 10)
            }
            .padding(.horizontal, 16).padding(.top, 10).padding(.bottom, 8)
        }
        .background(Color(uiColor: .systemGroupedBackground))
        .sheet(isPresented: $adds) { KeyPicker().environment(desk) }
    }

    private func step(_ number: Int, _ title: String, _ note: String) -> some View { Row(title: title, note: note) { StepNumber(number) } end: { EmptyView() } }
}

/// 不连电脑时，先选要查哪一家。
private struct KeyPicker: View {
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            List(Provider.keyed, id: \.self) { provider in
                NavigationLink {
                    KeyForm(provider, nil) { dismiss() }
                } label: {
                    HStack(spacing: 14) {
                        Glyph(provider.glyph, size: 22).foregroundStyle(.blue).frame(width: 30)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(provider.name)
                            Text(Format.capital(provider.offer)).font(.subheadline).foregroundStyle(.secondary)
                        }
                    }
                }
            }
            .navigationTitle(L("填 Key 直接查")).navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button(L("取消")) { dismiss() } } }
        }
    }
}
