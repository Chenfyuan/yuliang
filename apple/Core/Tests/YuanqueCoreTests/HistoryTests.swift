import Foundation
import Testing
@testable import YuanqueCore

@Suite(.chinese) struct HistoryTests {
    private func told(_ used: Double, ago: Double, in reset: Double = 60) -> Reading { of(claude, .fiveHour, used, ago: min(ago), in: min(reset), from: .claudeStatusLine) }

    @Test func idleSessionReportingOldNumberIsIgnored() {
        var h = History()
        let kept = [told(40, ago: 10), told(25, ago: 5), told(90, ago: 4, in: -240)].map { h.add($0) }
        #expect(kept == [true, false, false])
        #expect(h.latest.map(\.usedPercent) == [40])
    }

    @Test func newWindowStartsFromZeroAndDirectAnswerMayGoDown() {
        var h = History([told(90, ago: 10, in: -5)])
        h.add(told(1, ago: 1, in: 295))
        #expect(h.latest[0].usedPercent == 1)
        var c = History([of(codex, .week, 80, ago: min(10), in: days(3), from: .codexLog)])
        c.add(of(codex, .week, 20, ago: min(1), in: days(3), from: .codexAppServer))
        #expect(c.latest[0].usedPercent == 20)
    }

    @Test func unchangedReadingsCollapse() {
        var h = History()
        for ago in stride(from: 120.0, through: 0, by: -1) { h.add(told(40, ago: ago)) }
        #expect(h.all.count < 20)
        #expect(zip(h.all, h.all.dropFirst()).allSatisfy { $1.observedAt.timeIntervalSince($0.observedAt) <= min(10) })
        #expect(h.latest[0].observedAt == now)
    }

    @Test func olderReadingsFromServerSlotIn() {
        var h = History([told(40, ago: 0)])
        let kept = [told(20, ago: 30), told(20, ago: 30)].map { h.add($0) }
        #expect(kept == [true, false])
        #expect(h.all.map(\.usedPercent) == [20, 40])
        h.prune(now + days(20))
        #expect(h.all.count == 1)
    }

    /// 别的平台和后端写的就是这个样子，一个字段都不能变。
    @Test func wireFormatMatchesTheOtherApps() throws {
        let text = #"{"account":"claude","window":"FIVE_HOUR","observedAt":"2027-01-15T06:20:00.123Z","source":"CLAUDE_STATUS_LINE","usedPercent":41.5,"resetsAt":"2027-01-15T07:46:00Z"}"#
        let reading = try #require(Wire.decode(Reading.self, from: Data(text.utf8)))
        #expect(reading.account == "claude" && reading.window == .fiveHour && reading.usedPercent == 41.5)
        let fields = { (s: String) in try #require(try JSONSerialization.jsonObject(with: Data(s.utf8)) as? NSDictionary) }
        let same = try fields(Wire.line(reading)) == fields(text)
        #expect(same)
        #expect(Wire.lines(Reading.self, in: text + "\n{\"account\":\"x\",\"window\":\"SOMETHING_NEW\"}\nbroken\n").count == 1)
    }

    @Test func instants() {
        #expect(Instant.text(now) == "2027-01-15T06:20:00Z")
        for text in ["2027-01-15T14:20:00+08:00", "2027-01-15T06:20:00.000000Z", "2027-01-15T06:20:00.0Z"] { #expect(Instant.parse(text) == now) }
        for text in ["", "2027-01-15", "2027-01-15T06:20:00", "2027-13-15T06:20:00Z", "not a date at all!!"] { #expect(Instant.parse(text) == nil) }
        for seconds in [0.0, 951_782_399, 1_709_164_800, 4_102_444_799.5, -1] {
            let date = Date(timeIntervalSince1970: seconds)
            #expect(Instant.parse(Instant.text(date)) == date)
            #expect(Instant.text(date).prefix(19) == date.ISO8601Format().prefix(19))
        }
    }

    @Test func countsEachTimeItRanOutOnce() {
        let used = [of(claude, .fiveHour, 100, ago: min(30), in: hours(1)), of(claude, .fiveHour, 100, ago: min(20), in: hours(1)),
                    of(claude, .fiveHour, 99, ago: hours(5), in: -hours(4)), of(claude, .fiveHour, 100, ago: hours(7), in: -hours(4))]
        #expect(RanOut.join(RanOut.found(in: used)).count == 2)
        // 两台电脑报的同一次只算一次
        var other = used[0]
        other.account = work
        #expect(RanOut.join(RanOut.found(in: [used[0], other])).count == 2 && RanOut.join(RanOut.found(in: [used[0], other])) { _ in 0 }.count == 1)
        func say(_ r: [(String, WindowKind, TimeInterval)], _ range: UsageRange = .week, since: TimeInterval = days(20)) -> String {
            RanOutSummary(r.map { (key($0.0)!, $0.1, now - $0.2) }, range, since: now - since, now: now, zone: singapore).note
        }
        #expect(say([(claude, .fiveHour, 0)]) == "都是 Claude Code 的 5 小时额度")
        #expect(say([(claude, .fiveHour, 0), (codex, .week, 0), (claude, .week, 5)]) == "Claude Code 2 次，Codex 1 次")
        #expect(say([]) == "一直够用" && say([], since: days(1)) == "从昨天数起" && say([], .month, since: days(4)) == "从 1 月 11 日数起")
    }

    @Test func usageReportAddsUpByDayAndHour() {
        func s(_ p: String, _ ago: Double, _ tokens: Int) -> Spend { Spend(p, hour: now - hours(ago), tokens: tokens) }
        // now 是新加坡 1 月 15 日（周五）14:20
        let spends = [s(claude, 1, 400), s(codex, 2, 100), s(claude, 24, 300), s(claude, 24 * 8, 200), s(claude, 12, 200)]
        let week = UsageReport(spends, keys, .week, now: now, zone: singapore)
        #expect(week.bars.map(\.label) == ["周六", "周日", "周一", "周二", "周三", "周四", "今天"])
        #expect(week.accounts == [key(claude), key(codex)])
        #expect(week.total == 1000 && week.dailyAverage == 142)
        #expect(week.bars.last?.parts == [600, 100])
        #expect(week.busiest?.from == 12 && week.busiest?.text == "12:00 到 15:00")
        #expect(UsageReport.tenths(week.busiest!.share) == "八成")
        #expect(UsageReport(spends, keys, .month, now: now, zone: singapore).total == 1200)
        let today = UsageReport(spends, keys, .today, now: now, zone: singapore)
        #expect(today.bars.count == 24 && today.total == 700 && today.bars[13].title == "13:00 到 14:00")
        #expect(UsageReport([], keys, .week, now: now, zone: singapore).busiest == nil)
        let sample = UsageReport(Sample.usage(now, zone: singapore), Sample.state(now).names, .week, now: now, zone: singapore)
        #expect(sample.bars.allSatisfy { $0.total > 0 })
        #expect(sample.scale.top >= sample.bars.map(\.total).max()! && (2 ... 5).contains(sample.scale.top / sample.scale.step))
    }
}
