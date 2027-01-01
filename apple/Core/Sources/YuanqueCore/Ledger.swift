import Foundation

/// 存数据的文件夹，只有当前用户能看。
public struct Folder: Sendable {
    public let url: URL

    public init(_ url: URL) {
        self.url = url
        try? FileManager.default.createDirectory(at: url, withIntermediateDirectories: true, attributes: [.posixPermissions: 0o700])
    }

    public func file(_ name: String) -> URL { url.appending(path: name) }

    public func read(_ name: String) -> String? { try? String(contentsOf: file(name), encoding: .utf8) }

    /// 先写临时文件再换上去，写到一半断电也不会留下半截文件。
    public func write(_ name: String, _ data: Data) throws {
        try data.write(to: file(name), options: .atomic)
        try? FileManager.default.setAttributes([.posixPermissions: 0o600], ofItemAtPath: file(name).path)
    }

    public func write(_ name: String, _ text: String) throws { try write(name, Data(text.utf8)) }

    public func append(_ name: String, _ text: String) throws {
        guard let handle = try? FileHandle(forWritingTo: file(name)) else { return try write(name, text) }
        defer { try? handle.close() }
        try handle.seekToEnd()
        try handle.write(contentsOf: Data(text.utf8))
    }

    public func delete(_ name: String) { try? FileManager.default.removeItem(at: file(name)) }
}

/// 存下来的读数、用完的记录和提醒到哪一步了。Mac 和 iPhone 用同一套。
public struct Ledger: Sendable {
    private static let readingsFile = "history.jsonl", ranOutFile = "ran-out.jsonl", alertsFile = "alerts.json"

    private let folder: Folder
    private var history: History
    public private(set) var ranOut: [RanOut]
    private var memory: [Alert]

    public var readings: [Reading] { history.all }

    public init(_ folder: Folder) {
        self.folder = folder
        history = History(Wire.lines(Reading.self, in: folder.read(Self.readingsFile) ?? ""))
        ranOut = RanOut.join(Wire.lines(RanOut.self, in: folder.read(Self.ranOutFile) ?? "") + RanOut.found(in: history.all))
        memory = folder.read(Self.alertsFile).flatMap { Wire.decode([Alert].self, from: Data($0.utf8)) } ?? []
    }

    /// 返回真正新的那几条。
    public mutating func accept(_ readings: [Reading]) -> [Reading] {
        var fresh: [Reading] = []
        for reading in readings.sorted(by: { $0.observedAt < $1.observedAt }) where history.add(reading) { fresh.append(reading) }
        if !fresh.isEmpty { try? folder.append(Self.readingsFile, fresh.map { Wire.line($0) }.joined()) }
        return fresh
    }

    public mutating func accept(_ items: [RanOut]) {
        let joined = RanOut.join(ranOut + items)
        guard joined.count > ranOut.count else { return }
        ranOut = joined
        try? folder.write(Self.ranOutFile, ranOut.map { Wire.line($0) }.joined())
    }

    /// 该说的提醒。记住说到哪一档，同一档只说一次。
    public mutating func alerts(_ state: AppState, now: Date, zone: TimeZone = .current) -> [(title: String, body: String)] {
        let everything = state.everything(now)
        let before = memory
        // 问不到的数字是旧的，不拿来提醒
        let fired = Alert.evaluate(&memory, everything.readable, now: now)
        if memory != before { try? folder.write(Self.alertsFile, Wire.encode(memory)) }
        let groups = Dictionary(uniqueKeysWithValues: state.groups.map { ($0.key, $0) })
        // 手机上同步来的账户，用完的次数由电脑记
        accept(fired.filter { $0.level == .gone }.compactMap { alert in
            groups[alert.account]?.members.first { $0.from == nil }.map { RanOut($0.id, alert.window, at: now, resetsAt: alert.resetsAt) }
        })
        return fired.filter { alert in
            (alert.level == .back ? state.config.back : state.config.alerts) && groups[alert.account].map(state.alerts) ?? true
        }.map { $0.text(everything, now: now, zone: zone) }
    }

    /// 清掉太旧的，顺便把文件理短。known 之外的账户已经移除了，数据一起删。
    public mutating func tidy(_ known: Set<String>, now: Date) {
        history.prune(now)
        for id in Set(history.all.map(\.account)).subtracting(known) { history.forget(id) }
        ranOut.removeAll { !known.contains($0.account) || now.timeIntervalSince($0.at) > 90 * .day }
        try? folder.write(Self.readingsFile, history.all.map { Wire.line($0) }.joined())
        try? folder.write(Self.ranOutFile, ranOut.map { Wire.line($0) }.joined())
    }
}
