import Foundation
import Network
import Testing
@testable import YuanqueCore
@testable import YuanqueHost

/// Mac 让手机来读额度：真的开一个端口，手机那一头用的也是真的同步代码。
@Suite(.serialized) @MainActor struct PorterTests {
    private let bench = Bench()

    private func waitFor(_ check: () -> Bool) async { for _ in 0 ..< 100 where !check() { try? await Task.sleep(for: .milliseconds(50)) } }

    @Test func phoneReadsThisMac() async throws {
        let store = Store(Folder(bench.data), secrets: MemorySecrets())
        store.device = DeviceInfo(name: "书房 Mac", os: "mac")
        let account = Account(.codex, name: "公司"), now = Date(timeIntervalSince1970: Date.now.timeIntervalSince1970.rounded(.down))
        try store.add(account)
        store.take(account.id, Answer([Reading(account.id, .week, at: now - 30, from: .codexLog, usedPercent: 36, resetsAt: now + 99_999)], plan: "Plus"))
        store.configure { ($0.sharing, $0.port) = (true, 0) }
        let porter = Porter(store)
        porter.follow()
        await waitFor { porter.port != nil }
        let port = try #require(porter.port), here = URL(string: "http://127.0.0.1:\(port)")!
        #expect(store.state.config.port == port && port > 0)

        let http = Http(), stranger = SyncApi(http, address: here, token: "yq_nobody")
        await #expect(throws: ApiError.self) { _ = try await stranger.state(after: nil) }
        porter.door.renew()
        let code = try #require(porter.door.code?.text)
        await #expect(throws: ApiError.self) { _ = try await SyncApi(http, address: here, token: nil).claim(code: "2222222222", name: "别人", os: "ios") }

        let phone = Store(Folder(bench.url.appending(path: "phone")), secrets: MemorySecrets())
        #expect(await phone.pair(PairLink(code: code, name: "书房 Mac", addresses: [here]), name: "我的手机", os: "ios") == nil)
        #expect(phone.state.tracked.map(\.key) == [AccountKey(.codex, "公司")] && phone.state.tracked.first?.from == "书房 Mac" && phone.state.tracked.first?.plan == "Plus")
        #expect(phone.state.readings.map(\.usedPercent) == [36] && phone.state.config.ends.first?.os == "mac")
        #expect(porter.door.phones.map(\.name) == ["我的手机"] && porter.door.code == nil)
        #expect(bench.read("data/phones.json")?.contains("yq_") == false)

        // 码只能用一次，手机也不能推
        await #expect(throws: ApiError.self) { _ = try await SyncApi(http, address: here, token: nil).claim(code: code, name: "又一部", os: "ios") }

        store.take(account.id, Answer([Reading(account.id, .week, at: now, from: .codexLog, usedPercent: 40, resetsAt: now + 99_999)]))
        await phone.refreshNow()
        #expect(phone.state.readings.map(\.usedPercent).last == 40)

        // 电脑上断开它，它就再也拿不到；关掉开关，谁都连不上
        porter.door.remove(porter.door.phones[0].id)
        await phone.refreshNow()
        #expect(phone.ends.values.first?.problem?.isEmpty == false)
        store.configure { $0.sharing = false }
        porter.follow()
        #expect(porter.port == nil)
        // 有自己的后端时手机直接连后端，这台 Mac 不听
        store.configure { ($0.sharing, $0.ends) = (true, [End(name: "后端", addresses: [URL(string: "https://quota.example.com")!])]) }
        porter.follow()
        #expect(porter.port == nil && porter.door.code == nil)
    }

    /// 码里的空格、短横和大小写都不算；没说名字的不理。
    @Test func forgivingCode() throws {
        let door = PhoneDoor(Store(Folder(bench.data), secrets: MemorySecrets()))
        door.renew()
        let code = try #require(door.code?.text).lowercased(), typed = code.prefix(5) + " - " + code.dropFirst(5)
        #expect(door.answer(Request(method: "POST", path: "/v2/pair/claim", body: Data(#"{"code":"\#(typed)","name":" \n"}"#.utf8))).status == 400)
        #expect(door.answer(Request(method: "POST", path: "/v2/pair/claim", body: Data(#"{"code":"\#(typed)","name":"我的手机"}"#.utf8))).status == 200 && door.phones.map(\.name) == ["我的手机"])
    }

    @Test(arguments: [
        ("192.168.1.5", true), ("10.0.0.2", true), ("172.20.10.3", true), ("100.101.2.3", true), ("127.0.0.1", true),
        ("8.8.8.8", false), ("172.32.0.1", false), ("100.128.0.1", false), ("169.254.3.4", false), ("2001:db8::1", false),
    ])
    func onlyAnswersNearbyDevices(from: String, near: Bool) { #expect(Porter.isNear(.hostPort(host: NWEndpoint.Host(from), port: 50000)) == near) }

    @Test func fiveWrongCodesVoidIt() {
        let door = PhoneDoor(Store(Folder(bench.data), secrets: MemorySecrets()))
        door.renew()
        for _ in 0 ..< 5 { #expect(door.answer(Request(method: "POST", path: "/v2/pair/claim", body: Data(#"{"code":"2222222222","name":"x","os":"ios"}"#.utf8))).status == 410) }
        #expect(door.code == nil)
        #expect(door.answer(Request(method: "GET", path: "/v2/state")).status == 401 && door.answer(Request(method: "GET", path: "/healthz")).status == 200)
    }

    @Test func requests() {
        func read(_ text: String) -> Request.Progress { Request.read(Data(text.utf8)) }
        #expect(read("GET /v2/state?after=a%3A1 HTTP/1.1\r\nHost: x\r\nAuthorization: Bearer yq_1\r\n\r\n") == .done(Request(method: "GET", path: "/v2/state", query: ["after": "a:1"], token: "yq_1")))
        #expect(read("POST /p HTTP/1.1\r\nContent-Length: 4\r\n\r\nab") == .more && read("GET / HTTP/1.1\r\n") == .more)
        #expect(read("POST /p HTTP/1.1\r\nContent-Length: 2\r\n\r\nabcd") == .done(Request(method: "POST", path: "/p", body: Data("ab".utf8))))
        #expect(read("nonsense\r\n\r\n") == .bad && read("POST / HTTP/1.1\r\nContent-Length: 999999\r\n\r\n") == .bad && read("POST / HTTP/1.1\r\nTransfer-Encoding: gzip\r\n\r\n") == .bad)
        // 有的客户端分段发
        let chunked = "POST /p HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\n"
        #expect(read(chunked + "2\r\nab\r\n3;x=1\r\ncde\r\n0\r\n\r\n") == .done(Request(method: "POST", path: "/p", body: Data("abcde".utf8))))
        #expect(read(chunked + "2\r\nab\r\n3\r\ncd") == .more && read(chunked) == .more && read(chunked + "zz\r\n") == .bad && read(chunked + "-1\r\n") == .bad)
    }
}
