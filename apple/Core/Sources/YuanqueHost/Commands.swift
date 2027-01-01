#if os(macOS)
import Foundation
import YuanqueCore

/// 怎么启动一个命令。
public struct Launch: Sendable, Equatable {
    public var file: String
    public var arguments: [String] = []
    /// 在平时的环境变量上改哪几个，值是 nil 的去掉。
    public var environment: [String: String?] = [:]
    public var folder: String?

    public init(_ file: String, _ arguments: [String] = [], environment: [String: String?] = [:], folder: String? = nil) {
        (self.file, self.arguments, self.environment, self.folder) = (file, arguments, environment, folder)
    }

    public func with(_ more: String...) -> Launch {
        var copy = self
        copy.arguments += more
        return copy
    }

    /// 写进终端里给人看、给人运行的样子。
    public func typed(_ rest: String) -> String {
        let changes = environment.sorted { $0.key < $1.key }
        let without = changes.filter { $0.value == nil }.map { "-u \($0.key)" }
        let with = changes.compactMap { name, value in value.map { "\(name)=\(Self.quote($0))" } }
        return (without.isEmpty ? with : ["env"] + without + with).joined(separator: " ").appending(changes.isEmpty ? "" : " ") + "\(Self.quote(file)) \(rest)"
    }

    static func quote(_ text: String) -> String {
        text.allSatisfy { $0.isASCII && ($0.isLetter || $0.isNumber || "/._-~".contains($0)) } ? text : "'" + text.replacing("'", with: "'\\''") + "'"
    }
}

public struct Output: Sendable, Equatable {
    public var code: Int32
    public var out: String
    public var err: String
}

public enum Commands {
    /// 从访达打开的 App 拿不到终端里的 PATH，所以补上常见的安装位置，再问一次你的登录 shell。
    static let common: [String] = {
        let home = NSHomeDirectory()
        let node = (try? FileManager.default.contentsOfDirectory(atPath: "\(home)/.nvm/versions/node"))?.sorted { $0.compare($1, options: .numeric) == .orderedDescending } ?? []
        return ["\(home)/.local/bin", "/opt/homebrew/bin", "/usr/local/bin", "\(home)/.bun/bin", "\(home)/.volta/bin", "\(home)/.cargo/bin", "\(home)/.npm-global/bin", "\(home)/Library/pnpm"]
            + node.map { "\(home)/.nvm/versions/node/\($0)/bin" }
    }()

    private static let lock = NSLock()
    nonisolated(unsafe) private static var shellPath: (read: Date, folders: [String])?

    /// 启动登录 shell 要一点时间，而且会跑你的启动脚本，所以一小时内只问一次。
    private static var fromShell: [String] {
        lock.withLock {
            if let shellPath, Date.now.timeIntervalSince(shellPath.read) < .hour { return shellPath.folders }
            let shell = ProcessInfo.processInfo.environment["SHELL"] ?? "/bin/zsh"
            let output = runNow(Launch(shell, ["-lic", "/usr/bin/env"]), timeout: 10, path: nil)?.out ?? ""
            let path = output.split(whereSeparator: \.isNewline).last { $0.hasPrefix("PATH=") }?.dropFirst(5) ?? ""
            let folders = path.split(separator: ":").map(String.init)
            shellPath = (.now, folders)
            return folders
        }
    }

    /// 用户刚装了东西，下次要重新问。
    static func forgetShell() { lock.withLock { shellPath = nil } }

    static func searchPath(askShell: Bool) -> [String] {
        let own = (ProcessInfo.processInfo.environment["PATH"] ?? "").split(separator: ":").map(String.init)
        // 问过的就记着，用 npm 装的命令自己也要在 PATH 里找 node
        let shell = askShell ? fromShell : lock.withLock { shellPath?.folders ?? [] }
        return (own + common + shell).reduce(into: []) { if !$0.contains($1) { $0.append($1) } }
    }

    /// 先看常见的位置，都没有才去问 shell。
    public static func find(_ name: String) -> Launch? {
        for askShell in [false, true] {
            for folder in searchPath(askShell: askShell) where FileManager.default.isExecutableFile(atPath: "\(folder)/\(name)") {
                var isFolder: ObjCBool = false
                if FileManager.default.fileExists(atPath: "\(folder)/\(name)", isDirectory: &isFolder), !isFolder.boolValue { return Launch("\(folder)/\(name)") }
            }
        }
        return nil
    }

    private static func process(_ launch: Launch, path: [String]?) -> Process {
        let process = Process()
        process.executableURL = URL(filePath: launch.file)
        process.arguments = launch.arguments
        process.currentDirectoryURL = URL(filePath: launch.folder ?? NSHomeDirectory())
        var environment = ProcessInfo.processInfo.environment
        if let path { environment["PATH"] = (path + [URL(filePath: launch.file).deletingLastPathComponent().path]).joined(separator: ":") }
        environment["NO_COLOR"] = "1"
        for (name, value) in launch.environment { environment[name] = value }
        process.environment = environment
        return process
    }

    /// 超时或启动不了返回 nil。
    public static func run(_ launch: Launch, timeout: TimeInterval, input: String? = nil) async -> Output? {
        await background { runNow(launch, timeout: timeout, input: input, path: searchPath(askShell: false)) }
    }

    static func background<T: Sendable>(_ work: @escaping @Sendable () -> T) async -> T {
        await withCheckedContinuation { done in DispatchQueue.global(qos: .utility).async { done.resume(returning: work()) } }
    }

    private static func runNow(_ launch: Launch, timeout: TimeInterval, input: String? = nil, path: [String]?) -> Output? {
        let errors = Pipe()
        let errorText = Box<Data>(Data())
        return session(launch, timeout: timeout, errors: errors, path: path) { dialog in
            let read = DispatchGroup()
            DispatchQueue.global(qos: .utility).async(group: read) { errorText.value = (try? errors.fileHandleForReading.readToEnd()) ?? Data() }
            // 边写边读，不然两头的管道都满了就互相等着
            DispatchQueue.global(qos: .utility).async(group: read) {
                if let input { dialog.send(input) }
                dialog.finish()
            }
            let out = dialog.rest()
            _ = read.wait(timeout: .now() + 2)
            guard let code = dialog.exitCode() else { return nil }
            return Output(code: code, out: String(decoding: out, as: UTF8.self), err: String(decoding: errorText.value, as: UTF8.self))
        } ?? nil
    }

    /// 和一个程序一问一答，到时间就结束它，读的那头会收到结尾。启动不了返回 nil。
    static func talk<T: Sendable>(_ launch: Launch, timeout: TimeInterval, _ body: @escaping @Sendable (Dialog) -> T) async -> T? {
        await background { session(launch, timeout: timeout, errors: nil, path: searchPath(askShell: false), body) }
    }

    private static func session<T>(_ launch: Launch, timeout: TimeInterval, errors: Pipe?, path: [String]?, _ body: (Dialog) -> T) -> T? {
        // 对方先退出时，往里写会收到 SIGPIPE，不忽略的话整个 App 会跟着退出
        signal(SIGPIPE, SIG_IGN)
        let process = process(launch, path: path)
        let (input, output) = (Pipe(), Pipe())
        (process.standardInput, process.standardOutput, process.standardError) = (input, output, errors ?? FileHandle.nullDevice)
        do { try process.run() } catch { return nil }
        let late = Box(false)
        // 它自己可能又开了别的程序，连着一起结束
        let pid = process.processIdentifier, target = getpgid(pid) == pid ? -pid : pid
        let limit = DispatchWorkItem {
            late.value = true
            kill(target, SIGTERM)
            DispatchQueue.global().asyncAfter(deadline: .now() + 2) { if process.isRunning { kill(target, SIGKILL) } }
        }
        DispatchQueue.global().asyncAfter(deadline: .now() + timeout, execute: limit)
        defer {
            limit.cancel()
            if process.isRunning { kill(target, SIGTERM) }
        }
        return body(Dialog(process, input.fileHandleForWriting, output.fileHandleForReading, late))
    }

    final class Box<T>: @unchecked Sendable {
        private let lock = NSLock()
        private var stored: T
        init(_ value: T) { stored = value }
        var value: T {
            get { lock.withLock { stored } }
            set { lock.withLock { stored = newValue } }
        }
    }

    /// 和一个正在运行的程序之间的输入输出。读只在一个线程上，写可以在另一个。
    final class Dialog: @unchecked Sendable {
        private let process: Process, input: FileHandle, output: FileHandle, late: Box<Bool>
        private var held = Data()

        init(_ process: Process, _ input: FileHandle, _ output: FileHandle, _ late: Box<Bool>) { (self.process, self.input, self.output, self.late) = (process, input, output, late) }

        func send(_ text: String) { try? input.write(contentsOf: Data(text.utf8)) }
        func finish() { try? input.close() }

        func rest() -> Data {
            defer { held = Data() }
            return held + ((try? output.readToEnd()) ?? Data())
        }

        /// 一行，不含换行。对方退出或者到时间了返回 nil。
        func line() -> String? {
            while true {
                if let end = held.firstIndex(of: 10) {
                    let line = held[held.startIndex ..< end]
                    held = Data(held[(end + 1)...])
                    return String(decoding: line, as: UTF8.self)
                }
                guard more() else { return nil }
            }
        }

        /// 一条前面写着 Content-Length 的消息。
        func message() -> String? {
            var length: Int?
            while let header = line()?.trimmingCharacters(in: .whitespacesAndNewlines) {
                if header.isEmpty {
                    guard let length else { continue }
                    while held.count < length { guard more() else { return nil } }
                    let body = held.prefix(length)
                    held = Data(held.dropFirst(length))
                    return String(decoding: body, as: UTF8.self)
                }
                if header.lowercased().hasPrefix("content-length:") { length = Int(header.dropFirst(15).trimmingCharacters(in: .whitespaces)).flatMap { (0 ... 10_000_000).contains($0) ? $0 : nil } }
            }
            return nil
        }

        private func more() -> Bool {
            let data = output.availableData
            held += data
            return !data.isEmpty
        }

        /// 等它退出。被我们掐掉的返回 nil。
        func exitCode() -> Int32? {
            process.waitUntilExit()
            return late.value ? nil : process.terminationStatus
        }
    }
}
#endif
