import SwiftUI
import UserNotifications
import YuanqueCore

@main struct YuanqueApp: App {
    @Environment(\.scenePhase) private var phase
    private let desk = Desk.shared
    private let alerts = Alerts()

    init() {
        UNUserNotificationCenter.current().delegate = alerts
        desk.start()
    }

    var body: some Scene {
        WindowGroup {
            MainView().environment(desk).id(desk.language).preferredColorScheme(desk.scheme).onOpenURL { desk.open($0) }
        }
        .onChange(of: phase) { _, now in
            if now == .active { desk.wake() }
            if now == .background { desk.planRefresh() }
        }
        .backgroundTask(.appRefresh(Desk.refreshTask)) { await Desk.shared.refreshInBackground() }
    }
}

/// 正在看圆缺时，提醒也照样弹出来。
private final class Alerts: NSObject, UNUserNotificationCenterDelegate {
    nonisolated func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification) async -> UNNotificationPresentationOptions { [.banner, .list, .sound] }
}

struct MainView: View {
    @Environment(Desk.self) private var desk

    var body: some View {
        @Bindable var desk = desk
        Group {
            if desk.isNew { WelcomeView() } else {
                TabView(selection: $desk.tab) {
                    NavigationStack(path: $desk.path) { HomeView().pages() }.tabItem { Label(L("概览"), systemImage: "house") }.tag(Desk.Tab.overview)
                    NavigationStack { UsageView() }.tabItem { Label(L("用量"), systemImage: "chart.bar") }.tag(Desk.Tab.usage)
                    NavigationStack(path: $desk.settingsPath) { SettingsView().pages() }.tabItem { Label(L("设置"), systemImage: "gearshape") }.tag(Desk.Tab.settings)
                }
            }
        }
        .sheet(item: $desk.sheet) { sheet in
            Group {
                switch sheet {
                case .scan: ScanSheet()
                case .type: TypeSheet()
                case let .confirm(link): ConfirmSheet(link: link)
                case let .key(provider, account): KeySheet(provider, account)
                case let .rename(account): RenameSheet(account: account)
                }
            }
            .environment(desk)
        }
        .alert(desk.failure ?? "", isPresented: Binding { desk.failure != nil } set: { if !$0 { desk.failure = nil } }) { Button(L("好")) {} }
        .overlay(alignment: .top) { if let greeting = desk.greeting { Greeting(text: greeting) } }
    }
}

extension View {
    /// 概览和设置里都能点进去的那几页。
    func pages() -> some View {
        navigationDestination(for: Desk.Page.self) { page in
            switch page {
            case let .account(key): AccountPage(key: key)
            case .add: AddView()
            case let .end(id): EndView(id: id)
            case .widgets: WidgetsPage()
            }
        }
    }
}

/// 连上了说一声，过两秒自己收起来。
private struct Greeting: View {
    let text: String
    @Environment(Desk.self) private var desk

    var body: some View {
        Label(text, systemImage: "checkmark.circle.fill").font(.subheadline).fontWeight(.medium).padding(.horizontal, 18).padding(.vertical, 12)
            .background(.regularMaterial, in: .capsule).overlay { Capsule().strokeBorder(Color.hairline) }.padding(.top, 8)
            .transition(.move(edge: .top).combined(with: .opacity))
            .task {
                UIAccessibility.post(notification: .announcement, argument: text)
                try? await Task.sleep(for: .seconds(2.5))
                withAnimation { desk.greeting = nil }
            }
    }
}
