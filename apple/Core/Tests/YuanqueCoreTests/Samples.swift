import Foundation
import Testing
@testable import YuanqueCore

// 用例照 windows/Yuanque.Core.Tests 搬过来，几边算出来的要一样
let now = Instant.parse("2027-01-15T06:20:00Z")!
let singapore = TimeZone(secondsFromGMT: 8 * 3600)!
let claude = "claude", work = "work", codex = "codex", kiro = "kiro"
let keys: [(id: String, key: AccountKey)] = [(claude, .init(.claudeCode)), (work, .init(.claudeCode, "公司")), (codex, .init(.codex)), (kiro, .init(.kiro))]

func key(_ id: String?) -> AccountKey? { keys.first { $0.id == id }?.key }

func overview(_ readings: [Reading], _ now: Date = now, lost: String? = nil) -> Overview {
    Overview(keys.map { id, key in (key, readings.filter { $0.account == id }) }.filter { !$0.1.isEmpty }, now: now) { $0 == key(lost) }
}

func min(_ n: Double) -> TimeInterval { n * .minute }
func hours(_ n: Double) -> TimeInterval { n * .hour }
func days(_ n: Double) -> TimeInterval { n * .day }
func date(_ text: String) -> Date { Instant.parse(text)! }

func of(_ account: String, _ window: WindowKind, _ used: Double, ago: TimeInterval = 0, in reset: TimeInterval? = nil, from source: Source = .sample) -> Reading {
    Reading(account, window, at: now - ago, from: source, usedPercent: used, resetsAt: reset.map { now + $0 })
}

/// 每 5 分钟一个点，匀速用到 end。
func steady(_ end: Double, perHour: Double, in reset: TimeInterval) -> [Reading] {
    (0 ... 12).map { of(claude, .fiveHour, end - perHour * Double($0 * 5) / 60, ago: min(Double($0 * 5)), in: reset) }
}

let codexOk = [of(codex, .fiveHour, 12, ago: min(40), in: min(210)), of(codex, .week, 36, ago: min(40), in: days(3))]

/// 在哪种语言下测。
struct Speaking: SuiteTrait, TestTrait, TestScoping {
    let language: Language
    var isRecursive: Bool { true }

    func provideScope(for test: Test, testCase: Test.Case?, performing function: @Sendable () async throws -> Void) async throws {
        try await Language.$current.withValue(language, operation: function)
    }
}

extension Trait where Self == Speaking {
    static var chinese: Self { Speaking(language: .chinese) }
    static var english: Self { Speaking(language: .english) }
}
