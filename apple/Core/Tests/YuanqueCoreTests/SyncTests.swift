import Foundation
import Testing
@testable import YuanqueCore

@Suite(.chinese) struct SyncTests {
    private let example = URL(filePath: #filePath).deletingLastPathComponent().appending(path: "../../../../docs/sync-example.json")

    /// 用仓库里给各平台共用的那份例子。认不出的服务只跳过那一条。
    @Test func readsTheSharedExample() throws {
        let state = try #require(SyncState(Data(contentsOf: example)))
        #expect(state.name == "书房电脑" && state.os == "windows" && state.cursor == "7f3a:42" && state.devices.map(\.system) == ["Windows", "Mac"])
        #expect(state.accounts.map(\.provider) == [.claudeCode, .claudeCode, .claudeCode, .codex, .kiro, .openRouter] && state.accounts.map(\.name) == [nil, "公司", "公司", nil, nil, nil])
        #expect(state.accounts.map(\.trouble) == [nil, nil, .otherProvider, .signedOut, .failed, nil] && state.accounts[2].from == "公司的 Mac")
        #expect(state.readings.count == 8 && state.usage.map(\.tokens) == [184_320, 9_321, 679, 70_211] && state.ranOut.count == 1)
        #expect(SyncState(Data(#"{"name":"x","accounts":[],"readings":"wrong"}"#.utf8))?.readings == [])
        #expect(SyncState(Data("[]".utf8)) == nil)
    }

    @Test func pairLink() throws {
        let link = PairLink(code: "K7QMR2XW9D", name: "书房电脑", addresses: [URL(string: "http://192.168.1.5:8787")!, URL(string: "http://DESKTOP-ABC.local:8787")!])
        #expect(link.text.hasPrefix("yuanque://pair?v=2&code=K7QMR2XW9D&name=%E4%B9%A6"))
        #expect(PairLink(link.text) == link)
        // 二维码谁都能做，不安全的地址不连
        #expect(PairLink("yuanque://pair?v=2&code=K7QMR2XW9D&at=http://8.8.8.8") == nil)
        for bad in ["https://example.com", "yuanque://pair?code=K7QMR2XW9D", "yuanque://pair?code=0000000000&at=http://10.0.0.1", ""] { #expect(PairLink(bad) == nil) }
    }

    @Test(arguments: [
        ("https://q.example.com", true), ("http://100.101.2.3:8787", true), ("http://192.168.1.5:8787/", true), ("http://box.tail1234.ts.net", true), ("http://localhost:8787", true),
        ("http://q.example.com", false), ("http://8.8.8.8", false), ("q.example.com", false), ("", false), ("ftp://x", false), ("https://user:pass@example.com", false), ("http://10.0.0.1.example.com", false),
    ])
    func addressRules(address: String, ok: Bool) { #expect((Address.check(address).url != nil) == ok) }

    @Test func talksToAnEndpoint() async throws {
        let text = try Data(contentsOf: example)
        let http = Http { request in
            let path = request.url!.path()
            let body = request.httpBody.map { String(decoding: $0, as: UTF8.self) } ?? ""
            if path == "/v2/pair/claim" { return body.contains("K7QMR2XW9D") && body.contains("\"os\":\"ios\"") ? (Data(#"{"token":"t"}"#.utf8), 200) : (Data(), 410) }
            guard request.value(forHTTPHeaderField: "Authorization") == "Bearer t" else { return (Data(), 401) }
            if path == "/v2/state" { return (request.url!.query() == "after=7f3a:42" ? Data(#"{"accounts":[]}"#.utf8) : text, 200) }
            return (Data(#"{"code":"K7QMR2XW9D","expiresAt":"2027-01-01T00:10:00Z"}"#.utf8), 200)
        }
        let address = URL(string: "http://192.168.1.5:8787")!
        let token = try await SyncApi(http, address: address, token: nil).claim(code: "K7QMR2XW9D", name: "我的手机", os: "ios").token
        let api = SyncApi(http, address: address, token: token)
        let state = try await api.state(after: nil)
        #expect(state.readings.count == 8)
        #expect(try await api.state(after: state.cursor).readings.isEmpty)
        #expect(SyncState(Data("{}".utf8)) == nil)
        #expect(try await api.pair().code == "K7QMR2XW9D")
        await #expect(throws: ApiError(401, "和后端断开了，要重新配对")) { _ = try await SyncApi(http, address: address, token: "x").state(after: nil) }
        await #expect(throws: ApiError(410, "这个码过期了，在电脑上换一个新的")) { _ = try await SyncApi(http, address: address, token: nil).claim(code: "2222222222", name: "", os: "ios") }
    }

    /// 推出去的只有数字、时间、套餐名和用户自己起的名字。
    @Test func pushHoldsOnlyNumbers() {
        let push = SyncPush(device: DeviceInfo(name: "我的 Mac", os: "mac"), accounts: [SyncAccount(Tracked(claude, key(claude)!, plan: "Max", problem: "私事"))], readings: [of(claude, .week, 3)], usage: [Spend(claude, hour: now, tokens: 5)])
        let text = String(decoding: Wire.encode(push), as: UTF8.self)
        #expect(text.contains(#""device":{"name":"我的 Mac","os":"mac"}"#) && text.contains(#""hour":"2027-01-15T06:20:00Z""#) && !text.contains("ranOut") && !text.contains("私事"))
    }
}
