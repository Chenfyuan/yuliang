import Foundation
import Security

/// API Key 和同步用的令牌。放在系统的钥匙串里，不写进文件，也不同步到 iCloud。
public protocol SecretStore: Sendable {
    func read(_ name: String) -> String?
    /// 空文字表示删除。
    func save(_ name: String, _ value: String) throws
}

public struct Keychain: SecretStore {
    private let service: String

    public init(service: String = "yuanque") { self.service = service }

    private func query(_ name: String) -> [String: Any] {
        [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service, kSecAttrAccount as String: name]
    }

    public func read(_ name: String) -> String? {
        var query = query(name)
        query[kSecReturnData as String] = true
        var found: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &found) == errSecSuccess, let data = found as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }

    public func save(_ name: String, _ value: String) throws {
        SecItemDelete(query(name) as CFDictionary)
        guard !value.isEmpty else { return }
        var item = query(name)
        item[kSecValueData as String] = Data(value.utf8)
        item[kSecAttrLabel as String] = "Yuanque"
        #if os(iOS)
        // 锁屏后后台刷新和小组件也要读得到，但不离开这台手机
        item[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        #endif
        let status = SecItemAdd(item as CFDictionary, nil)
        guard status == errSecSuccess else { throw ApiError(Int(status), L("钥匙串存不进去：\(SecCopyErrorMessageString(status, nil) as String? ?? "\(status)")")) }
    }
}

/// 读过一次就记住，免得每几分钟问一次钥匙串。
public final class CachedSecrets: SecretStore, @unchecked Sendable {
    private let store: any SecretStore
    private let lock = NSLock()
    private var known: [String: String?] = [:]

    public init(_ store: any SecretStore = Keychain()) { self.store = store }

    public func read(_ name: String) -> String? {
        lock.withLock {
            if let value = known[name] { return value }
            let value = store.read(name)
            known[name] = .some(value)
            return value
        }
    }

    public func save(_ name: String, _ value: String) throws {
        let value = value.trimmingCharacters(in: .whitespacesAndNewlines)
        if value.contains(where: { $0.isWhitespace || "\"'\\".contains($0) }) { throw ApiError(0, L("不能有空格或引号")) }
        try lock.withLock {
            try store.save(name, value)
            known[name] = .some(value.isEmpty ? nil : value)
        }
    }
}
