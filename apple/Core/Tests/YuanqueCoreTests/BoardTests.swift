import Foundation
import Testing
@testable import YuanqueCore

@Suite struct BoardTests {
    private func sample(switched: Bool = false, offline: Bool = false, onPhone: Bool = false) -> Board {
        Board(Sample.state(now, switched: switched, offline: offline), now: now, zone: singapore, onPhone: onPhone)
    }

    @Test func sampleLooksLikeTheDesign() {
        let b = sample()
        #expect(b.headline.title.hasPrefix("Claude Code 还能用") && b.headline.detail.hasSuffix("中间先换 Codex。"))
        #expect(b.tools.map(\.short) == ["22%", "64%", "41%"] && b.balances.map(\.short) == ["$12.40", "¥36.80"])
        #expect(b.tools.map(\.mood) == [.caution, .normal, .normal])
        #expect(b.tools.map(\.line) == ["每周剩 61%", "5 小时剩 88%", "剩 410，共 1,000"])
        #expect(b.tools[0].about == "Max 套餐，刚刚更新" && b.focus?.account == claude && b.troubles.isEmpty)
        #expect(b.accounts.allSatisfy(\.hasData))
        #expect(Trend.Chart(Sample.state(now), b.tools[0], now: now, zone: singapore)?.title == "5 小时额度，过去 12 小时")
    }

    @Test func switchedProviderKeepsTheLastNumbers() {
        let b = sample(switched: true)
        #expect(b.headline.title == "先用 Codex，每周额度还剩 64%" && b.tools.map(\.account) == [codex, kiro, claude])
        #expect(b.troubles.map(\.title) == ["Claude Code 正在用其他供应商"] && b.tools[2].mood == .old && b.tools[2].updated == "上次读到：今天 14:19")
        #expect(sample(switched: true, onPhone: true).troubles[0].text == "你的订阅额度没丢，只是暂时问不到。在电脑上切回官方登录，几分钟内就会恢复。")
    }

    @Test func phoneSaysWhenTheComputerWentQuiet() {
        let b = sample(offline: true, onPhone: true)
        #expect(b.headline.lines == ["书房电脑", "3 小时没有消息"] && b.headline.detail == "下面是 11:17 读到的数字，现在可能变了。")
        #expect(b.troubles.map(\.text) == ["电脑一上线就会自动更新。OpenRouter 和 DeepSeek 由手机直接查，不受影响。"])
        #expect(b.tools.allSatisfy { $0.mood == .old } && b.balances.allSatisfy { !$0.unreadable })
    }

    /// 没数据的账户要说明原因，没装的工具不占地方，藏起来的只在概览里不出现。
    @Test func accountsSayWhatIsMissing() {
        var state = AppState(config: Config(accounts: [claude, codex]))
        state.readings = [of(codex, .fiveHour, 0, in: hours(5))]
        func cards(_ s: AppState, _ later: TimeInterval = 0) -> [AccountCard] { Board(s, now: now + later).accounts }
        #expect(cards(state).map(\.account) == [codex])
        state.links[claude] = Link(problem: "没找到官方的终端版", missing: true)
        #expect(cards(state).map(\.account) == [codex])
        state.links[claude] = Link(problem: "Claude Code 还没登录")
        #expect(cards(state).first?.note == "Claude Code 还没登录。")
        // 有新读数时不提旧毛病，读数旧了才算读不到；只是没有命令、还有日志可看的不算
        state.links = [codex: Link(problem: "codex 没有回应")]
        #expect(!cards(state)[0].unreadable && cards(state, hours(1))[0].unreadable)
        state.links[codex]?.partial = true
        #expect(!cards(state, hours(1))[0].unreadable)
        state.config.show(codex, false)
        #expect(cards(state).count == 1 && Board(state, now: now).tools.isEmpty)
        state.config.track(codex, false)
        #expect(state.config.accounts == [claude] && state.config.hidden.isEmpty)
    }

    /// 小组件拿到的是存下来的一份，算出来要和主程序一样。
    @Test func snapshotGivesTheSameAnswer() throws {
        var state = Sample.state(now)
        state.links[claude]?.fix = Fix(button: "登录", title: "", explain: "", command: "x")
        let data = Wire.encode(state.snapshot(now))
        #expect(String(decoding: data, as: UTF8.self).contains(#""CLAUDE_CODE":{"#))
        let copy = try #require(Wire.decode(AppState.self, from: data))
        let (a, b) = (Board(state, now: now, zone: singapore), Board(copy, now: now, zone: singapore))
        #expect(a.headline == b.headline && a.ahead == b.ahead && a.tools == b.tools && a.balances == b.balances)
        #expect(data.count < 20_000)
    }

    @Test func oldConfigStillLoads() {
        let config = Wire.decode(Config.self, from: Data(#"{"accounts":["CODEX","CLAUDE_CODE#公司"],"look":"DARK","later":1}"#.utf8))
        #expect(config?.accounts == [codex, AccountID(.claudeCode, "公司")] && config?.look == .dark && config?.alerts == true)
        #expect(Wire.decode(Config.self, from: Data("broken".utf8)) == nil)
    }
}
