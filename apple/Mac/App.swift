import SwiftUI
import UserNotifications
import YuanqueCore
import YuanqueHost

@main struct YuanqueApp: App {
    @NSApplicationDelegateAdaptor private var delegate: AppDelegate
    private let desk = Desk.shared

    var body: some Scene {
        Window(L("圆缺"), id: "main") {
            MainView().environment(desk).id(desk.language)
        }
        .defaultSize(width: 980, height: 700)
        .commands {
            CommandGroup(replacing: .appInfo) { AboutButton() }
            CommandGroup(replacing: .newItem) {}
            CommandGroup(after: .toolbar) {
                Button(L("刷新")) { desk.engine.refresh() }.keyboardShortcut("r")
                Divider()
            }
        }

        Settings { SettingsView().environment(desk).id(desk.language) }

        MenuBarExtra {
            MenuPanel().environment(desk).id(desk.language)
        } label: {
            MenuBarLabel(board: desk.board, withTime: desk.store.state.config.menuBarTime)
        }
        .menuBarExtraStyle(.window)
    }
}

private struct AboutButton: View {
    @Environment(\.openSettings) private var openSettings

    var body: some View {
        Button(L("关于圆缺")) {
            Desk.shared.settingsTab = .about
            openSettings()
        }
    }
}

/// 关掉窗口后还留在菜单栏里；登录时自动启动的不弹窗口。
final class AppDelegate: NSObject, NSApplicationDelegate, UNUserNotificationCenterDelegate {
    func applicationWillFinishLaunching(_ notification: Notification) { UNUserNotificationCenter.current().delegate = self }

    func applicationDidFinishLaunching(_ notification: Notification) {
        Desk.shared.start()
        let event = NSAppleEventManager.shared().currentAppleEvent
        let atLogin = event?.eventID == kAEOpenApplication && event?.paramDescriptor(forKeyword: keyAEPropData)?.enumCodeValue == keyAELaunchedAsLogInItem
        if atLogin || UserDefaults.standard.bool(forKey: "hidden") {
            NSApp.windows.filter { $0.identifier?.rawValue == "main" }.forEach { $0.close() }
            NSApp.setActivationPolicy(.accessory)
        }
        NotificationCenter.default.addObserver(self, selector: #selector(windowsChanged), name: NSWindow.willCloseNotification, object: nil)
        NotificationCenter.default.addObserver(self, selector: #selector(windowsChanged), name: NSWindow.didBecomeMainNotification, object: nil)
    }

    /// 开着窗口时在程序坞里有图标，都关了就只剩菜单栏。
    @objc private func windowsChanged(_ notification: Notification) {
        DispatchQueue.main.async {
            let isOpen = NSApp.windows.contains { $0.isVisible && $0.canBecomeMain }
            let wanted: NSApplication.ActivationPolicy = isOpen ? .regular : .accessory
            if NSApp.activationPolicy() != wanted { NSApp.setActivationPolicy(wanted) }
            if !isOpen { Desk.shared.sayStillHere() }
        }
    }

    func applicationShouldTerminateAfterLastWindowClosed(_ sender: NSApplication) -> Bool { false }

    func applicationShouldHandleReopen(_ sender: NSApplication, hasVisibleWindows: Bool) -> Bool { true }

    /// 正在看圆缺时，提醒也照样弹出来。
    nonisolated func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification) async -> UNNotificationPresentationOptions { [.banner, .list, .sound] }

    nonisolated func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse) async {
        await MainActor.run { _ = NSWorkspace.shared.open(URL(string: "yuanque://overview")!) }
    }
}
