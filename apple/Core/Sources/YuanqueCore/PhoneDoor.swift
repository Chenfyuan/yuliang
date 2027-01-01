import CryptoKit
import Foundation
import Observation

/// 配对过的一部手机。令牌只在配对时给它一次，这里只记它的哈希。
public struct PairedPhone: Codable, Equatable, Sendable, Identifiable {
    public let id: String
    public var name: String
    public var os: String
    var hash: String
    /// 上次来拿是什么时候。
    public var seenAt: Date?
}

/// 电脑给手机看额度的那一头，接口见 docs/同步.md。这里只管规矩：谁能看，给什么；收发由 Host 那边做。
@MainActor @Observable public final class PhoneDoor {
    public private(set) var phones: [PairedPhone]
    /// 二维码里的码，过期了是空的。
    public private(set) var code: (text: String, until: Date)?

    @ObservationIgnored private let store: Store
    @ObservationIgnored private var misses = 0
    /// 每次打开都换一个，手机拿着旧游标来就给它全部。
    @ObservationIgnored private let run = Account.newID()

    public init(_ store: Store) {
        self.store = store
        phones = store.folder.read("phones.json").flatMap { Wire.decode([PairedPhone].self, from: Data($0.utf8)) } ?? []
    }

    /// 换一个新的配对码，十分钟内有效，用一次就没了。
    public func renew(_ now: Date = .now) {
        (code, misses) = ((String((0 ..< 10).map { _ in "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".randomElement()! }), now + 10 * .minute), 0)
    }

    public func forget() { code = nil }

    public func remove(_ id: String) {
        phones.removeAll { $0.id == id }
        save()
    }

    /// 收到的字节凑成一个请求了就回答，还不够就是空的。
    public func answer(_ bytes: Data) -> Data? {
        switch Request.read(bytes) {
        case .more: nil
        case .bad: Reply(status: 400).data
        case let .done(request): answer(request).data
        }
    }

    func answer(_ request: Request, now: Date = .now) -> Reply {
        switch (request.method, request.path) {
        case ("GET", "/healthz"): return Reply(status: 200, body: Data("ok".utf8), isJSON: false)
        case ("POST", "/v2/pair/claim"): return claim(request.body, now)
        default: break
        }
        guard let token = request.token, let place = phones.firstIndex(where: { $0.hash == Self.hash(token) }) else { return Reply(status: 401) }
        // 手机开着时每分钟来一次，不用每次都写盘
        if phones[place].seenAt.map({ now.timeIntervalSince($0) >= 5 * .minute }) ?? true {
            phones[place].seenAt = now
            save()
        }
        switch (request.method, request.path) {
        case ("GET", "/v2/state"): return Reply(status: 200, body: state(after: request.query["after"], now))
        // 手机只能看
        case ("POST", "/v2/push"), ("POST", "/v2/pair"): return Reply(status: 403)
        default: return Reply(status: 404)
        }
    }

    private func claim(_ body: Data, _ now: Date) -> Reply {
        struct Claim: Decodable { let code: String, name: String, os: String? }
        guard let claim = Wire.decode(Claim.self, from: body) else { return Reply(status: 400) }
        let name = String(String(claim.name.filter { !$0.unicodeScalars.contains { CharacterSet.controlCharacters.contains($0) } }).trimmingCharacters(in: .whitespacesAndNewlines).prefix(60))
        guard !name.isEmpty else { return Reply(status: 400) }
        // 码里的空格和短横不算，大小写都行
        guard let code, code.until > now, claim.code.uppercased().filter({ $0.isASCII && ($0.isLetter || $0.isNumber) }) == code.text else {
            misses += 1
            if misses >= 5 { self.code = nil }
            return Reply(status: 410)
        }
        struct Token: Encodable { let token: String, `for` = "phone" }
        let token = "yq_" + SymmetricKey(size: .bits256).withUnsafeBytes { Data($0) }.base64EncodedString().replacing("+", with: "-").replacing("/", with: "_").replacing("=", with: "")
        self.code = nil
        phones.append(PairedPhone(id: Account.newID(), name: name, os: String((claim.os ?? "").prefix(60)), hash: Self.hash(token), seenAt: now))
        save()
        return Reply(status: 200, body: Wire.encode(Token(token: token)))
    }

    /// 只给这台电脑自己查到的。游标记着到哪一刻为止给过，往前多给十分钟，重复的手机会跳过。
    private func state(after cursor: String?, _ now: Date) -> Data {
        struct State: Encodable {
            let name: String, os: String, cursor: String
            let devices: [DeviceInfo], accounts: [SyncAccount], readings: [Reading], usage: [Spend], ranOut: [RanOut]
        }
        let state = store.state, own = Set(state.config.accounts.map(\.id))
        let accounts = state.tracked.filter { own.contains($0.id) }
        // 账户变了也从头给，新加的那个以前没给过
        let mark = run + String(accounts.map(\.id).sorted().joined().hashValue, radix: 36)
        let parts = cursor?.split(separator: ":") ?? []
        let from = parts.count == 2 && parts[0] == mark ? Int(parts[1]).map { Date(timeIntervalSince1970: Double($0)) - 10 * .minute } ?? .distantPast : .distantPast
        let me = store.device ?? DeviceInfo(name: "Mac", os: "mac")
        return Wire.encode(State(name: me.name, os: me.os, cursor: "\(mark):\(Int(now.timeIntervalSince1970))",
                                 devices: [DeviceInfo(name: me.name, os: me.os, seenAt: now)],
                                 accounts: accounts.map { SyncAccount($0, from: me.name) },
                                 readings: state.readings.filter { own.contains($0.account) && $0.source != .sample && $0.observedAt > from },
                                 // 日志隔一会儿才数一次，往前两天的都可能变
                                 usage: store.spends.filter { own.contains($0.account) && $0.hour > (from == .distantPast ? from : from - 2 * .day) },
                                 // 一个月也没几条，每次都给全
                                 ranOut: state.ranOut.filter { own.contains($0.account) }))
    }

    private func save() { try? store.folder.write("phones.json", Wire.encode(phones)) }

    private static func hash(_ token: String) -> String { SHA256.hash(data: Data(token.utf8)).map { String($0 >> 4, radix: 16) + String($0 & 15, radix: 16) }.joined() }
}
