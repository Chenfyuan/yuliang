import SwiftUI
import YuanqueCore

/// 第一次打开：找到了什么，差哪一步。
struct WelcomePage: View {
    @Environment(Desk.self) private var desk

    var body: some View {
        let found = desk.board.accounts.filter { !$0.account.provider.usesKey }
        let others = Provider.allCases.filter { provider in !desk.board.accounts.contains { $0.account.provider == provider } }
        PageView(title: L("概览")) {
            Text(L("额度还能用多久，一眼看到")).font(.system(size: 28, weight: .semibold)).accessibilityAddTraits(.isHeader).padding(.top, 12)
            Text(intro(found.count)).font(.title3).foregroundStyle(.secondary).padding(.top, 2).padding(.bottom, 20)
            VStack(spacing: 8) { ForEach(found) { FoundCard(card: $0) } }
            if !others.isEmpty {
                Heading(L("还用别的吗"))
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 180), spacing: 8)], spacing: 8) {
                    ForEach(others, id: \.self) { OtherCard(provider: $0) }
                }
            }
            HStack(spacing: 8) {
                if desk.board.accounts.contains(where: \.hasData) { Button(L("进入概览")) { desk.enter() }.buttonStyle(.borderedProminent) }
                Button(L("先用示例数据看看")) { desk.showSample(true) }
            }
            .controlSize(.large).buttonBorderShape(.capsule).padding(.top, 24)
        }
    }

    private func intro(_ count: Int) -> String {
        let promise = L("圆缺只读用量数字，不碰你的密码和对话。")
        if desk.engine.installed.isEmpty { return Format.paragraph(L("正在找这台电脑上装了哪些工具。"), promise) }
        return Format.paragraph(count == 0 ? L("这台电脑上还没找到支持的工具，装好以后会自动出现。") : L("在这台电脑上找到了 \(count) 个工具。"), promise)
    }
}

private struct FoundCard: View {
    let card: AccountCard
    @Environment(Desk.self) private var desk

    var body: some View {
        Panel {
            HStack(spacing: 14) {
                Gauge(card: card, size: 36)
                VStack(alignment: .leading, spacing: 2) {
                    Text(card.title).fontWeight(.semibold)
                    Text(card.main.map { L("已经读到了：\($0.kind.quota)剩 \(Format.percent($0.left))%") } ?? card.note).font(.callout).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                if card.hasData { DoneMark(text: L("可以用了")) }
                else if let fix = card.fix { Button(fix.button) { desk.sheet = .fix(fix) }.buttonStyle(.borderedProminent).buttonBorderShape(.capsule).controlSize(.large) }
            }
        }
        .fixedSize(horizontal: false, vertical: true)
    }
}

private struct OtherCard: View {
    let provider: Provider
    @Environment(Desk.self) private var desk

    var body: some View {
        let content = Panel(padding: 14) {
            HStack(spacing: 14) {
                Glyph(provider.glyph, size: 18)
                VStack(alignment: .leading, spacing: 2) {
                    Text(provider.name)
                    Text(provider.usesKey ? L("填 Key") : L("装了就自动读")).font(.callout).foregroundStyle(.secondary)
                }
            }
        }
        if provider.usesKey { Button { desk.sheet = .key(provider, nil) } label: { content }.buttonStyle(.plain) } else { content }
    }
}
