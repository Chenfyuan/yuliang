import Foundation

/// 概览、菜单栏和小组件共用的一句话结论：还能用多久，该换哪个。
public struct Headline: Equatable, Sendable {
    public var title: String
    public var detail: String
    public var tool: AccountKey?
    /// 手机上标题分两行写时，每行写什么。
    public var lines: [String]

    init(_ title: String, lines: [String] = [], _ detail: String, _ tool: AccountKey? = nil) {
        (self.title, self.lines, self.detail, self.tool) = (title, lines.isEmpty ? [title] : lines, detail, tool)
    }

    public init(_ overview: Overview, now: Date, zone: TimeZone = .current) {
        let advice = overview.advice
        let name = advice.tool?.title ?? ""
        let lost = overview.unreadable.isEmpty ? nil : Format.list(overview.unreadable.map(\.title))
        if advice.kind == .empty {
            self = lost.map { .init(L("\($0) 的额度暂时问不到"), L("下面是上次读到的数字。")) } ?? .init(L("还没有额度数据"), L("接入一个工具后，这里会显示还能用多久。"))
            return
        }
        let tools = overview.readable
        let resets = advice.backAt.flatMap { $0 > now ? Format.clock($0, now: now, zone: zone, .resets) : nil } ?? ""
        if advice.kind == .fine {
            let tight = tools.first { $0.account == advice.tool }?.tightest
            let left = tight?.leftPercent.map(Format.percent)
            let quota = tight?.kind.quota ?? "", inline = tight?.kind.inlineQuota ?? ""
            // 平时在用的那个问不到，先说眼下能用哪个
            if let lost {
                let first = L("先用 \(name)")
                self = .init(left.map { L("先用 \(name)，\(quota)还剩 \($0)%") } ?? first, lines: [first] + (left.map { [L("\(quota)还剩 \($0)%")] } ?? []), L("\(lost) 的额度暂时问不到。"), advice.tool)
            } else if tools.allSatisfy({ $0.windows.allSatisfy(\.idle) }) {
                self = .init(L("额度是满的"), L("还没开始用。用起来以后，这里会告诉你几点用完。"), advice.tool)
            } else if let tight, tight.idle {
                // 别的工具在用，只是看的这个还没开始计时
                self = .init(L("额度够用"), L("\(name) 的\(inline)是满的，用了才计时。"), advice.tool)
            } else if let tight, tight.forecast.outlook == .unknown {
                if let left, left <= 20 {
                    self = .init(L("\(name) 还剩 \(left)%"), lines: [name, L("还剩 \(left)%")], L("再用一会儿，就能估出几点用完。"), advice.tool)
                } else {
                    self = .init(L("额度够用"), left.map { L("\(name) 的\(inline)还剩 \($0)%，再用一会儿就能估出几点用完。") } ?? L("再用一会儿，就能估出几点用完。"), advice.tool)
                }
            } else {
                let trouble = tools.contains { [.exhausted, .runsOut].contains($0.tightest?.forecast.outlook) }
                let detail = left.map { L("\(name) 的\(inline)还剩 \($0)%，按现在的速度撑得到重置。") } ?? L("按现在的速度，撑得到重置。")
                self = trouble ? .init(L("\(name) 够用"), lines: [name, L("够用")], detail, advice.tool) : .init(L("额度够用"), detail, advice.tool)
            }
            return
        }
        let gone = advice.runsOutAt.map { $0 <= now } ?? true
        let next = advice.switchTo.map { gone ? L("现在先用 \($0.title)。") : L("中间先换 \($0.title)。") } ?? (tools.count < 2 ? "" : L("其他工具也不够用。"))
        if gone {
            let detail = Format.paragraph(Format.stop(Format.capital(resets)), next)
            if resets.isEmpty { self = .init(L("\(name) 用完了"), lines: [name, L("用完了")], detail, advice.tool); return }
            let wait = Format.duration(advice.backAt!.timeIntervalSince(now))
            self = .init(L("\(name) 用完了，还要等 \(wait)"), lines: [L("\(name) 用完了"), L("还要等 \(wait)")], detail, advice.tool)
            return
        }
        let end = advice.runsOutAt!
        let rest = Format.duration(end.timeIntervalSince(now))
        self = .init(L("\(name) 还能用 \(rest)"), lines: [name, L("还能用 \(rest)")],
                     Format.paragraph(Format.stop(Format.join(Format.clock(end, now: now, zone: zone, .runsOut), resets)), next), advice.tool)
    }
}
