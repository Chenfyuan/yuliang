import Foundation
import Testing
@testable import YuanqueCore

@Suite(.chinese) struct BoardTests {
    private func sample(switched: Bool = false, offline: Bool = false, onPhone: Bool = false) -> Board {
        Board(Sample.state(now, onPhone: onPhone, switched: switched, offline: offline), now: now, zone: singapore, onPhone: onPhone)
    }

    @Test func sampleLooksLikeTheDesign() {
        let b = sample()
        #expect(b.headline.title.hasPrefix("Claude Code 还能用") && b.headline.detail.hasSuffix("中间先换 Codex。"))
        #expect(b.tools.map(\.short) == ["22%", "64%", "41%"] && b.balances.map(\.short) == ["$12.40", "¥36.80"])
        #expect(b.tools.map(\.mood) == [.caution, .normal, .normal])
        #expect(b.tools.map(\.line) == ["每周剩 61%", "5 小时剩 88%", "剩 410，共 1,000"])
        #expect(b.tools[0].about == "Max 套餐，刚刚更新" && b.focus?.account == key(claude) && b.notices.isEmpty)
        #expect(b.accounts.allSatisfy(\.hasData))
        #expect(Trend.Chart(Sample.state(now), b.tools[0], now: now, zone: singapore)?.title == "5 小时额度，过去 12 小时")
    }

    @Test func switchedProviderKeepsTheLastNumbers() {
        let b = sample(switched: true)
        #expect(b.headline.title == "先用 Codex，每周额度还剩 64%" && b.tools.map(\.account) == [key(codex), key(kiro), key(claude)])
        #expect(b.notices.map(\.title) == ["Claude Code 正在用其他供应商"] && b.tools[2].mood == .old && b.tools[2].updated == "上次读到：今天 14:19")
        #expect(sample(switched: true, onPhone: true).notices[0].text == "你的订阅额度没丢，只是暂时问不到。在“书房电脑”上切回官方登录就恢复。")
    }

    @Test func phoneSaysWhenTheComputerWentQuiet() {
        let b = sample(offline: true, onPhone: true)
        #expect(b.headline.lines == ["书房电脑", "3 小时没有消息"] && b.headline.detail == "下面是 11:17 读到的数字，现在可能变了。")
        #expect(b.notices.map(\.text) == ["电脑一上线就会自动更新。OpenRouter、DeepSeek 由手机直接查，不受影响。"])
        #expect(b.tools.allSatisfy { $0.mood == .old } && b.balances.allSatisfy { !$0.unreadable })
    }

    /// 没数据的账户要说明原因，没装的工具不占地方，藏起来的只在概览里不出现。
    @Test func accountsSayWhatIsMissing() {
        var state = AppState(config: Config(accounts: [Account(.claudeCode, id: claude), Account(.codex, id: codex)]))
        state.readings = [of(codex, .fiveHour, 0, in: hours(5))]
        func cards(_ s: AppState, _ later: TimeInterval = 0) -> [AccountCard] { Board(s, now: now + later).accounts }
        #expect(cards(state).map(\.account) == [key(codex)])
        state.tracked[0] = Tracked(claude, key(claude)!, trouble: .notInstalled, problem: "没找到官方的终端版")
        #expect(cards(state).map(\.account) == [key(codex)])
        state.tracked[0] = Tracked(claude, key(claude)!, trouble: .signedOut, problem: "Claude Code 还没登录")
        #expect(cards(state).first?.note == "Claude Code 还没登录。")
        // 一时问不到、又有新读数时不提，读数旧了才算读不到；只是没有命令、还有日志可看的不算
        state.tracked[1] = Tracked(codex, key(codex)!, trouble: .failed, problem: "codex 没有回应")
        #expect(!cards(state)[1].unreadable && cards(state, hours(1))[1].unreadable)
        state.tracked[1].partial = true
        #expect(!cards(state, hours(1))[1].unreadable)
        // 没登录这种一问就知道，不用等
        state.tracked[1] = Tracked(codex, key(codex)!, trouble: .signedOut)
        #expect(cards(state)[1].unreadable)
        state.config.hidden = [codex]
        #expect(cards(state).count == 2 && Board(state, now: now).tools.map(\.account) == [key(claude)])
        state.config.remove(codex)
        #expect(state.config.accounts.map(\.id) == [claude] && state.config.hidden.isEmpty)
    }

    /// 几台电脑上服务和名字都相同的合成一个，只要有一台读得到就不提毛病。
    @Test func sameAccountOnTwoComputersIsOne() throws {
        let example = URL(filePath: #filePath).deletingLastPathComponent().appending(path: "../../../../docs/sync-example.json")
        let sync = try #require(SyncState(Data(contentsOf: example)))
        let now = date("2027-01-01T08:38:30Z")
        var state = AppState(config: Config(), tracked: sync.accounts.map(\.tracked))
        (state.readings, state.devices, state.ranOut) = (sync.readings, sync.devices, sync.ranOut)
        let b = Board(state, now: now, zone: singapore, onPhone: true)
        #expect(b.accounts.map(\.title) == ["Claude Code", "Claude Code · 公司", "Codex", "Kiro", "OpenRouter"])
        #expect(b.accounts[1].short == "87%" && b.accounts[1].plan == "Team" && !b.accounts[1].unreadable && b.accounts[1].trouble == nil)
        #expect(b.accounts[2].unreadable && b.accounts[3].trouble?.trouble == .failed)
        #expect(b.notices.map(\.text) == ["要在“书房电脑”上重新登录。", "会自动再试。"])
        let usage = UsageReport(sync.usage, state.names, .today, now: now, zone: singapore)
        #expect(usage.accounts.map(\.title) == ["Claude Code", "Claude Code · 公司", "Codex"] && usage.total == 184_320 + 9_321 + 679 + 70_211)
    }

    /// 小组件拿到的是存下来的一份，算出来要和主程序一样。
    @Test func snapshotGivesTheSameAnswer() throws {
        var state = Sample.state(now)
        state.tracked[0].fix = Fix(button: "登录", title: "", explain: "", command: "x")
        let data = Wire.encode(state.snapshot(now))
        let copy = try #require(Wire.decode(AppState.self, from: data))
        let (a, b) = (Board(state, now: now, zone: singapore), Board(copy, now: now, zone: singapore))
        #expect(a.headline == b.headline && a.ahead == b.ahead && a.tools == b.tools && a.balances == b.balances)
        #expect(data.count < 30_000)
    }

    @Test func configAndNames() {
        let config = Wire.decode(Config.self, from: Data(#"{"accounts":[{"id":"a","provider":"CODEX"},{"id":"b","provider":"MINIMAX","name":"公司","region":"CN"}],"look":"DARK","later":1}"#.utf8))
        #expect(config?.accounts.map(\.key.title) == ["Codex", "MiniMax · 公司"] && config?.look == .dark && config?.alerts == true)
        #expect(Wire.decode(Config.self, from: Data("broken".utf8)) == nil)
        let have = [Account(.codex, name: "公司")]
        #expect(Account.problem(with: " 公司 ", for: .codex, among: have) != nil && Account.problem(with: "公司", for: .claudeCode, among: have) == nil)
        #expect(Account.problem(with: "", for: .codex, among: []) != nil && Account.problem(with: "一二三四五六七八九十十一二", for: .codex, among: []) != nil)
        #expect(Account.newID().count == 10 && Account.newID() != Account.newID())
    }
}
