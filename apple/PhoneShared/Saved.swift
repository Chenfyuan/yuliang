import Foundation
import YuanqueCore

/// App 和小组件共用的文件夹。
nonisolated enum Shelf {
    static var url: URL { FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: "group.io.github.chenfyuan.yuanque") ?? .applicationSupportDirectory.appending(path: "Yuanque") }

    /// App 给小组件存的那一份，还没有就是空的。
    static func load() -> AppState? { (try? Data(contentsOf: url.appending(path: WidgetFile.name))).flatMap { Wire.decode(AppState.self, from: $0) } }
}
