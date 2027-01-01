import ActivityKit
import BackgroundTasks
import SwiftUI
import UserNotifications
import WidgetKit
import YuanqueCore

/// 整个 App 共用的状态：现在看哪一页，数字算成什么样。
@MainActor @Observable final class Desk {
    enum Tab: String { case overview, usage, settings }
    enum Page: Hashable { case account(AccountKey), add, end(String), widgets }

    enum Sheet: Identifiable {
        case scan, type
        /// 从外面点开的配对链接，谁都能做，要先问一句。
        case confirm(PairLink)
        case key(Provider, Account?)
        case rename(Account)

        var id: String {
            switch self {
            case .scan: "scan"
            case .type: "type"
            case let .confirm(link): "confirm-\(link.code)"
            case let .key(provider, account): "key-\(provider)-\(account?.id ?? "")"
            case let .rename(account): "rename-\(account.id)"
            }
        }
    }

    static let shared = Desk()
    static let refreshTask = "io.github.chenfyuan.yuanque.refresh"

    let store: Store
    private(set) var board: Board
    private(set) var state: AppState
    private(set) var language: Language
    /// 正在盯着的账户。
    private(set) var watching: AccountKey?
    var tab = Tab.overview
    /// 概览和设置各有各的层级。
    var path: [Page] = []
    var settingsPath: [Page] = []
    var sheet: Sheet?
    var failure: String?
    /// 刚连上的那台，说一声。
    var greeting: String?
    var range = UsageRange.week

    @ObservationIgnored private var pending = false
    @ObservationIgnored private var widgetShows: Board?
    @ObservationIgnored private let options = UserDefaults.standard

    private init() {
        store = Store(Folder(Shelf.url), secrets: CachedSecrets())
        Language.choose(store.state.config.language)
        language = Language.current
        state = store.state
        board = Board(store.state, now: .now, onPhone: true)
        store.showsSample = options.bool(forKey: "sample")
        store.notify = { Self.notify($0, $1) }
        store.changed = { [weak self] in self?.soon() }
        tab = options.string(forKey: "tab").flatMap(Tab.init) ?? .overview
        switch options.string(forKey: "page") {
        case "add": path = [.add]
        case "account": path = [.account(AccountKey(.claudeCode))]
        case "widgets": (tab, settingsPath) = (.settings, [.widgets])
        default: break
        }
        compute()
    }

    func start() {
        store.jobs.every(30, "clock") { [weak self] in self?.compute() }
        store.start()
        if options.bool(forKey: "countdown"), let card = board.focus { watch(card) }
    }

    /// 回到前台：马上算一遍、问一遍。
    func wake() {
        compute()
        store.refresh()
    }

    private func soon() {
        guard !pending else { return }
        pending = true
        Task {
            pending = false
            compute()
        }
    }

    func compute() {
        var shown = store.shown
        if store.showsSample { shown = Sample.state(.now, store.state.config, onPhone: true, switched: options.bool(forKey: "switched"), offline: options.bool(forKey: "offline")) }
        let next = Board(shown, now: .now, onPhone: true)
        state = shown
        board = next
        path.removeAll { if case let .account(key) = $0 { next[key] == nil } else { false } }
        updateWidgets(next)
        updateCountdown()
    }

    /// 什么都没连、没添加，也没在看示例。
    var isNew: Bool { !store.showsSample && store.state.config.ends.isEmpty && store.state.config.accounts.isEmpty || options.bool(forKey: "welcome") }

    func showSample(_ on: Bool) {
        store.showsSample = on
        (tab, path) = (.overview, [])
        compute()
    }

    // MARK: 连电脑

    /// 返回哪里不对，连上了是空的。
    func pair(_ link: PairLink) async -> String? {
        let problem = await store.pair(link, name: UIDevice.current.name, os: "ios")
        if problem == nil {
            if store.showsSample { showSample(false) }
            greeting = store.state.config.ends.last.map { L("已连上“\($0.name)”") }
            askToNotify()
        }
        return problem
    }

    func open(_ url: URL) {
        if let link = PairLink(url.absoluteString) { sheet = .confirm(link) } else if url.host() == "overview" { (tab, path) = (.overview, []) }
    }

    // MARK: 小组件

    private func updateWidgets(_ next: Board) {
        // 正在看示例时，桌面上不显示编的数字
        guard !next.isSample, widgetShows.map({ $0.tools != next.tools || $0.balances != next.balances || next.now.timeIntervalSince($0.now) > 15 * .minute }) ?? true else { return }
        widgetShows = next
        try? store.folder.write(WidgetFile.name, Wire.encode(state.snapshot(.now)))
        WidgetCenter.shared.reloadAllTimelines()
    }

    // MARK: 设置

    func configure(_ change: (inout Config) -> Void) {
        store.configure(change)
        let config = store.state.config
        Language.choose(config.language)
        // 系统自己的对话框，要下次打开才跟着换
        if let chosen = config.language { options.set([chosen.rawValue], forKey: "AppleLanguages") } else { options.removeObject(forKey: "AppleLanguages") }
        if language != Language.current { language = Language.current }
        compute()
    }

    var scheme: ColorScheme? {
        switch options.string(forKey: "look").flatMap(Look.init) ?? store.state.config.look {
        case .system: nil
        case .light: .light
        case .dark: .dark
        }
    }

    // MARK: 提醒

    func askToNotify() {
        Task { _ = try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound]) }
    }

    private static func notify(_ title: String, _ body: String) {
        let content = UNMutableNotificationContent()
        (content.title, content.body, content.sound) = (title, body, .default)
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: UUID().uuidString, content: content, trigger: nil))
    }

    // MARK: 后台

    /// 系统有空时叫醒一次，时间由它定。
    func planRefresh() {
        let request = BGAppRefreshTaskRequest(identifier: Self.refreshTask)
        request.earliestBeginDate = .now + 15 * .minute
        try? BGTaskScheduler.shared.submit(request)
    }

    func refreshInBackground() async {
        planRefresh()
        await store.refreshNow()
        compute()
    }

    // MARK: 盯到重置

    /// 有重置时间、8 小时以内的才盯得住，再长系统会收走。
    func canWatch(_ card: AccountCard) -> Bool {
        guard let end = card.main?.resetsAt, !card.unreadable, ActivityAuthorizationInfo().areActivitiesEnabled else { return false }
        return end > board.now && end.timeIntervalSince(board.now) < 8 * .hour
    }

    func watch(_ card: AccountCard) {
        guard canWatch(card), let main = card.main, let content = moment(card, since: .now) else { return }
        // 以前在盯的先收起来，只收旧的，别把刚开始的这个也收了
        let old = Activity<Countdown>.activities.map(\.id)
        Task { for id in old { await Self.end(id) } }
        do {
            _ = try Activity.request(attributes: Countdown(account: card.account, window: main.kind, language: language), content: content)
            watching = card.account
        } catch { failure = L("没能开始倒计时。到“设置 > 通知 > 圆缺”里打开“实时活动”再试。") }
    }

    func stopWatching() {
        watching = nil
        Task {
            await Self.end()
            updateCountdown()
        }
    }

    /// 收起倒计时，不说是哪个就全收。
    @concurrent private nonisolated static func end(_ id: String? = nil) async {
        for activity in Activity<Countdown>.activities where id == nil || activity.id == id { await activity.end(nil, dismissalPolicy: .immediate) }
    }

    @concurrent private nonisolated static func update(_ id: String, _ state: Countdown.ContentState, until: Date) async {
        for activity in Activity<Countdown>.activities where activity.id == id { await activity.update(ActivityContent(state: state, staleDate: until)) }
    }

    private func moment(_ card: AccountCard, since: Date) -> ActivityContent<Countdown.ContentState>? {
        guard let main = card.main, let resetsAt = main.resetsAt, resetsAt > board.now else { return nil }
        let runsOutAt = main.runsOutAt.flatMap { $0 > board.now ? $0 : nil }
        let next = card.account == board.headline.tool ? board.overview.advice.switchTo?.shortTitle : nil
        let state = Countdown.ContentState(left: main.left, from: since, runsOutAt: runsOutAt, resetsAt: resetsAt, next: next,
                                           runsOutText: runsOutAt.map { Format.capital(Format.clock($0, now: board.now, .runsOut)) } ?? "", resetsText: Format.capital(Format.clock(resetsAt, now: board.now, .resets)))
        // 到了预计用完的时候，倒计时换成离重置还有多久
        return ActivityContent(state: state, staleDate: runsOutAt ?? resetsAt)
    }

    /// 有新读数就更新；重置了就收起来。锁屏上点了“不盯了”，这里也跟着变。
    private func updateCountdown() {
        let running = Activity<Countdown>.activities.filter { $0.activityState == .active || $0.activityState == .stale }
        watching = running.first?.attributes.account
        for activity in running {
            let kind = activity.attributes.window
            guard let card = board[activity.attributes.account], card.main?.kind == kind, card.main?.resetsAt.map({ abs($0.timeIntervalSince(activity.content.state.resetsAt)) < 5 * .minute }) == true,
                  let content = moment(card, since: activity.content.state.from) else {
                if activity.content.state.resetsAt <= .now || board[activity.attributes.account]?.main != nil { Task { [id = activity.id] in await Self.end(id) } }
                continue
            }
            if content.state != activity.content.state { Task { [id = activity.id] in await Self.update(id, content.state, until: content.staleDate ?? content.state.resetsAt) } }
        }
    }
}
