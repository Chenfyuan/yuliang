import Foundation
import Testing
@testable import YuanqueCore

/// 各平台共用的用例，直接读仓库里的 docs/cases/，不抄一份。
@Suite struct CaseTests {
    private static func cases(_ name: String) throws -> (cases: [Loose], zone: TimeZone) {
        let file = URL(filePath: #filePath).deletingLastPathComponent().appending(path: "../../../../docs/cases/\(name).json")
        let root = Loose(data: try Data(contentsOf: file))
        return (try #require(root["cases"].items), TimeZone(identifier: root["zone"].text ?? "") ?? .gmt)
    }

    private func reading(_ raw: Loose, _ id: String) -> Reading {
        Reading(id, WindowKind(rawValue: raw["window"].text!)!, at: raw["observedAt"].instant!, from: raw["source"].text.flatMap(Source.init) ?? .officialApi, usedPercent: raw["usedPercent"].number,
                used: raw["used"].number, limit: raw["limit"].number, balance: raw["balance"].number, unit: raw["unit"].text, resetsAt: raw["resetsAt"].instant)
    }

    /// CLAUDE_CODE，起了名字的是 CLAUDE_CODE/公司。
    private func id(_ key: AccountKey) -> String { key.provider.rawValue + (key.name.map { "/\($0)" } ?? "") }

    private func overview(_ raw: Loose) -> Overview {
        let accounts = raw["accounts"].items!.map { account in
            let key = AccountKey(Provider(rawValue: account["provider"].text!)!, account["name"].text)
            return (key: key, readings: account["readings"].items!.map { reading($0, id(key)) }, lost: account["unreadable"].text == "true")
        }
        let lost = Set(accounts.filter(\.lost).map(\.key))
        return Overview(accounts.map { ($0.key, $0.readings) }, now: raw["now"].instant!) { lost.contains($0) }
    }

    private func same(_ a: Date?, _ b: Date?) -> Bool { a == nil && b == nil || a.flatMap { a in b.map { abs(a.timeIntervalSince($0)) <= 1 } } ?? false }
    private func same(_ a: Double?, _ b: Double?) -> Bool { a == nil && b == nil || a.flatMap { a in b.map { abs(a - $0) <= 0.1 } } ?? false }

    /// 中文和英文各对一遍。
    private func inBoth(_ check: (_ key: String) -> Void) {
        for (language, key) in [(Language.chinese, "zh"), (.english, "en")] { Language.$testing.withValue(language) { check(key) } }
    }

    @Test func history() throws {
        for one in try Self.cases("history").cases {
            var history = History()
            for raw in one["readings"].items! { history.add(reading(raw, "a")) }
            let kept = history.all.sorted { ($0.observedAt, $0.window.rawValue, $0.unit ?? "") < ($1.observedAt, $1.window.rawValue, $1.unit ?? "") }
            let expected = one["expect"].items!
            #expect(kept.count == expected.count, "\(one["name"].text!)")
            for (a, b) in zip(kept, expected) {
                #expect(same(a.observedAt, b["observedAt"].instant) && (!b["usedPercent"].exists || same(a.usedPercent, b["usedPercent"].number)) && (!b["balance"].exists || same(a.balance, b["balance"].number)), "\(one["name"].text!)：\(a)")
            }
        }
    }

    @Test func overviews() throws {
        let (all, zone) = try Self.cases("overview")
        for one in all {
            let name = one["name"].text!, now = one["now"].instant!, expected = one["expect"]
            let got = overview(one)
            let outlooks: [Outlook: String] = [.exhausted: "OUT", .runsOut: "RUNS_OUT", .lasts: "LASTS", .unknown: "UNKNOWN"]
            #expect(got.tools.map { id($0.account) } == expected["accounts"].items!.map { $0["account"].text! }, "\(name)")
            for (tool, raw) in zip(got.tools, expected["accounts"].items!) {
                #expect(tool.tightest?.kind.rawValue == raw["tightest"].text, "\(name)")
                #expect(tool.windows.map(\.kind.rawValue) == raw["windows"].items!.map { $0["window"].text! }, "\(name)")
                for (window, want) in zip(tool.windows, raw["windows"].items!) {
                    let outlook = want["outlook"].text == "EXHAUSTED" ? "OUT" : want["outlook"].text
                    #expect(same(window.leftPercent, want["left"].number) && outlooks[window.forecast.outlook] == outlook && same(window.resetsAt, want["resetsAt"].instant), "\(name)：\(window)")
                    if want["runsOutAt"].exists { #expect(same(window.forecast.runsOutAt, want["runsOutAt"].instant), "\(name)：\(window)") }
                    if want["idle"].exists { #expect(window.idle == (want["idle"].text == "true"), "\(name)") }
                }
            }
            #expect(got.balances.map { id($0.account) } == expected["balances"].items!.map { $0["account"].text! }, "\(name)")
            for (a, b) in zip(got.balances, expected["balances"].items!) { #expect(abs(a.amount - b["amount"].number!) < 0.001 && a.unit == b["unit"].text, "\(name)") }
            let kinds: [Advice.Kind: String] = [.switchSoon: "SWITCH_SOON", .switchNow: "SWITCH_NOW", .wait: "WAIT", .fine: "FINE", .empty: "EMPTY"]
            let advice = expected["advice"]
            #expect(kinds[got.advice.kind] == advice["kind"].text && got.advice.tool.map(id) == advice["account"].text && got.advice.switchTo.map(id) == advice["switchTo"].text, "\(name)：\(got.advice)")
            inBoth { language in
                let headline = Headline(got, now: now, zone: zone)
                #expect([headline.title, headline.detail] == expected["headline"][language].items!.map { $0.text! }, "\(name)")
                let ahead = Ahead(got, now: now, zone: zone)
                #expect(ahead.lanes.map(\.spoken) == expected["timeline"].items!.map { $0["spoken"][language].text! }, "\(name)")
                for (lane, raw) in zip(ahead.lanes, expected["timeline"].items!) {
                    let parts = lane.stretches.map { [["FREE", "TIGHT", "GONE"][$0.kind == .free ? 0 : $0.kind == .tight ? 1 : 2], "\(Int(($0.from * 360).rounded()))", "\(Int(($0.to * 360).rounded()))"] }
                    #expect(id(lane.account) == raw["account"].text && parts == raw["minutes"].items!.map { $0.items!.map { $0.text! } }, "\(name)")
                }
            }
        }
    }

    @Test func alerts() throws {
        let (all, zone) = try Self.cases("alerts")
        for one in all {
            var memory: [Alert] = []
            for (i, step) in one["steps"].items!.enumerated() {
                let now = step["now"].instant!, got = overview(step)
                let fired = Alert.evaluate(&memory, got.readable, now: now)
                let expected = one["expect"].items![i].items!
                let levels: [Alert.Level: String] = [.soon: "SOON", .low: "LOW", .gone: "OUT", .back: "BACK"]
                #expect(fired.map { "\(id($0.account)) \($0.window.rawValue) \(levels[$0.level]!)" } == expected.map { "\($0["account"].text!) \($0["window"].text!) \($0["level"].text!)" }, "\(one["name"].text!) 第 \(i + 1) 步")
                inBoth { language in
                    for (alert, raw) in zip(fired, expected) {
                        let text = alert.text(got, now: now, zone: zone)
                        #expect([text.title, text.body] == raw["says"][language].items!.map { $0.text! }, "\(one["name"].text!) 第 \(i + 1) 步")
                    }
                }
            }
        }
    }

    @Test func formats() throws {
        let (all, zone) = try Self.cases("format")
        for one in all {
            let now = one["now"].instant ?? .now, at = one["at"].instant ?? .now
            inBoth { language in
                let got: String? = switch one["do"].text {
                case "duration": Format.duration(one["minutes"].number! * 60)
                case "resets": Format.clock(at, now: now, zone: zone, .resets)
                case "runsOut": Format.clock(at, now: now, zone: zone, .runsOut)
                case "usableAgain": Format.clock(at, now: now, zone: zone, .usableAgain)
                case "past": Format.past(at, now: now, zone: zone)
                case "updated": Format.ago(at, now: now)
                case "tokens": Format.tokens(Int(one["n"].number!))
                case "percent": "\(Format.percent(one["left"].number!))%"
                case "money": Format.money(one["amount"].number!, one["unit"].text!)
                case "share": UsageReport.tenths(one["share"].number!)
                case "names": Format.list(one["names"].items!.map { $0.text! })
                case "provider": Provider(rawValue: one["provider"].text!)?.name
                default: nil
                }
                #expect(got == one["expect"][language].text, "\(one["do"].text!) \(one)")
            }
        }
    }
}
