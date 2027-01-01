#if os(macOS)
import Foundation
import YuanqueCore

/// 从 Claude Code 和 Codex 自己留在这台电脑上的会话日志里数用量。只取时间和 token 数，对话内容不看也不留。
/// 反复读的缓存不算：同一段内容每问一句都会重读一遍，算进去数字会大几十倍，看不出真正做了多少事。
public actor UsageLog {
    private static let keep: TimeInterval = 31 * .day

    private struct Entry { var hour: Int, tokens: Int }

    /// 读过的一个文件。日志只会往后加，下次从上次的地方接着读。
    private struct Seen {
        var offset: UInt64 = 0
        /// Codex 记的是累计数，要减去上一次的。
        var total = 0
        /// 同一条消息会写好几行，续接的会话还会把旧消息抄一遍，按编号只算一次。
        var entries: [String: Entry] = [:]

        mutating func put(_ id: String, _ at: Date, _ tokens: Int) {
            if tokens > 0, tokens > entries[id]?.tokens ?? 0 { entries[id] = Entry(hour: Int((at.timeIntervalSince1970 / 3600).rounded(.down)), tokens: tokens) }
        }
    }

    // 第一次要读几百 MB，放在自己的线程上，不占别人的
    private let queue = DispatchSerialQueue(label: "usage-log", qos: .utility)
    public nonisolated var unownedExecutor: UnownedSerialExecutor { queue.asUnownedSerialExecutor() }

    private var files: [String: Seen] = [:]

    public init() {}

    static func folder(_ account: Account) -> String? {
        switch account.provider {
        case .claudeCode: (account.folder ?? ClaudeSetup.home) + "/projects"
        case .codex: CodexLogs.home(account) + "/sessions"
        default: nil
        }
    }

    /// 最近 31 天，每个账户每个钟头一条。第一次要把日志读一遍，之后只读新增的。
    public func read(_ accounts: [Account], now: Date = .now) -> [Spend] {
        let since = now - Self.keep
        var spends: [Spend] = [], found: Set<String> = []
        for account in accounts {
            guard let folder = Self.folder(account) else { continue }
            var once: [String: Entry] = [:]
            for (path, size) in Self.logs(folder, since) {
                found.insert(path)
                var seen = files[path] ?? Seen()
                if size < seen.offset { seen = Seen() }
                if size > seen.offset { Self.follow(path, &seen, account.provider == .claudeCode ? Self.claude : Self.codex) }
                files[path] = seen
                for (id, entry) in seen.entries where entry.tokens > once[id]?.tokens ?? 0 { once[id] = entry }
            }
            let hours = Dictionary(grouping: once.values, by: \.hour).mapValues { $0.reduce(0) { $0 + $1.tokens } }
            spends += hours.sorted { $0.key < $1.key }.map { Spend(account.id, hour: Date(timeIntervalSince1970: Double($0.key) * 3600), tokens: $0.value) }.filter { $0.hour >= since }
        }
        files = files.filter { found.contains($0.key) }
        return spends
    }

    private static func logs(_ folder: String, _ since: Date) -> [(String, UInt64)] {
        let keys: Set<URLResourceKey> = [.contentModificationDateKey, .fileSizeKey, .isRegularFileKey]
        guard let all = FileManager.default.enumerator(at: URL(filePath: folder), includingPropertiesForKeys: Array(keys)) else { return [] }
        return all.compactMap { item in
            guard let url = item as? URL, url.pathExtension == "jsonl", let about = try? url.resourceValues(forKeys: keys), about.isRegularFile == true,
                  about.contentModificationDate ?? .distantPast >= since else { return nil }
            return (url.path, UInt64(about.fileSize ?? 0))
        }
    }

    /// 从上次的地方读到最后一个完整的行。日志可能有几百 MB，一块一块地过，不整个读进来。
    private static func follow(_ path: String, _ seen: inout Seen, _ take: (Data, inout Seen) -> Void) {
        guard let file = FileHandle(forReadingAtPath: path) else { return }
        defer { try? file.close() }
        guard (try? file.seek(toOffset: seen.offset)) != nil else { return }
        var held = Data()
        while let more = autoreleasepool(invoking: { try? file.read(upToCount: 1 << 20) }), !more.isEmpty {
            held += more
            var start = held.startIndex
            while let end = held[start...].firstIndex(of: 10) {
                autoreleasepool { take(held[start ..< end], &seen) }
                start = end + 1
            }
            seen.offset += UInt64(start - held.startIndex)
            held = Data(held[start...])
        }
    }

    private static let claudeMark = Data(#""output_tokens""#.utf8), codexMark = Data(#""total_token_usage""#.utf8)

    /// type 是 assistant 的行里有这条消息的编号、模型和 token 数。
    private static func claude(_ line: Data, _ seen: inout Seen) {
        guard line.range(of: claudeMark) != nil else { return }
        let root = Loose(data: line), message = root["message"], usage = message["usage"]
        // 用 CC Switch 之类换成别家的模型时，用的不是 Claude 的额度
        guard root["type"].text == "assistant", usage.isObject, message["model"].text?.lowercased().hasPrefix("claude") == true, let at = root["timestamp"].instant else { return }
        seen.put(message["id"].text ?? root["uuid"].text ?? "\(at.timeIntervalSince1970)", at, usage["input_tokens"].tally + usage["cache_creation_input_tokens"].tally + usage["output_tokens"].tally)
    }

    /// token_count 事件里有到目前为止的累计数。
    private static func codex(_ line: Data, _ seen: inout Seen) {
        guard line.range(of: codexMark) != nil else { return }
        let root = Loose(data: line), usage = root["payload"]["info"]["total_token_usage"]
        guard root["payload"]["type"].text == "token_count", usage.isObject, let at = root["timestamp"].instant else { return }
        let total = usage["input_tokens"].tally - usage["cached_input_tokens"].tally + usage["output_tokens"].tally
        // 压缩过上下文后累计数可能从头来
        let spent = total >= seen.total ? total - seen.total : total
        seen.total = total
        seen.put("\(at.timeIntervalSince1970):\(total)", at, spent)
    }
}
#endif
