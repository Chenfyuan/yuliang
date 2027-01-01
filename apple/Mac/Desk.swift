import ServiceManagement
import SwiftUI
import UserNotifications
import WidgetKit
import YuanqueCore
import YuanqueHost

/// 窗口、菜单栏和设置共用的状态：现在看哪一页，数字算成什么样。
@MainActor @Observable final class Desk {
    enum Page: Hashable { case overview, usage, add, account(AccountKey) }
    enum SettingsTab: Hashable { case general, sync, about }

    /// 弹出来要用户填或者点的。
    enum Sheet: Identifiable {
        case fix(Fix)
        /// 再登录一个账户，先起名字。
        case join(Provider)
        case rename(Account)
        /// 填 Key。account 不为空就是换一个。
        case key(Provider, Account?)

        var id: String {
            switch self {
            case let .fix(fix): "fix-\(fix.id)"
            case let .join(provider): "join-\(provider)"
            case let .rename(account): "rename-\(account.id)"
            case let .key(provider, account): "key-\(provider)-\(account?.id ?? "")"
            }
        }
    }

    static let shared = Desk()

    let engine: Engine
    /// 让手机来读这台 Mac 的额度。
    let porter: Porter
    var store: Store { engine.store }

    private(set) var board: Board
    private(set) var state: AppState
    private(set) var language: Language
    var page: Page? = .overview
    var sheet: Sheet?
    var settingsTab = SettingsTab.general
    /// 出了意外要说一声的。
    var failure: String?
    var range = UsageRange.week

    @ObservationIgnored private var pending = false
    @ObservationIgnored private var widgetShows: Board?
    @ObservationIgnored private let options = UserDefaults.standard

    private init() {
        let home = ProcessInfo.processInfo.environment["YUANQUE_HOME"].map { URL(filePath: $0) } ?? URL.applicationSupportDirectory.appending(path: "Yuanque")
        let store = Store(Folder(home), secrets: CachedSecrets())
        engine = Engine(store)
        porter = Porter(store)
        Language.choose(store.state.config.language)
        language = Language.current
        state = store.state
        board = Board(store.state, now: .now)
        store.device = DeviceInfo(name: Host.current().localizedName ?? "Mac", os: "mac")
        store.notify = { Self.notify($0, $1) }
        store.changed = { [weak self] in self?.soon() }
        store.showsSample = options.bool(forKey: "sample")
        if let name = options.string(forKey: "page") { page = ["usage": .usage, "add": .add][name] ?? (name == "account" ? .account(AccountKey(.claudeCode)) : .overview) }
        compute()
    }

    func start() {
        applyLook()
        // 截图和试示例时不去碰这台电脑上真的工具
        if options.bool(forKey: "offline") { return }
        store.jobs.every(30, "clock") { [weak self] in self?.compute() }
        engine.start()
        porter.follow()
        if store.state.config.welcomed { askToNotify() }
    }

    /// 界面测试里只看二维码那一页时，用 -listen 单独打开。
    private var canListen: Bool { !options.bool(forKey: "offline") || options.bool(forKey: "listen") }

    /// 一轮里变了好几次，只算最后那次。
    private func soon() {
        guard !pending else { return }
        pending = true
        Task {
            pending = false
            compute()
            engine.arrange()
            // 连上或断开自己的后端，也会改要不要听
            if canListen { porter.follow() }
        }
    }

    func compute() {
        var shown = store.shown
        if store.showsSample, options.bool(forKey: "switched") { shown = Sample.state(.now, store.state.config, switched: true) }
        let next = Board(shown, now: .now)
        state = shown
        board = next
        if case let .account(key) = page, next[key] == nil { page = .overview }
        updateWidgets(next)
    }

    /// 第一次打开，还没看过介绍，也没在看示例。
    var isNew: Bool { !store.state.config.welcomed && !store.showsSample || options.bool(forKey: "welcome") }

    func enter() {
        store.configure { $0.welcomed = true }
        page = .overview
        askToNotify()
    }

    func showSample(_ on: Bool) {
        store.showsSample = on
        page = .overview
        compute()
    }

    // MARK: 小组件

    /// 小组件自己到点会重算，这里只在读数真的变了时给它一份新的。
    private func updateWidgets(_ next: Board) {
        guard !next.isSample, !options.bool(forKey: "offline"), widgetShows.map({ $0.tools != next.tools || $0.balances != next.balances || next.now.timeIntervalSince($0.now) > 15 * .minute }) ?? true else { return }
        widgetShows = next
        try? store.folder.write(WidgetFile.name, Wire.encode(state.snapshot(.now)))
        WidgetCenter.shared.reloadAllTimelines()
    }

    // MARK: 设置

    func configure(_ change: (inout Config) -> Void) {
        store.configure(change)
        if canListen { porter.follow() }
        let config = store.state.config
        applyLook()
        Language.choose(config.language)
        // 系统自己的菜单和对话框，要下次打开才跟着换
        if let chosen = config.language { options.set([chosen.rawValue], forKey: "AppleLanguages") } else { options.removeObject(forKey: "AppleLanguages") }
        if language != Language.current { language = Language.current }
        compute()
    }

    private func applyLook() {
        let look = options.string(forKey: "look").flatMap(Look.init) ?? store.state.config.look
        NSApp.appearance = switch look {
        case .system: nil
        case .light: NSAppearance(named: .aqua)
        case .dark: NSAppearance(named: .darkAqua)
        }
    }

    var opensAtLogin: Bool {
        get { SMAppService.mainApp.status == .enabled }
        set {
            do { try newValue ? SMAppService.mainApp.register() : SMAppService.mainApp.unregister() } catch { failure = L("没能改成，到“系统设置 > 通用 > 登录项”里改一下。") }
        }
    }

    // MARK: 提醒

    func askToNotify() {
        Task { _ = try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound]) }
    }

    /// 第一次关掉窗口时说一声它去哪了，只说这一次。
    func sayStillHere() {
        guard !options.bool(forKey: "offline"), !store.state.config.toldAboutMenuBar else { return }
        store.configure { $0.toldAboutMenuBar = true }
        Self.notify(L("圆缺还在运行"), L("它在屏幕顶上的菜单栏里。要退出，点它，再点右下角的设置图标。"))
    }

    private static func notify(_ title: String, _ body: String) {
        let content = UNMutableNotificationContent()
        (content.title, content.body, content.sound) = (title, body, .default)
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: UUID().uuidString, content: content, trigger: nil))
    }
}

/// 让窗口出来，并且到最前面。
extension OpenWindowAction {
    @MainActor func bringMain() {
        NSApp.setActivationPolicy(.regular)
        self(id: "main")
        NSApp.activate()
    }
}
