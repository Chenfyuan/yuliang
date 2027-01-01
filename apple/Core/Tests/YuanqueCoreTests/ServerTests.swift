import Foundation
import Testing
@testable import YuanqueCore

private func setting(_ name: String) -> String? { ProcessInfo.processInfo.environment[name].flatMap { $0.isEmpty ? nil : $0 } }

/// 和真的后端对一遍：电脑配对、推数据、给手机要码，手机再用那个码连上。
/// 要先跑起 server/，把地址和 yuanque-server pair computer 打印的码放进环境变量。
@Suite(.enabled(if: setting("YUANQUE_SERVER") != nil), .chinese) @MainActor struct ServerTests {
    private func store(_ secrets: MemoryKeys = MemoryKeys()) -> Store { Store(Folder(FileManager.default.temporaryDirectory.appending(path: "yuanque-\(UUID().uuidString)")), secrets: secrets) }

    @Test func computerAndPhone() async throws {
        let address = setting("YUANQUE_SERVER")!, code = try #require(setting("YUANQUE_CODE"))
        let computer = store()
        computer.device = DeviceInfo(name: "测试的 Mac", os: "mac")
        #expect(await computer.pair(try PairLink.typed(address: address, code: "2222222222").get(), name: "Mac", os: "mac") == "这个码过期了，在后端上换一个新的")
        #expect(await computer.pair(try PairLink.typed(address: address, code: code.lowercased()).get(), name: "Mac", os: "mac") == nil)
        let end = try #require(computer.state.config.ends.first)
        #expect(end.os == "server" && !end.name.isEmpty)

        let account = Account(.claudeCode, name: "公司"), now = Date(timeIntervalSince1970: (Date.now.timeIntervalSince1970).rounded(.down))
        try computer.add(account)
        computer.take(account.id, Answer([Reading(account.id, .fiveHour, at: now - 60, from: .officialApi, usedPercent: 42, resetsAt: now + 7200), Reading(account.id, .week, at: now - 60, from: .officialApi, usedPercent: 10.5, resetsAt: now + 400_000)], plan: "Max"))
        computer.count([Spend(account.id, hour: Date(timeIntervalSince1970: (now.timeIntervalSince1970 / 3600).rounded(.down) * 3600), tokens: 1234)])
        await computer.refreshNow()
        #expect(computer.ends[end.id]?.problem == nil)

        let link = try await computer.invite(end.id)
        #expect(PairLink(link.text) == link)
        let phone = store()
        #expect(await phone.pair(link, name: "测试的手机", os: "ios") == nil)
        #expect(phone.state.tracked.map(\.key) == [AccountKey(.claudeCode, "公司")] && phone.state.tracked.first?.from == "测试的 Mac" && phone.state.tracked.first?.plan == "Max")
        #expect(phone.state.readings.map(\.usedPercent).sorted { $0! < $1! } == [10.5, 42] && phone.spends.map(\.tokens) == [1234])
        #expect(Board(phone.state, now: .now, onPhone: true).tools.first?.main?.leftText == "58%")

        // 电脑上又用了一点，手机下一次只拿新的；移除了，手机上也跟着没了
        computer.take(account.id, Answer([Reading(account.id, .fiveHour, at: now, from: .officialApi, usedPercent: 50, resetsAt: now + 7200)]))
        await computer.refreshNow()
        await phone.refreshNow()
        #expect(Board(phone.state, now: .now, onPhone: true).tools.first?.main?.leftText == "50%")
        computer.remove(account.id)
        await computer.refreshNow()
        await phone.refreshNow()
        #expect(phone.state.tracked.isEmpty && phone.state.readings.isEmpty)
    }
}

final class MemoryKeys: SecretStore, @unchecked Sendable {
    private let lock = NSLock()
    private var values: [String: String] = [:]
    func read(_ name: String) -> String? { lock.withLock { values[name] } }
    func save(_ name: String, _ value: String) throws { lock.withLock { values[name] = value.isEmpty ? nil : value } }
}
