import Foundation

/// 概览、菜单栏和小组件共用的一句话结论：还能用多久，该换哪个。
public struct Headline: Equatable, Sendable {
    public var title: String
    public var detail: String
    public var tool: AccountKey?
    /// 手机上标题分两行写时，在哪里断开。
    public var lines: [String]

    /// 两段之间怎么连：前一段是账户名，或者是两句短话。
    private enum Joint { case name, comma }

    private init(_ lines: [String], _ detail: String, _ tool: AccountKey? = nil, _ joint: Joint = .name) {
        let joiner = switch (joint, Language.isChinese) {
        case (.name, true): " "
        case (.name, false): ": "
        case (.comma, true): "，"
        case (.comma, false): ", "
        }
        (self.title, self.detail, self.tool, self.lines) = (lines.joined(separator: joiner), detail, tool, lines)
    }

    /// 手机上电脑一直没消息时，换成说电脑的事。
    init(offline name: String, _ gap: String, _ detail: String) { self.init([name, gap], detail) }

    public init(_ overview: Overview, now: Date, zone: TimeZone = .current) {
        let advice = overview.advice
        let name = advice.tool?.title ?? ""
        let lost = overview.unreadable.isEmpty ? "" : L("\(Format.list(overview.unreadable.map(\.title))) 的额度暂时问不到")
        if advice.kind == .empty {
            self = lost.isEmpty ? .init([L("还没有额度数据")], L("接入一个工具后，这里会显示还能用多久。")) : .init([lost], L("下面是上次读到的数字。"))
            return
        }
        let tools = overview.readable
        let reset = advice.backAt.flatMap { $0 > now ? Format.clock($0, now: now, zone: zone, .reset) : nil } ?? ""
        if advice.kind == .fine {
            let tight = tools.first { $0.account == advice.tool }?.tightest
            let left = tight?.leftPercent.map(Format.percent)
            // 平时在用的那个问不到，先说眼下能用哪个
            if !lost.isEmpty {
                let rest = tight.flatMap { w in left.map { L("\(Format.inline(w.kind.quota))还剩 \($0)%") } }
                self = .init([L("先用 \(name)"), rest].compactMap(\.self), Format.sentence(lost), advice.tool, .comma)
                return
            }
            if tools.allSatisfy({ $0.windows.allSatisfy(\.idle) }) {
                self = .init([L("额度是满的")], L("还没开始用。用起来以后，这里会告诉你几点用完。"), advice.tool)
                return
            }
            let quota = tight?.kind.inlineQuota ?? ""
            if let tight, tight.forecast.outlook == .unknown {
                if let left, tight.leftPercent ?? 100 <= 20 {
                    self = .init([name, L("还剩 \(left)%")], L("再用一会儿，就能估出几点用完。"), advice.tool)
                } else {
                    self = .init([L("额度够用")], left.map { L("\(name) 的\(quota)还剩 \($0)%，再用一会儿就能估出几点用完。") } ?? L("再用一会儿，就能估出几点用完。"), advice.tool)
                }
                return
            }
            let trouble = tools.contains { [.exhausted, .runsOut].contains($0.tightest?.forecast.outlook) }
            self = .init(trouble ? [name, L("够用")] : [L("额度够用")],
                         left.map { L("\(name) 的\(quota)还剩 \($0)%，按现在的速度撑得到重置。") } ?? L("按现在的速度，撑得到重置。"), advice.tool)
            return
        }
        let gone = advice.runsOutAt.map { $0 <= now } ?? true
        let next = advice.switchTo.map { gone ? L("现在先用 \($0.title)。") : L("中间先换 \($0.title)。") } ?? (tools.count < 2 ? "" : L("其他工具也不够用。"))
        if gone {
            let detail = Format.paragraph(Format.sentence(reset), next)
            self = reset.isEmpty ? .init([name, L("用完了")], detail, advice.tool)
                : .init([L("\(name) 用完了"), L("还要等 \(Format.duration(advice.backAt!.timeIntervalSince(now)))")], detail, advice.tool, .comma)
            return
        }
        let end = advice.runsOutAt!
        self = .init([name, L("还能用 \(Format.duration(end.timeIntervalSince(now)))")],
                     Format.paragraph(Format.sentence(Format.clock(end, now: now, zone: zone, .runsOut), reset), next), advice.tool)
    }
}
