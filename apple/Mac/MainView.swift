import SwiftUI
import YuanqueCore

struct MainView: View {
    @Environment(Desk.self) private var desk

    var body: some View {
        @Bindable var desk = desk
        NavigationSplitView {
            Sidebar().navigationSplitViewColumnWidth(min: 200, ideal: 226, max: 300)
        } detail: {
            switch desk.page {
            case .usage: UsagePage()
            case .add: AddPage()
            case let .account(key): AccountPage(key: key).id(key)
            default: if desk.isNew { WelcomePage() } else { OverviewPage() }
            }
        }
        .frame(minWidth: 820, minHeight: 540)
        .sheet(item: $desk.sheet) { sheet in
            switch sheet {
            case let .fix(fix): FixSheet(fix: fix)
            case let .join(provider): NameSheet(provider: provider, account: nil)
            case let .rename(account): NameSheet(provider: account.provider, account: account)
            case let .key(provider, account): KeySheet(provider: provider, account: account)
            }
        }
        .alert(desk.failure ?? "", isPresented: Binding { desk.failure != nil } set: { if !$0 { desk.failure = nil } }) { Button(L("好")) {} }
        .onOpenURL { _ in desk.page = .overview }
    }
}

private struct Sidebar: View {
    @Environment(Desk.self) private var desk

    var body: some View {
        @Bindable var desk = desk
        List(selection: $desk.page) {
            Label(L("概览"), systemImage: "house").tag(Desk.Page.overview)
            Label(L("用量"), systemImage: "chart.xyaxis.line").tag(Desk.Page.usage)
            if !desk.board.accounts.isEmpty, !desk.isNew {
                Section(L("账户")) { ForEach(desk.board.accounts) { AccountItem(card: $0).tag(Desk.Page.account($0.account)) } }
            }
        }
        .safeAreaInset(edge: .bottom, spacing: 0) {
            Button { desk.page = .add } label: {
                Label { Text(L("添加账户")) } icon: { Image(systemName: "plus").foregroundStyle(.blue) }
                    .frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 8).frame(height: 30)
                    .background(desk.page == .add ? Color.primary.opacity(0.1) : .clear, in: .rect(cornerRadius: 7)).contentShape(.rect)
            }
            .buttonStyle(.plain).padding(10)
        }
    }
}

private struct AccountItem: View {
    let card: AccountCard

    var body: some View {
        Label {
            HStack(spacing: 6) {
                Text(card.account.shortTitle).lineLimit(1).truncationMode(.middle).frame(maxWidth: .infinity, alignment: .leading)
                Text(card.short).font(.callout).monospacedDigit().foregroundStyle(card.mood.textColor).fixedSize()
            }
        } icon: {
            if card.isPrepaid { Glyph(card.account.provider.glyph, size: 16).foregroundStyle(card.account.provider.tint) }
            else { Ring(left: card.main?.left, color: card.mood.color, width: 2.2).frame(width: 16, height: 16) }
        }
        .help(card.title)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Format.join(card.title, card.main?.spoken ?? card.money, card.note))
    }
}
