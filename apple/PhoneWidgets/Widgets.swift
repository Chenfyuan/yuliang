import AppIntents
import SwiftUI
import WidgetKit
import YuanqueCore

@main struct YuanqueWidgets: WidgetBundle {
    var body: some Widget {
        QuotaWidget()
        LockWidget()
        CountdownWidget()
        if #available(iOS 18, *) { QuotaControl() }
    }
}

// MARK: 选看哪个账户

struct AccountChoice: AppEntity {
    static let typeDisplayRepresentation: TypeDisplayRepresentation = "Account"
    static let defaultQuery = AccountQuery()
    let id: String
    let key: AccountKey

    var displayRepresentation: DisplayRepresentation { DisplayRepresentation(title: "\(key.title)") }

    init(_ key: AccountKey) { (id, self.key) = (Self.id(key), key) }

    static func id(_ key: AccountKey) -> String { key.provider.rawValue + (key.name.map { "/\($0)" } ?? "") }
}

struct AccountQuery: EntityQuery {
    private func all() -> [AccountChoice] { (Shelf.load()?.groups ?? []).map { AccountChoice($0.key) } }

    func entities(for ids: [String]) async throws -> [AccountChoice] { all().filter { ids.contains($0.id) } }
    func suggestedEntities() async throws -> [AccountChoice] { all() }
}

struct ChooseAccount: WidgetConfigurationIntent {
    static let title: LocalizedStringResource = "Choose an account"
    /// 空的是自动：看最先卡住你的那个。
    @Parameter(title: "Account") var account: AccountChoice?
}

// MARK: 数据

struct QuotaEntry: TimelineEntry {
    let date: Date
    let board: Board
    var account: AccountKey?

    var card: AccountCard? { account.flatMap { board[$0] } ?? board.focus ?? board.balances.first }
}

struct QuotaProvider: AppIntentTimelineProvider {
    func placeholder(in context: Context) -> QuotaEntry { entry(Sample.state(.now, onPhone: true), .now, nil) }

    func snapshot(for choice: ChooseAccount, in context: Context) async -> QuotaEntry { entry(Self.state(context.isPreview), .now, choice.account?.key) }

    /// 存下来的读数够用几个钟头，每一格自己重算，App 有新读数时会来催。
    func timeline(for choice: ChooseAccount, in context: Context) async -> Timeline<QuotaEntry> {
        let state = Self.state(context.isPreview), now = Date.now
        return Timeline(entries: WidgetTimes.steps.map { entry(state, now + $0, choice.account?.key) }, policy: .atEnd)
    }

    static func state(_ isPreview: Bool) -> AppState { Shelf.load() ?? (isPreview ? Sample.state(.now, onPhone: true) : AppState(config: Config())) }

    private func entry(_ state: AppState, _ at: Date, _ account: AccountKey?) -> QuotaEntry {
        Language.choose(state.config.language)
        return QuotaEntry(date: at, board: Board(state, now: at, onPhone: true), account: account)
    }
}

// MARK: 桌面

private struct Face: View {
    let entry: QuotaEntry
    @Environment(\.widgetFamily) private var family

    var body: some View { QuotaWidgetView(board: entry.board, account: entry.account, size: family == .systemMedium ? .medium : family == .systemLarge ? .large : .small) }
}

struct QuotaWidget: Widget {
    var body: some WidgetConfiguration {
        AppIntentConfiguration(kind: "quota", intent: ChooseAccount.self, provider: QuotaProvider()) { entry in
            Face(entry: entry).containerBackground(for: .widget) { Color(light: 0xFFFFFF, dark: 0x1C1C1E) }.widgetURL(URL(string: "yuanque://overview"))
        }
        .configurationDisplayName(L("额度还能用多久"))
        .description(L("几点用完，几点重置，该换哪个。"))
        .supportedFamilies([.systemSmall, .systemMedium, .systemLarge])
    }
}

// MARK: 锁屏

struct LockWidget: Widget {
    var body: some WidgetConfiguration {
        AppIntentConfiguration(kind: "lock", intent: ChooseAccount.self, provider: QuotaProvider()) { entry in
            LockFace(entry: entry).containerBackground(for: .widget) { Color.clear }.widgetURL(URL(string: "yuanque://overview"))
        }
        .configurationDisplayName(L("锁屏上的额度"))
        .description(L("剩多少，还能用多久。"))
        .supportedFamilies([.accessoryCircular, .accessoryRectangular, .accessoryInline])
    }
}

private struct LockFace: View {
    let entry: QuotaEntry
    @Environment(\.widgetFamily) private var family

    var body: some View {
        let card = entry.card, words = WidgetWords(card, entry.board)
        switch family {
        case .accessoryCircular:
            ZStack {
                AccessoryWidgetBackground()
                Ring(left: card?.main?.left, color: .primary, width: 5).padding(2)
                VStack(spacing: 0) {
                    Text(card?.main.map { "\(Format.percent($0.left))" } ?? "—").font(.system(size: 18, weight: .semibold, design: .rounded)).monospacedDigit()
                    if let card { Glyph(card.account.provider.glyph, size: 11) }
                }
            }
            .widgetAccentable()
            .accessibilityElement(children: .ignore).accessibilityLabel(card.map { Format.join($0.title, $0.main?.spoken ?? $0.money) } ?? L("还没有额度数据"))
        case .accessoryInline:
            Text(words.map { Format.join(card!.account.shortTitle, "\($0.lead) \($0.big)") } ?? card.map { "\($0.account.shortTitle) \($0.money)" } ?? L("圆缺"))
        default:
            VStack(alignment: .leading, spacing: 1) {
                Text(card?.account.shortTitle ?? L("圆缺")).font(.headline).lineLimit(1).truncationMode(.middle).widgetAccentable()
                if let words {
                    Text("\(words.lead) \(words.big)").font(.headline).lineLimit(1).minimumScaleFactor(0.7)
                    Text(card?.main?.resetsAt.map { Format.capital(Format.clock($0, now: entry.date, .resets)) } ?? words.note).font(.subheadline).foregroundStyle(.secondary).lineLimit(1)
                } else { Text(card?.money ?? L("还没有额度数据")).font(.headline).lineLimit(1) }
            }
            .frame(maxWidth: .infinity, alignment: .leading).accessibilityElement(children: .combine)
        }
    }
}

// MARK: 控制中心

struct OpenYuanque: AppIntent {
    static let title: LocalizedStringResource = "Open Yuanque"
    static let openAppWhenRun = true
    static let isDiscoverable = false

    func perform() async throws -> some IntentResult { .result() }
}

@available(iOS 18, *) struct QuotaControl: ControlWidget {
    struct Value { let title: String, text: String }

    struct Now: ControlValueProvider {
        let previewValue = Value(title: "Claude Code", text: "78%")

        func currentValue() async throws -> Value {
            let state = QuotaProvider.state(false)
            Language.choose(state.config.language)
            let board = Board(state, now: .now, onPhone: true)
            return Value(title: board.focus?.account.shortTitle ?? L("圆缺"), text: WidgetWords(board.focus, board).map { "\($0.lead) \($0.big)" } ?? L("还没有额度数据"))
        }
    }

    var body: some ControlWidgetConfiguration {
        StaticControlConfiguration(kind: "control", provider: Now()) { value in
            ControlWidgetButton(action: OpenYuanque()) {
                Label(value.title, systemImage: "circle.dashed")
                Text(value.text)
            }
        }
        .displayName("Quota")
        .description("How long your quota lasts")
    }
}
