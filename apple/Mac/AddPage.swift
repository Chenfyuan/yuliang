import SwiftUI
import YuanqueCore
import YuanqueHost

/// 支持哪些服务，哪些已经加了，没加的差哪一步，还能不能再加一个。
struct AddPage: View {
    @Environment(Desk.self) private var desk

    var body: some View {
        PageView(title: L("添加账户")) {
            if let account = desk.engine.signingIn { waiting(account).padding(.bottom, 4) }
            Heading(L("装在这台电脑上的")).padding(.top, -14)
            Rows {
                ForEach(Provider.local, id: \.self) { provider in
                    LocalRow(provider: provider)
                    if provider.allowsMany, isReady(provider) {
                        Row("person.badge.plus", L("再登录一个 \(provider.name) 账号"), L("比如公司的和自己的，分开显示。登录由官方程序完成")) {
                            Button(L("登录")) { desk.sheet = .join(provider) }.disabled(desk.engine.signingIn != nil)
                        }
                    }
                }
            }
            Heading(L("填 Key 就能查"))
            Rows {
                ForEach(Provider.keyed, id: \.self) { provider in
                    let count = desk.store.state.config.accounts.count { $0.provider == provider }
                    Row(provider, provider.name, count > 1 ? L("\(count) 个账户") : Format.capital(provider.offer)) {
                        HStack(spacing: 12) {
                            if count > 0 { DoneMark() }
                            Button(count > 0 ? L("再加一个") : L("填 Key")) { desk.sheet = .key(provider, nil) }
                        }
                    }
                }
            }
            Text(L("Key 加密后存在这台设备上，只发给它自己的服务商。")).font(.callout).foregroundStyle(.secondary).padding(.top, 10)
        }
        .buttonBorderShape(.capsule)
    }

    /// 平时用的那个装好了，才谈得上再登录一个。
    private func isReady(_ provider: Provider) -> Bool { desk.engine.installed[provider] == true && desk.store.state.config.accounts.contains { $0.provider == provider } }

    private func waiting(_ account: Account) -> some View {
        NoticeBar(title: L("等你登录“\(account.name ?? "")”"), text: L("在刚打开的窗口和浏览器里登录完，这里会自动加上。10 分钟内没登录就算了，不会留下什么。"), symbol: "person.crop.circle.badge.clock", button: L("取消")) {
            desk.engine.cancelSignIn()
        }
    }
}

extension Provider {
    /// 能查到什么。
    var offer: String {
        switch self {
        case .miniMax: L("套餐额度，填订阅 Key")
        case .moonshot: L("开放平台的余额")
        default: L("余额")
        }
    }
}

/// 一个官方程序：加了没有，读到没有，差哪一步。
private struct LocalRow: View {
    let provider: Provider
    @Environment(Desk.self) private var desk

    var body: some View {
        let account = desk.store.state.config.accounts.first { $0.provider == provider && $0.folder == nil }
        let source = desk.store.state.tracked.first { $0.id == account?.id && $0.from == nil }
        Row(provider, provider.name, note(source)) {
            if account == nil, desk.engine.installed[provider] == true {
                Button(L("添加")) { add() }
            } else if let source, source.asked, source.trouble == nil {
                DoneMark()
            } else if let fix = source?.fix {
                Button(fix.button) { desk.sheet = .fix(fix) }
            }
        }
    }

    private func note(_ source: Tracked?) -> String {
        guard let source else { return desk.engine.installed[provider] == true ? L("在这台电脑上用过就能读") : L("这台电脑上没找到。装好并登录后会自动出现") }
        if !source.asked { return L("正在查第一次") }
        if source.trouble == .notInstalled, source.problem == nil { return L("这台电脑上没找到。装好并登录后会自动出现") }
        if source.trouble != nil { return source.sentence }
        return source.plan.map { L("你的 \($0) 套餐") } ?? L("已经读到额度")
    }

    private func add() {
        do { try desk.store.add(Account(provider)) } catch { desk.failure = error.localizedDescription }
        desk.engine.arrange()
    }
}
