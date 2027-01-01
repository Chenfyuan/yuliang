import Foundation
@testable import YuanqueCore

// 用例照 windows/Yuanque.Core.Tests 搬过来，几边算出来的要一样
let now = Instant.parse("2027-01-15T06:20:00Z")!
let singapore = TimeZone(secondsFromGMT: 8 * 3600)!
let claude = AccountID(.claudeCode), codex = AccountID(.codex), kiro = AccountID(.kiro)

func min(_ n: Double) -> TimeInterval { n * .minute }
func hours(_ n: Double) -> TimeInterval { n * .hour }
func days(_ n: Double) -> TimeInterval { n * .day }
func date(_ text: String) -> Date { Instant.parse(text)! }

func of(_ account: AccountID, _ window: WindowKind, _ used: Double, ago: TimeInterval = 0, in reset: TimeInterval? = nil, from source: Source = .sample) -> Reading {
    Reading(account, window, at: now - ago, from: source, usedPercent: used, resetsAt: reset.map { now + $0 })
}

/// 每 5 分钟一个点，匀速用到 end。
func steady(_ end: Double, perHour: Double, in reset: TimeInterval) -> [Reading] {
    (0 ... 12).map { of(claude, .fiveHour, end - perHour * Double($0 * 5) / 60, ago: min(Double($0 * 5)), in: reset) }
}

let codexOk = [of(codex, .fiveHour, 12, ago: min(40), in: min(210)), of(codex, .week, 36, ago: min(40), in: days(3))]
