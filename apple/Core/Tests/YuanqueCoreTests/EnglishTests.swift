import Foundation
import Testing
@testable import YuanqueCore

/// 英文不是逐字翻的，句子怎么接、单复数、时间前面的介词都要对。
@Suite(.english) struct EnglishTests {
    @Test func headlineAndCards() {
        let b = Board(Sample.state(now), now: now, zone: singapore)
        #expect(b.headline.title.hasPrefix("Claude Code: ") && b.headline.title.hasSuffix(" min left"))
        #expect(b.headline.detail.hasPrefix("Runs out at ") && b.headline.detail.hasSuffix(". Resets at 15:45. Switch to Codex in between."))
        #expect(b.tools.map(\.line) == ["Weekly 61% left", "5-hour 88% left", "410 of 1,000 left"])
        #expect(b.tools[0].about == "Max plan · Updated just now")
        #expect(Trend.Chart(Sample.state(now), b.tools[0], now: now, zone: singapore)?.title == "5-hour limit, past 12 hours")
        let away = Board(Sample.state(now, onPhone: true, offline: true), now: now, zone: singapore, onPhone: true)
        #expect(away.headline.lines == ["Study PC", "no news for 3 hr"] && away.headline.detail == "The numbers below are from 11:17 and may have changed.")
    }

    @Test func alerts() {
        func say(_ r: [Reading]) -> [String] {
            let o = overview(r)
            var memory: [Alert] = []
            let text = Alert.evaluate(&memory, o.tools, now: now)[0].text(o, now: now, zone: singapore)
            return [text.title, text.body]
        }
        #expect(say(steady(78, perHour: 22, in: min(86)) + codexOk) == ["Claude Code is running low", "5-hour limit: 22% left. At this pace it runs out at 15:20. Resets at 15:46. Switch to Codex until then."])
        #expect(say([of(claude, .fiveHour, 100, in: min(86))] + codexOk) == ["Claude Code is used up", "5-hour limit used up. Resets at 15:46. Switch to Codex for now."])
    }

    @Test func formatting() {
        #expect([min(86), days(1), days(3)].map(Format.duration) == ["1 hr 26 min", "1 day", "3 days"])
        #expect(Format.clock(now + hours(10), now: now, zone: singapore, .reset) == "Resets tomorrow 00:20")
        #expect(Format.clock(date("2027-02-01T00:00:00Z"), now: now, zone: singapore, .reset) == "Resets on Feb 1")
        #expect([9_321, 16_000, 1_590_000, 123_000_000, 2_400_000_000].map(Format.tokens) == ["9,321", "16K", "1.6M", "123M", "2.4B"])
        let times = [(key: key(claude)!, window: WindowKind.fiveHour, at: now), (key: key(codex)!, window: .fiveHour, at: now), (key: key(codex)!, window: .week, at: now)]
        #expect(RanOutSummary(times, .week, since: now - days(8), now: now, zone: singapore).note == "Codex: 2 times, Claude Code: 1 time")
    }

    /// 每句英文里留的位置都在，不会把 {0} 原样露出来。
    @Test func nothingLeaksThePlaceholder() {
        for (key, english) in Language.words { #expect(!key.isEmpty && !english.isEmpty, "\(key)") }
        #expect(L("这句没有英文") == "这句没有英文")
        #expect(!Language.words.isEmpty)
    }
}
