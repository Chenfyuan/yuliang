import Foundation
import Testing
@testable import YuanqueCore

@Suite struct ForecastTests {
    private func line(_ r: [Reading], lost: AccountID? = nil) -> [String] {
        let h = Headline(Overview(r, now: now) { $0 == lost }, now: now, zone: singapore)
        return [h.title, h.detail]
    }

    @Test func steadyUseRunsOutOnTime() throws {
        let f = Forecast.run(steady(78, perHour: 22, in: min(86)), now: now)
        #expect(f.outlook == .runsOut)
        #expect(abs(f.percentPerHour! - 22) < 0.01)
        #expect(abs(f.runsOutAt!.timeIntervalSince(now) / 60 - 60) < 0.1)
        #expect(Forecast.run(steady(78, perHour: 22, in: min(50)), now: now).outlook == .lasts)
    }

    @Test func recentBurstWeighsMoreThanOldOne() {
        let calmThenBusy = [of(claude, .fiveHour, 10, ago: min(60), in: hours(3)), of(claude, .fiveHour, 10, ago: min(20), in: hours(3)), of(claude, .fiveHour, 30, in: hours(3))]
        let busyThenCalm = [of(claude, .fiveHour, 10, ago: min(60), in: hours(3)), of(claude, .fiveHour, 30, ago: min(40), in: hours(3)), of(claude, .fiveHour, 30, in: hours(3))]
        #expect(Forecast.run(calmThenBusy, now: now).percentPerHour! > 2 * Forecast.run(busyThenCalm, now: now).percentPerHour!)
        #expect(Forecast.run(steady(78, perHour: 22, in: hours(4)), now: now + min(30)).percentPerHour! < 15)
    }

    @Test func usageFromPreviousWindowDoesNotCount() {
        // 9 分钟用了 1 个百分点，约每小时 6.7；上个窗口的 97% 不能混进来
        let history = [of(claude, .fiveHour, 97, ago: min(50), in: min(-10)), of(claude, .fiveHour, 1, ago: min(9), in: min(290)), of(claude, .fiveHour, 2, in: min(290))]
        #expect(abs(Forecast.run(history, now: now).percentPerHour! - 6.7) < 0.1)
    }

    @Test func singleReadingUsesWindowAverage() {
        let f = Forecast.run([of(claude, .fiveHour, 78, in: min(86))], now: now)
        #expect(f.outlook == .runsOut)
        #expect((59 ... 62).contains(f.runsOutAt!.timeIntervalSince(now) / 60))
        #expect(Forecast.run([of(claude, .fiveHour, 3, in: min(290))], now: now).outlook == .unknown)
        #expect(Forecast.run([], now: now).outlook == .unknown)
    }

    @Test func exhaustedAndResetPassed() {
        #expect(Forecast.run([of(claude, .fiveHour, 100, in: min(30))], now: now).outlook == .exhausted)
        let stale = of(claude, .fiveHour, 100, ago: hours(2), in: min(-5))
        #expect(Forecast.run([stale], now: now).outlook == .lasts)
        #expect(Overview([stale], now: now).tools[0].windows[0].leftPercent == 100)
    }

    @Test func suggestsSwitchingToTheToolWithMostLeft() {
        let advice = Overview(steady(78, perHour: 22, in: min(86)) + codexOk + [of(kiro, .month, 59, ago: min(50), in: days(17))], now: now).advice
        #expect(advice.kind == .switchSoon && advice.tool == claude && advice.switchTo == codex && advice.backAt == now + min(86))
        let gone = Overview([of(claude, .fiveHour, 100, in: min(30))] + codexOk, now: now).advice
        #expect(gone.kind == .switchNow && gone.switchTo == codex)
        let wait = Overview([of(claude, .fiveHour, 100, in: min(30)), of(codex, .week, 100, in: days(2))], now: now).advice
        #expect(wait.kind == .wait && wait.switchTo == nil)
        #expect(Overview([], now: now).advice.kind == .empty)
        #expect(Overview([of(codex, .week, 20, in: days(2))], now: now).advice.kind == .fine)
    }

    /// 同一个服务的两个账户是两个工具，一个用完了可以换另一个。
    @Test func accountsOfOneServiceAreSeparate() {
        let work = AccountID(.claudeCode, "公司")
        let o = Overview([of(claude, .fiveHour, 100, in: min(86)), of(work, .fiveHour, 10, in: hours(2))], now: now)
        #expect(o.tools.map(\.account) == [claude, work])
        #expect(o.advice.switchTo == work)
        #expect(Headline(o, now: now, zone: singapore).detail == "15:46 重置。现在先用 Claude Code（公司）。")
    }

    /// Kiro 这个月早用完了，但你在用的是 Claude，首屏应该说 Claude。
    @Test func headlineFollowsTheToolInUse() {
        #expect(line([of(claude, .fiveHour, 20, ago: min(40), in: hours(2)), of(claude, .fiveHour, 25, ago: min(20), in: hours(2)),
                      of(kiro, .month, 100, ago: min(60), in: days(17)), of(kiro, .month, 100, ago: min(1), in: days(17)), of(codex, .week, 36, ago: min(1), in: days(3))])
            == ["Claude Code 够用", "Claude Code 的 5 小时额度还剩 75%，按现在的速度撑得到重置。"])
    }

    @Test func headlineWording() {
        let soon = steady(78, perHour: 22, in: min(86))
        #expect(line(soon + codexOk) == ["Claude Code 还能用 1 小时", "15:20 用完，15:46 重置。中间先换 Codex。"])
        #expect(line(soon) == ["Claude Code 还能用 1 小时", "15:20 用完，15:46 重置。"])
        #expect(line([of(claude, .fiveHour, 100, in: min(86))] + codexOk) == ["Claude Code 用完了，还要等 1 小时 26 分", "15:46 重置。现在先用 Codex。"])
        #expect(line([])[0] == "还没有额度数据")
        #expect(line([of(codex, .fiveHour, 0, in: hours(5)), of(codex, .week, 0, in: days(7))]) == ["额度是满的", "还没开始用。用起来以后，这里会告诉你几点用完。"])
        #expect(line([of(claude, .fiveHour, 3, in: hours(4.9))]) == ["额度够用", "Claude Code 的 5 小时额度还剩 97%，再用一会儿就能估出几点用完。"])
        #expect(line([of(claude, .fiveHour, 30, in: hours(1))]) == ["额度够用", "Claude Code 的 5 小时额度还剩 70%，按现在的速度撑得到重置。"])
        #expect(line([of(claude, .fiveHour, 85, in: hours(4.9))]) == ["Claude Code 还剩 15%", "再用一会儿，就能估出几点用完。"])
    }

    /// 平时用的那个问不到时，说眼下能用哪个；只有它一个时，直说问不到。
    @Test func saysWhatCannotBeRead() {
        let soon = steady(78, perHour: 22, in: min(86))
        #expect(line(soon + codexOk, lost: claude) == ["先用 Codex，每周额度还剩 64%", "Claude Code 的额度暂时问不到。"])
        #expect(line(soon, lost: claude) == ["Claude Code 的额度暂时问不到", "下面是上次读到的数字。"])
        let o = Overview(soon + codexOk, now: now) { $0 == claude }
        #expect(o.readable.map(\.account) == [codex])
        #expect(Headline(o, now: now, zone: singapore).lines == ["先用 Codex", "每周额度还剩 64%"])
    }

    @Test func timelineShowsGapsBetweenRunningOutAndReset() {
        func lane(_ r: [Reading]) -> [[Int]] {
            Ahead(Overview(r, now: now), now: now, zone: singapore).lanes[0].stretches.map { [Int(($0.from * 360).rounded()), Int(($0.to * 360).rounded()), $0.kind == .tight ? 1 : $0.kind == .gone ? 2 : 0] }
        }
        #expect(lane(steady(78, perHour: 22, in: min(86))) == [[0, 60, 1], [60, 86, 2], [86, 360, 0]])
        #expect(lane([of(claude, .fiveHour, 100, in: min(30))]) == [[0, 30, 2], [30, 360, 0]])
        #expect(lane([of(claude, .fiveHour, 100, in: min(30)), of(claude, .week, 100, in: days(2))]) == [[0, 360, 2]])
        #expect(lane([of(codex, .week, 10, in: days(2))]) == [[0, 360, 0]])
        let t = Ahead(Overview(steady(78, perHour: 22, in: min(86)) + codexOk, now: now), now: now, zone: singapore)
        #expect(t.lanes.map(\.spoken) == ["Claude Code：15:20 用完，15:46 又能用", "Codex：接下来 6 小时都能用"])
        #expect(t.ticks.map(\.text) == ["16:00", "18:00", "20:00"])
        #expect(t.ticks.map { Int(($0.at * 360).rounded()) } == [100, 220, 340])
    }

    @Test func trendDropsToZeroAndJumpsBackOnReset() {
        func points(_ r: [Reading]) -> [[Double]] { Trend.points(r, from: now - hours(5), now: now).map { [($0.x * 100).rounded() / 100, $0.left] } }
        let old = of(claude, .fiveHour, 90, ago: hours(3), in: -hours(2))
        #expect(points([of(claude, .fiveHour, 40, ago: hours(6), in: -hours(2)), old, of(claude, .fiveHour, 10, ago: hours(1), in: hours(3))]) == [[0, 60], [0.4, 10], [0.6, 10], [0.6, 100], [0.8, 90], [1, 90]])
        var older = old
        older.observedAt = now - hours(9)
        #expect(points([older]) == [[0, 10], [0.6, 10], [0.6, 100], [1, 100]])
        #expect(points([]).isEmpty)
        #expect(Trend.ticks(from: now - hours(10), now: now, zone: singapore).map(\.text) == ["06:00", "09:00", "12:00"])
    }

    /// 一点没用过时，服务端给的重置时间是“现在起满一个窗口”，不是真的倒计时。
    @Test func untouchedWindowIsNotCounting() {
        func idle(_ r: Reading, _ later: TimeInterval = 0) -> Bool { Overview([r], now: now + later).tools[0].windows[0].idle }
        #expect(idle(of(codex, .fiveHour, 0, in: hours(5))))
        #expect(idle(of(codex, .week, 0, in: days(7)), min(9)))
        #expect(idle(of(claude, .fiveHour, 0)))
        #expect(!idle(of(codex, .fiveHour, 0, in: hours(4))))
        #expect(!idle(of(codex, .fiveHour, 2, in: hours(5))))
        #expect(idle(of(codex, .fiveHour, 60, in: hours(1)), hours(2)))
    }

    @Test func weeklyExhaustionBeatsHealthyFiveHourWindow() {
        let o = Overview([of(claude, .fiveHour, 10, in: hours(2)), of(claude, .week, 100, in: days(2))] + codexOk, now: now)
        #expect(o.tools[0].tightest?.kind == .week)
        #expect(o.advice.backAt == now + days(2))
    }

    /// 大约还能用 1 小时、剩 5%、用完、回来，各说一次。
    @Test func eachAlertLevelFiresOnce() {
        var memory: [Alert] = []
        func step(_ used: Double, _ later: Double = 0) -> Alert.Level? {
            // 一小时前重置的窗口，还有 90 分钟重置：用得越多，平均速度越快
            let fired = Alert.evaluate(&memory, Overview([of(claude, .fiveHour, used, in: min(90))], now: now + min(later)).tools, now: now + min(later))
            #expect(fired.count <= 1)
            return fired.first?.level
        }
        #expect(step(70) == nil)
        #expect(step(80) == .soon)
        #expect(step(84) == nil)
        #expect(step(96) == .low)
        #expect(step(100) == .gone)
        #expect(step(100, 91) == .back)
        #expect(step(100, 92) == nil)
    }

    /// 刚开始用的时候速度忽高忽低，还剩一大半就先不吓人。
    @Test func noAlertWhileMostIsLeft() {
        let o = Overview(steady(40, perHour: 65, in: hours(3)), now: now)
        #expect(o.tools[0].windows[0].forecast.outlook == .runsOut)
        var memory: [Alert] = []
        #expect(Alert.evaluate(&memory, o.tools, now: now).isEmpty)
    }

    @Test func alertSaysWhatIsReallyLeft() {
        func say(_ r: [Reading]) -> [String] {
            let o = Overview(r, now: now)
            var memory: [Alert] = []
            let text = Alert.evaluate(&memory, o.tools, now: now)[0].text(o, now: now, zone: singapore)
            return [text.title, text.body]
        }
        #expect(say(steady(78, perHour: 22, in: min(86)) + codexOk) == ["Claude Code 快用完了", "5 小时额度剩 22%，照现在的速度 15:20 用完，15:46 重置。中间可以先换 Codex。"])
        #expect(say([of(claude, .fiveHour, 100, in: min(86))] + codexOk) == ["Claude Code 用完了", "5 小时额度用完了，15:46 重置。可以先换 Codex。"])
        #expect(say([of(claude, .fiveHour, 96, in: min(86))])[0] == "Claude Code 只剩 4% 了")
        let back = Alert(codex, .fiveHour, .back).text(Overview([], now: now), now: now, zone: singapore)
        #expect(back.title == "Codex 额度回来了" && back.body == "5 小时额度已重置，可以接着用。")
    }

    @Test func formatting() {
        #expect([min(48), min(86), hours(2), hours(77)].map(Format.duration) == ["48 分钟", "1 小时 26 分", "2 小时", "3 天"])
        #expect([min(62), min(119), min(150), hours(30), 20].map(Format.short) == ["62 分钟", "119 分钟", "2 小时", "1 天", "不到 1 分钟"])
        #expect(Format.clock(now + min(86), now: now, zone: singapore) == "15:46")
        #expect(Format.clock(now + hours(10), now: now, zone: singapore) == "明天 00:20")
        #expect(Format.clock(now + hours(72), now: now, zone: singapore, then: "重置") == "周一 14:20 重置")
        #expect(Format.clock(date("2027-02-01T00:00:00Z"), now: now, zone: singapore, then: "重置") == "2 月 1 日重置")
        #expect([Format.money(12.4, "USD"), Format.money(36.8, "CNY")] == ["$12.40", "¥36.80"])
        #expect([9_321, 16_000, 1_590_000, 11_120_000, 123_000_000].map(Format.tokens) == ["9,321", "1.6 万", "159 万", "1,112 万", "1.2 亿"])
        #expect([min(12), days(1), days(10)].map { Format.past(now - $0, now: now, zone: singapore) } == ["今天 14:08", "昨天 14:20", "1 月 5 日 14:20"])
        #expect([22, 0.4, 0, 100].map(Format.percent) == [22, 1, 0, 100])
    }
}
