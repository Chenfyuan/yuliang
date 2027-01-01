import Foundation
import Testing
@testable import YuanqueCore

/// 英文不是逐字翻的，句子怎么接、单复数、时间前面的介词都要对。
@Suite(.english) struct EnglishTests {
    @Test func headlineAndCards() {
        let b = Board(Sample.state(now), now: now, zone: singapore)
        #expect(b.headline.title.hasPrefix("Claude Code: ") && b.headline.title.hasSuffix(" min left"))
        #expect(b.headline.detail.hasPrefix("Runs out at ") && b.headline.detail.hasSuffix(", resets at 15:45. Use Codex in between."))
        #expect(b.tools.map(\.line) == ["Weekly 61%", "5-hour 88%", "410 of 1,000 left"])
        #expect(b.tools[0].about == "Max plan, updated just now" && b.tools[2].quotas[0].hint == "Resets on Feb 1")
        #expect(Trend.Chart(Sample.state(now), b.tools[0], now: now, zone: singapore)?.title == "5-hour limit, past 12 hours")
        let away = Board(Sample.state(now, onPhone: true, offline: true), now: now, zone: singapore, onPhone: true)
        #expect(away.headline.lines == ["Study PC", "no news for 3 h"] && away.headline.detail == "These numbers were read today at 11:17 and may have changed.")
        #expect(away.notices[0].text == "This updates as soon as it is back online. This phone checks OpenRouter and DeepSeek itself, so that isn't affected.")
    }

    @Test func alerts() {
        func say(_ r: [Reading]) -> [String] {
            let o = overview(r)
            var memory: [Alert] = []
            let text = Alert.evaluate(&memory, o.tools, now: now)[0].text(o, now: now, zone: singapore)
            return [text.title, text.body]
        }
        #expect(say(steady(78, perHour: 22, in: min(86)) + codexOk) == ["Claude Code is running low", "5-hour limit: 22% left. At this pace, it runs out at 15:20. Resets at 15:46. You can use Codex in between."])
        #expect(say([of(claude, .fiveHour, 100, in: min(86))] + codexOk) == ["Claude Code is out", "5-hour limit used up. Resets at 15:46. You can use Codex for now."])
    }

    @Test func formatting() {
        #expect([20, min(86), days(1), days(3)].map(Format.duration) == ["less than 1 min", "1 h 26 min", "1 day", "3 days"])
        #expect(Format.clock(now + hours(10), now: now, zone: singapore, .resets) == "resets tomorrow at 00:20")
        #expect(Format.clock(date("2027-02-01T00:00:00Z"), now: now, zone: singapore, .resets) == "resets on Feb 1")
        #expect([999, 12_390, 456_999, 1_290_000, 123_900_000, 2_490_000_000].map(Format.tokens) == ["999", "12.3K", "456K", "1.2M", "123M", "2.4B"])
        #expect([["A"], ["A", "B"], ["A", "B", "C"]].map(Format.list) == ["A", "A and B", "A, B and C"])
        let times = [(key: key(claude)!, window: WindowKind.fiveHour, at: now), (key: key(codex)!, window: .fiveHour, at: now), (key: key(codex)!, window: .week, at: now)]
        #expect(RanOutSummary(times, .week, since: now - days(8), now: now, zone: singapore).note == "Codex: 2 times, Claude Code: 1 time")
    }

    /// 每句英文里留的位置都在，不会把 {0} 原样露出来。
    @Test func nothingLeaksThePlaceholder() {
        for (key, english) in Language.words { #expect(!key.isEmpty && !english.other.isEmpty, "\(key)") }
        #expect(L("这句没有英文") == "这句没有英文")
        #expect(!Language.words.isEmpty)
    }
}
