import Foundation

/// 概览、菜单栏和小组件共用的一句话结论：还能用多久，该换哪个。
public struct Headline: Equatable, Sendable {
    public var title: String
    public var detail: String
    public var tool: AccountKey?
    /// 手机上标题分两行写时，在哪里断开。
    public var lines: [String]

    private init(_ lines: [String], _ detail: String, _ tool: AccountKey? = nil, joiner: String = " ") {
        (self.title, self.detail, self.tool, self.lines) = (lines.joined(separator: joiner), detail, tool, lines)
    }

    /// 手机上电脑一直没消息时，换成说电脑的事。
    init(offline name: String, _ gap: String, _ detail: String) { self.init([name, gap], detail) }

    public init(_ overview: Overview, now: Date, zone: TimeZone = .current) {
        let advice = overview.advice
        let name = advice.tool?.title ?? ""
        let lost = overview.unreadable.isEmpty ? "" : "\(overview.unreadable.map(\.title).joined(separator: "、")) 的额度暂时问不到"
        if advice.kind == .empty {
            self = lost.isEmpty ? .init(["还没有额度数据"], "接入一个工具后，这里会显示还能用多久。") : .init([lost], "下面是上次读到的数字。")
            return
        }
        let tools = overview.readable
        let back = advice.backAt.flatMap { $0 > now ? $0 : nil }
        let reset = back.map { Format.clock($0, now: now, zone: zone, then: "重置") + "。" } ?? ""
        if advice.kind == .fine {
            let tight = tools.first { $0.account == advice.tool }?.tightest
            let left = tight.flatMap { w in w.leftPercent.map { "\(w.kind.quota)还剩 \(Format.percent($0))%" } } ?? ""
            // 平时在用的那个问不到，先说眼下能用哪个
            if !lost.isEmpty {
                self = .init(["先用 \(name)", left].filter { !$0.isEmpty }, lost + "。", advice.tool, joiner: "，")
                return
            }
            if tools.allSatisfy({ $0.windows.allSatisfy(\.idle) }) {
                self = .init(["额度是满的"], "还没开始用。用起来以后，这里会告诉你几点用完。", advice.tool)
                return
            }
            let facts = left.isEmpty ? "" : "\(name) 的\(tight!.kind.gap)\(left)，"
            if let tight, tight.forecast.outlook == .unknown {
                let low = tight.leftPercent.flatMap { $0 <= 20 ? $0 : nil }
                self = low.map { .init([name, "还剩 \(Format.percent($0))%"], "再用一会儿，就能估出几点用完。", advice.tool) }
                    ?? .init(["额度够用"], facts + "再用一会儿就能估出几点用完。", advice.tool)
                return
            }
            let trouble = tools.contains { [.exhausted, .runsOut].contains($0.tightest?.forecast.outlook) }
            self = .init(trouble ? [name, "够用"] : ["额度够用"], facts.isEmpty ? "按现在的速度，撑得到重置。" : facts + "按现在的速度撑得到重置。", advice.tool)
            return
        }
        let gone = advice.runsOutAt.map { $0 <= now } ?? true
        let next = advice.switchTo.map { gone ? "现在先用 \($0.title)。" : "中间先换 \($0.title)。" } ?? (tools.count < 2 ? "" : "其他工具也不够用。")
        if gone {
            self = back.map { .init(["\(name) 用完了", "还要等 \(Format.duration($0.timeIntervalSince(now)))"], reset + next, advice.tool, joiner: "，") }
                ?? .init([name, "用完了"], reset + next, advice.tool)
            return
        }
        let end = advice.runsOutAt!
        let clock = Format.clock(end, now: now, zone: zone, then: "用完")
        self = .init([name, "还能用 \(Format.duration(end.timeIntervalSince(now)))"], (reset.isEmpty ? clock + "。" : "\(clock)，\(reset)") + next, advice.tool)
    }
}
