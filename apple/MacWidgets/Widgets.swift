import SwiftUI
import WidgetKit
import YuanqueCore

@main struct YuanqueWidgets: WidgetBundle {
    var body: some Widget { QuotaWidget() }
}

/// 读主程序存好的那一份。没有开发者账号时两边没法共用一个文件夹，所以只读主程序自己的数据文件夹。
enum SavedState {
    static func load() -> AppState? {
        guard let home = getpwuid(getuid())?.pointee.pw_dir else { return nil }
        let file = URL(filePath: String(cString: home)).appending(path: "Library/Application Support/Yuanque/\(WidgetFile.name)")
        return (try? Data(contentsOf: file)).flatMap { Wire.decode(AppState.self, from: $0) }
    }
}

struct QuotaEntry: TimelineEntry {
    let date: Date
    let board: Board
}

struct QuotaProvider: TimelineProvider {
    func placeholder(in context: Context) -> QuotaEntry { entry(Sample.state(.now), .now) }

    func getSnapshot(in context: Context, completion: @escaping (QuotaEntry) -> Void) { completion(entry(state(context), .now)) }

    /// 存下来的读数够用几个钟头，每一格自己重算，主程序有新读数时会来催。
    func getTimeline(in context: Context, completion: @escaping (Timeline<QuotaEntry>) -> Void) {
        let state = state(context)
        let now = Date.now
        // 倒计时走到分钟，头一个小时排密一点
        let steps = (0 ..< 60).map { Double($0) * .minute } + (4 ..< 24).map { Double($0) * 15 * .minute }
        completion(Timeline(entries: steps.map { entry(state, now + $0) }, policy: .atEnd))
    }

    private func state(_ context: Context) -> AppState {
        if let saved = SavedState.load() { return saved }
        return context.isPreview ? Sample.state(.now) : AppState(config: Config())
    }

    private func entry(_ state: AppState, _ at: Date) -> QuotaEntry {
        Language.choose(state.config.language)
        return QuotaEntry(date: at, board: Board(state, now: at))
    }
}

struct QuotaWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "quota", provider: QuotaProvider()) { entry in
            QuotaWidgetView(board: entry.board).containerBackground(for: .widget) { Color(light: 0xFFFFFF, dark: 0x232428) }.widgetURL(URL(string: "yuanque://overview"))
        }
        .configurationDisplayName(L("额度还能用多久"))
        .description(L("几点用完，几点重置，该换哪个。"))
        .supportedFamilies([.systemSmall, .systemMedium, .systemLarge])
    }
}
