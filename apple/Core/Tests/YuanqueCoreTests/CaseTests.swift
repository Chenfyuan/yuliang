import Foundation
import Testing
@testable import YuanqueCore

/// 各平台共用的用例，直接读仓库里的 docs/cases/，不抄一份。
@Suite struct CaseTests {
    private static func file(_ path: String) throws -> Data {
        try Data(contentsOf: URL(filePath: #filePath).deletingLastPathComponent().appending(path: "../../../../docs/cases/\(path)"))
    }

    private static func cases(_ name: String) throws -> (cases: [Loose], zone: TimeZone) {
        let root = Loose(data: try file("\(name).json"))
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

    /// 官方程序和接口的回复，该认出哪些额度。
    @Test func services() throws {
        struct Case { let from: String, name: String, reply: String, expect: Loose, isGlobal: Bool }
        let root = try #require(JSONSerialization.jsonObject(with: Self.file("services.json")) as? [String: Any])
        let now = try #require(Instant.parse(root["now"] as? String ?? ""))
        let all = try #require(root["cases"] as? [[String: Any]])
        for raw in all {
            func line(_ value: Any?) throws -> String { try (value as? String) ?? String(decoding: JSONSerialization.data(withJSONObject: value!), as: UTF8.self) }
            let one = Case(from: raw["from"] as! String, name: raw["name"] as! String, reply: try line(raw["reply"]), expect: Loose(try line(raw["expect"])), isGlobal: raw["global"] as? Bool ?? false)
            let title = Comment(rawValue: "\(one.from)：\(one.name)")
            var got: [Reading] = [], isBadKey = false, isUnlimited = false
            switch one.from {
            case "claude statusline": got = ClaudeStatusLine.parse(one.reply, "a", at: now)
            case "claude usage": got = ClaudeUsage.parse(one.reply, "a", at: now) ?? []
            case "codex log": got = CodexUsage.logLine(one.reply, "a")
            case "codex app-server": got = CodexUsage.rateLimits(one.reply, "a", at: now)
            case "kiro": got = KiroUsage.parse(one.reply, "a", at: now)
            case "grok": got = GrokUsage.parse(one.reply, "a", at: now) ?? []
            case "copilot":
                let answer = CopilotUsage.parse(one.reply, "a", at: now)
                (got, isUnlimited) = (answer ?? [], answer?.isEmpty == true)
            case "minimax", "moonshot", "siliconflow", "openrouter", "deepseek":
                let provider: Provider = ["minimax": .miniMax, "moonshot": .moonshot, "siliconflow": .siliconFlow, "openrouter": .openRouter][one.from] ?? .deepSeek
                do { got = try KeyReplies.parse(provider, one.isGlobal ? .global : .china, Data(one.reply.utf8), "a", at: now) } catch { isBadKey = (error as? ApiError)?.status == 401 }
            default: Issue.record("不认得 \(one.from)")
            }
            let expected = one.expect["readings"].items!
            #expect(got.count == expected.count, title)
            for (a, b) in zip(got, expected) {
                #expect(a.window.rawValue == b["window"].text && a.unit == b["unit"].text && a.observedAt == b["observedAt"].instant ?? now && a.resetsAt == b["resetsAt"].instant, title)
                #expect(same(a.usedPercent, b["usedPercent"].number) && a.used == b["used"].number && a.limit == b["limit"].number && a.balance == b["balance"].number, title)
            }
            #expect((one.from == "claude usage" && ClaudeUsage.isTooOld(one.reply)) == one.expect["tooOld"].exists, title)
            #expect(isBadKey == one.expect["badKey"].exists && isUnlimited == one.expect["unlimited"].exists, title)
            if let want = one.expect["plan"].text {
                let plan = one.from == "grok" ? GrokUsage.plan(one.reply) : Plans.codex(one.reply)
                #expect(plan == want, title)
            }
        }
    }

    /// 手机拿到的一份，合成界面上的账户。
    @Test func merge() throws {
        let root = try #require(JSONSerialization.jsonObject(with: Self.file("merge.json")) as? [String: Any])
        for (raw, one) in zip(try #require(root["cases"] as? [[String: Any]]), try Self.cases("merge").cases) {
            let title = Comment(rawValue: one["name"].text!), now = one["now"].instant!
            let sync = try #require(SyncState(raw["state"] is String ? Self.file(raw["state"] as! String) : JSONSerialization.data(withJSONObject: raw["state"]!)), title)
            var state = AppState(config: Config(), tracked: sync.accounts.map(\.tracked))
            (state.readings, state.devices) = (History(sync.readings).all, sync.devices)
            inBoth { language in
                let cards = Board(state, now: now, zone: .gmt, onPhone: true).accounts, expected = one["expect"].items!
                #expect(cards.map { id($0.account) } == expected.map { $0["account"].text! }, title)
                for (card, want) in zip(cards, expected) {
                    #expect(card.plan == want["plan"].text ?? "" && card.trouble?.trouble?.rawValue == want["trouble"].text && card.unreadable == want["unreadable"].exists, title)
                    let computers = card.group.members.compactMap(\.from).reduce(into: [String]()) { if !$0.contains($1) { $0.append($1) } }
                    #expect(computers == want["from"].items!.map { $0.text! }, title)
                    for kind in WindowKind.allCases { #expect(same(card.quotas.first { $0.kind == kind }?.left, want["left"][kind.rawValue].number), title) }
                    let tokens = sync.usage.filter { card.group.ids.contains($0.account) }.reduce(0) { $0 + $1.tokens }
                    #expect(tokens == want["tokens"].tally, title)
                    let money = (want["balance"].items ?? []).map { Format.money($0.items![0].number!, $0.items![1].text!) }
                    #expect(card.money == money.joined(separator: "  "), title)
                    // 数字旧了的写在顶上的提示里，那里不带句号
                    let said = card.unreadable ? card.trouble.map { Format.stop($0.sentence) } ?? "" : card.hasData ? card.reason : card.note
                    #expect(said == want["note"][language].text ?? "", title)
                }
            }
        }
    }

    @Test func usage() throws {
        let (all, zone) = try Self.cases("usage")
        let accounts = ["CLAUDE_CODE": AccountKey(.claudeCode), "CLAUDE_CODE/公司": AccountKey(.claudeCode, "公司"), "CODEX": AccountKey(.codex)]
        for one in all {
            let title = Comment(rawValue: one["name"].text!), expected = one["expect"]
            let spends = one["usage"].items!.map { Spend($0["account"].text!, hour: $0["hour"].instant!, tokens: $0["tokens"].tally) }
            let range: UsageRange = ["TODAY": .today, "WEEK": .week][one["range"].text!] ?? .month
            inBoth { language in
                let got = UsageReport(spends, accounts.sorted { $0.key < $1.key }.map { ($0.key, $0.value) }, range, now: one["now"].instant!, zone: zone)
                #expect(got.accounts.map(id) == expected["accounts"].items!.map { $0.text! } && got.total == expected["total"].tally && got.dailyAverage == expected["dailyAverage"].tally, title)
                #expect(got.busiest?.from == expected["busiest"]["from"].number.map { Int($0) } && abs((got.busiest?.share ?? 0) - (expected["busiest"]["share"].number ?? 0)) < 0.001, title)
                #expect(got.bars.count == (range == .today ? 24 : range.days), title)
                let filled = got.bars.filter { $0.total > 0 }, bars = expected["bars"].items!
                #expect(filled.map(\.id) == bars.map { $0["at"].tally }, title)
                #expect(filled.map(\.parts) == bars.map { $0["parts"].items!.map(\.tally) }, title)
                #expect(filled.map(\.title) == bars.map { $0["title"][language].text! }, title)
                for bar in got.bars { #expect(bar.label == expected["labels"][language]["\(bar.id)"].text ?? "", title) }
            }
        }
    }

    @Test func ranOut() throws {
        func read(_ raw: Loose) -> RanOut { RanOut(raw["account"].text!, WindowKind(rawValue: raw["window"].text!)!, at: raw["at"].instant!, resetsAt: raw["resetsAt"].instant) }
        func plain(_ items: [RanOut]) -> [String] { items.map { "\($0.account) \($0.window.rawValue) \(Instant.text($0.at))" }.sorted() }
        for one in try Self.cases("ran-out").cases {
            #expect(plain(RanOut.join(one["items"].items!.map(read))) == plain(one["expect"].items!.map(read)), "\(one["name"].text!)")
        }
    }
}
