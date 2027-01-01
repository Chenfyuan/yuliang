import Foundation
@testable import YuanqueCore
@testable import YuanqueHost

/// 每个测试一个自己的文件夹，用假的官方程序，不碰这台电脑上真的。
final class Bench: Sendable {
    let url = FileManager.default.temporaryDirectory.appending(path: "yuanque-test-\(UUID().uuidString)")
    var data: URL { url.appending(path: "data") }

    init() { try! FileManager.default.createDirectory(at: url.appending(path: "data"), withIntermediateDirectories: true) }
    deinit { try? FileManager.default.removeItem(at: url) }

    /// 放一个假程序。
    @discardableResult func tool(_ name: String, _ script: String) -> Launch {
        let file = write("bin/\(name)", "#!/bin/sh\n" + script)
        try! FileManager.default.setAttributes([.posixPermissions: 0o755], ofItemAtPath: file.path)
        return Launch(file.path)
    }

    @discardableResult func write(_ name: String, _ text: String) -> URL {
        let file = url.appending(path: name)
        try! FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
        try! Data(text.utf8).write(to: file)
        return file
    }

    func read(_ name: String) -> String? { try? String(contentsOf: url.appending(path: name), encoding: .utf8) }
    func exists(_ name: String) -> Bool { FileManager.default.fileExists(atPath: url.appending(path: name).path) }

    var official: Official {
        let bin = url.appending(path: "bin")
        return Official(data: data, find: { name in
            let path = bin.appending(path: name).path
            return FileManager.default.isExecutableFile(atPath: path) ? Launch(path) : nil
        })
    }
}

final class MemorySecrets: SecretStore, @unchecked Sendable {
    private let lock = NSLock()
    private var values: [String: String] = [:]
    func read(_ name: String) -> String? { lock.withLock { values[name] } }
    func save(_ name: String, _ value: String) throws { lock.withLock { values[name] = value.isEmpty ? nil : value } }
}
