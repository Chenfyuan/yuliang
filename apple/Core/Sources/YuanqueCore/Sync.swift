import Foundation

/// 同步格式和连接方式，照仓库里的 docs/同步.md 做。改格式先改那一页。
public struct DeviceInfo: Codable, Hashable, Sendable {
    public var name: String
    public var os: String
    public var seenAt: Date?

    public init(name: String, os: String, seenAt: Date? = nil) { (self.name, self.os, self.seenAt) = (name, os, seenAt) }

    public var system: String {
        switch os {
        case "windows": "Windows"
        case "mac": "Mac"
        case "linux": "Linux"
        case "server": L("你自己的后端")
        default: ""
        }
    }
}

/// 某台电脑正在跟踪的一个账户，同步时的写法。
public struct SyncAccount: Codable, Hashable, Sendable {
    public var id: String
    public var provider: Provider
    public var name: String?
    public var plan: String?
    public var trouble: Trouble?
    /// 是哪台电脑，只在读的时候有。
    public var from: String?

    public init(_ tracked: Tracked, from: String? = nil) {
        (id, provider, name, plan, self.from) = (tracked.id, tracked.key.provider, tracked.key.name, tracked.plan, from)
        trouble = tracked.partial ? nil : tracked.trouble
    }

    public var tracked: Tracked { Tracked(id, AccountKey(provider, name), from: from ?? L("电脑"), plan: plan, trouble: trouble) }
}

/// GET /v2/state 的回复。认不出的账户、读数只跳过那一条。
public struct SyncState: Sendable {
    public var name = ""
    public var os = ""
    public var cursor: String?
    public var devices: [DeviceInfo] = []
    public var accounts: [SyncAccount] = []
    public var readings: [Reading] = []
    public var usage: [Spend] = []
    public var ranOut: [RanOut] = []

    public init?(_ data: Data) {
        guard let raw = Wire.decode(Raw.self, from: data) else { return nil }
        (name, os, cursor) = (raw.name ?? "", raw.os ?? "", raw.cursor)
        devices = raw.devices.items
        accounts = raw.accounts.items
        // 认不出的服务，它的数据也一起跳过
        let known = Set(accounts.map(\.id))
        readings = raw.readings.items.filter { $0.source != .sample && known.contains($0.account) }
        usage = raw.usage.items.filter { known.contains($0.account) }
        ranOut = raw.ranOut.items.filter { known.contains($0.account) }
    }

    private struct Raw: Decodable {
        let name: String?, os: String?, cursor: String?
        let devices: Some<DeviceInfo>, accounts: Some<SyncAccount>, readings: Some<Reading>, usage: Some<Spend>, ranOut: Some<RanOut>

        enum CodingKeys: CodingKey { case name, os, cursor, devices, accounts, readings, usage, ranOut }

        init(from decoder: any Decoder) throws {
            let c = try decoder.container(keyedBy: CodingKeys.self)
            name = try? c.decode(String.self, forKey: .name)
            os = try? c.decode(String.self, forKey: .os)
            cursor = try? c.decode(String.self, forKey: .cursor)
            func some<T>(_ key: CodingKeys) -> Some<T> { (try? c.decode(Some<T>.self, forKey: key)) ?? Some(items: []) }
            // 名单每次都是全的，没有就不是圆缺回的，不能当成账户全没了
            guard c.contains(.accounts) else { throw DecodingError.keyNotFound(CodingKeys.accounts, .init(codingPath: [], debugDescription: "")) }
            (devices, accounts, readings, usage, ranOut) = (some(.devices), some(.accounts), some(.readings), some(.usage), some(.ranOut))
        }
    }

    private struct Some<T: Decodable>: Decodable {
        let items: [T]
        init(items: [T]) { self.items = items }
        init(from decoder: any Decoder) throws {
            var list = try decoder.unkeyedContainer()
            var items: [T] = []
            while !list.isAtEnd {
                // 先把这一条整个取出来，认不出也能接着往后读
                let one = try list.superDecoder()
                if let item = try? T(from: one) { items.append(item) }
            }
            self.items = items
        }
    }
}

/// POST /v2/push 的内容：只有数字、时间、套餐名和用户自己起的名字。
public struct SyncPush: Encodable, Sendable {
    public var device: DeviceInfo
    /// 这台电脑现在跟踪的全部账户，不是增量。
    public var accounts: [SyncAccount]
    public var readings: [Reading]?
    public var usage: [Spend]?
    public var ranOut: [RanOut]?

    public init(device: DeviceInfo, accounts: [SyncAccount], readings: [Reading]? = nil, usage: [Spend]? = nil, ranOut: [RanOut]? = nil) {
        (self.device, self.accounts, self.readings, self.usage, self.ranOut) = (device, accounts, readings, usage, ranOut)
    }
}

/// 连着的一个端：电脑自己，或者用户自己搭的后端。token 存进系统的钥匙串，不写进文件。
public struct SyncApi: Sendable {
    private let http: Http
    private let base: URL
    private let token: String?

    public init(_ http: Http, address: URL, token: String?) { (self.http, self.base, self.token) = (http, address, token) }

    public func state(after cursor: String?) async throws -> SyncState {
        var url = base.appending(path: "v2/state")
        if let cursor { url.append(queryItems: [URLQueryItem(name: "after", value: cursor)]) }
        let data = try await call("GET", url)
        guard let state = SyncState(data) else { throw ApiError(0, L("返回的内容认不出来")) }
        return state
    }

    public func push(_ body: SyncPush) async throws { _ = try await call("POST", base.appending(path: "v2/push"), Wire.encode(body)) }

    public struct PairCode: Codable, Sendable {
        public var code: String
        public var expiresAt: Date
    }

    /// 要一个给手机扫的配对码，十分钟内有效，用一次就没了。
    public func pair() async throws -> PairCode {
        let data = try await call("POST", base.appending(path: "v2/pair"), Data("{}".utf8))
        guard let code = Wire.decode(PairCode.self, from: data) else { throw ApiError(0, L("返回的内容认不出来")) }
        return code
    }

    /// 用配对码换这台设备自己的令牌。令牌只出现这一次。给手机用的码只能拿数据，不能推。
    public func claim(code: String, name: String, os: String) async throws -> (token: String, canPush: Bool) {
        struct Claim: Encodable { let code: String, name: String, os: String }
        struct Token: Decodable { let token: String, `for`: String? }
        let data = try await call("POST", base.appending(path: "v2/pair/claim"), Wire.encode(Claim(code: code, name: name, os: os)))
        guard let got = Wire.decode(Token.self, from: data), !got.token.isEmpty else { throw ApiError(0, L("返回的内容认不出来")) }
        return (got.token, got.for == "computer")
    }

    private func call(_ method: String, _ url: URL, _ body: Data? = nil) async throws -> Data {
        let (data, status) = try await http(method, url, token: token, body: body)
        if (200 ..< 300).contains(status) { return data }
        let message = switch status {
        case 401: L("和后端断开了，要重新配对")
        case 404: L("这个地址上没有圆缺后端，或者它太旧了")
        case 410: L("这个码过期了，在电脑上换一个新的")
        default: L("后端出错了（\(status)）")
        }
        throw ApiError(status, message)
    }
}

/// 二维码里的内容：yuanque://pair?v=2&code=…&name=书房电脑&at=…&at=…
public struct PairLink: Equatable, Sendable {
    public var code: String
    public var name: String
    public var addresses: [URL]

    public init(code: String, name: String, addresses: [URL]) { (self.code, self.name, self.addresses) = (code, name, addresses) }

    public init?(_ text: String) {
        guard let parts = URLComponents(string: text.trimmingCharacters(in: .whitespacesAndNewlines)), parts.scheme?.lowercased() == "yuanque", parts.host == "pair",
              let items = parts.queryItems, let code = items.first(where: { $0.name == "code" })?.value, Self.isCode(code) else { return nil }
        // 二维码谁都能做，不安全的地址不连
        let addresses = items.filter { $0.name == "at" }.compactMap { Address.check($0.value ?? "").url }
        guard !addresses.isEmpty else { return nil }
        self.init(code: code.uppercased(), name: items.first { $0.name == "name" }?.value ?? "", addresses: addresses)
    }

    /// 手填的地址和码。码里的空格和短横不算，大小写都行。
    public static func typed(address: String, code: String) -> Result<PairLink, ApiError> {
        let code = code.uppercased().filter { !$0.isWhitespace && $0 != "-" }
        return switch Address.check(address) {
        case let .bad(problem): .failure(ApiError(0, problem))
        case let .ok(url): isCode(code) ? .success(PairLink(code: code, name: "", addresses: [url])) : .failure(ApiError(0, L("配对码是 10 位，没有 0、1、I、O")))
        }
    }

    /// 10 位，不含容易看错的 0、1、I、O。
    public static func isCode(_ text: String) -> Bool {
        text.count == 10 && text.uppercased().allSatisfy { "23456789ABCDEFGHJKLMNPQRSTUVWXYZ".contains($0) }
    }

    public var text: String {
        var parts = URLComponents()
        (parts.scheme, parts.host) = ("yuanque", "pair")
        parts.queryItems = [.init(name: "v", value: "2"), .init(name: "code", value: code), .init(name: "name", value: name)] + addresses.map { .init(name: "at", value: $0.absoluteString) }
        return parts.string ?? ""
    }
}

/// 令牌不能明文走公网：公网地址必须是 https，局域网、.local 和 Tailscale 可以用 http。
public enum Address {
    public enum Result: Equatable {
        case ok(URL)
        case bad(String)

        public var url: URL? { if case let .ok(url) = self { url } else { nil } }
        public var problem: String? { if case let .bad(text) = self { text } else { nil } }
    }

    public static func check(_ text: String) -> Result {
        var text = text.trimmingCharacters(in: .whitespacesAndNewlines)
        while text.hasSuffix("/") { text.removeLast() }
        guard let parts = URLComponents(string: text), let scheme = parts.scheme?.lowercased(), ["http", "https"].contains(scheme), let host = parts.host, !host.isEmpty,
              parts.user == nil, parts.password == nil, parts.query == nil, parts.fragment == nil, let url = parts.url else { return .bad(L("地址不对，要写成 https://example.com 这样")) }
        return scheme == "https" || isPrivate(host) ? .ok(url) : .bad(L("外网的地址要用 https，不然传的内容别人看得到"))
    }

    /// 局域网、Tailscale 和本机。
    public static func isPrivate(_ host: String) -> Bool {
        let host = host.lowercased()
        if host == "localhost" || host.hasSuffix(".ts.net") || host.hasSuffix(".local") { return true }
        let parts = host.split(separator: ".", omittingEmptySubsequences: false)
        let numbers = parts.compactMap { UInt8($0) }
        guard parts.count == 4, numbers.count == 4 else { return false }
        return switch (numbers[0], numbers[1]) {
        case (10, _), (127, _), (192, 168), (172, 16 ... 31), (100, 64 ... 127): true
        default: false
        }
    }
}
