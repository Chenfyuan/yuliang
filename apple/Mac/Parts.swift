import SwiftUI
import YuanqueCore

/// 一块卡片。
struct Panel<Content: View>: View {
    var padding: CGFloat = 16
    @ViewBuilder let content: Content

    var body: some View {
        content.padding(padding).frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .background(Color.card, in: .rect(cornerRadius: Color.cardRadius))
            .overlay { RoundedRectangle(cornerRadius: Color.cardRadius).strokeBorder(Color.hairline) }
    }
}

/// 一组设置，行和行之间有细线。
struct Rows<Content: View>: View {
    @ViewBuilder let content: Content

    var body: some View {
        // 每行顶上都带一条线，第一行的那条藏到边框外面
        VStack(spacing: 0) { content }.padding(.top, -1).background(Color.card).clipShape(.rect(cornerRadius: Color.cardRadius))
            .overlay { RoundedRectangle(cornerRadius: Color.cardRadius).strokeBorder(Color.hairline) }
    }
}

struct Row<Icon: View, End: View>: View {
    let title: String
    var note = ""
    @ViewBuilder let end: End
    @ViewBuilder let icon: Icon

    var body: some View {
        HStack(spacing: 14) {
            icon.foregroundStyle(.blue).frame(width: 20)
            VStack(alignment: .leading, spacing: 2) {
                Text(title)
                if !note.isEmpty { Text(note).font(.callout).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true) }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            end
        }
        .padding(.horizontal, 16).padding(.vertical, 9).frame(minHeight: 46)
        .overlay(alignment: .top) { Rectangle().fill(Color.hairline).frame(height: 1).padding(.horizontal, 14) }
        .accessibilityElement(children: .contain)
    }
}

extension Row where Icon == Image {
    init(_ symbol: String, _ title: String, _ note: String = "", @ViewBuilder end: () -> End) { self.init(title: title, note: note, end: end) { Image(systemName: symbol) } }
}

extension Row where Icon == Glyph {
    init(_ provider: Provider, _ title: String, _ note: String = "", @ViewBuilder end: () -> End) { self.init(title: title, note: note, end: end) { Glyph(provider.glyph, size: 18) } }
}

struct Heading: View {
    let text: String
    init(_ text: String) { self.text = text }

    var body: some View { Text(text).font(.headline).padding(.top, 20).padding(.bottom, 8).accessibilityAddTraits(.isHeader) }
}

struct DoneMark: View {
    var text = L("已添加")

    var body: some View {
        HStack(spacing: 6) {
            Image(systemName: "checkmark").foregroundStyle(.blue).fontWeight(.medium)
            Text(text).foregroundStyle(.secondary)
        }
        .fixedSize()
    }
}

/// 顶上的一条提示：哪里不对，怎么办。
struct NoticeBar: View {
    let title: String
    let text: String
    var symbol = "exclamationmark.circle.fill"
    var button = ""
    var action: () -> Void = {}

    var body: some View {
        HStack(alignment: .top, spacing: 12) {
            Image(systemName: symbol).foregroundStyle(Color.caution).font(.title3)
            VStack(alignment: .leading, spacing: 3) {
                Text(title).fontWeight(.semibold)
                Text(text).font(.callout).foregroundStyle(.secondary)
            }
            .fixedSize(horizontal: false, vertical: true).frame(maxWidth: .infinity, alignment: .leading)
            if !button.isEmpty { Button(button, action: action).buttonBorderShape(.capsule).fixedSize() }
        }
        .padding(14).background(Color.noticeBack, in: .rect(cornerRadius: Color.cardRadius))
        .overlay { RoundedRectangle(cornerRadius: Color.cardRadius).strokeBorder(Color.hairline) }
    }
}

/// 一页：可以滚动，两边留一样的边距。
struct PageView<Content: View>: View {
    let title: String
    @ViewBuilder let content: Content
    @Environment(Desk.self) private var desk

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) { content }.padding(.horizontal, 24).padding(.top, 10).padding(.bottom, 28)
                .frame(maxWidth: 1040, alignment: .leading).frame(maxWidth: .infinity)
        }
        .navigationTitle(title)
        .toolbar {
            ToolbarItem(placement: .primaryAction) {
                Button(L("刷新"), systemImage: "arrow.clockwise") { desk.engine.refresh() }.help(L("刷新")).disabled(desk.board.isSample)
            }
        }
    }
}

/// 两列的格子，同一行一样高。
struct Pairs<Item: Identifiable, Cell: View>: View {
    let items: [Item]
    @ViewBuilder let cell: (Item) -> Cell

    var body: some View {
        VStack(spacing: 12) {
            ForEach(Array(stride(from: 0, to: items.count, by: 2)), id: \.self) { i in
                HStack(alignment: .top, spacing: 12) {
                    cell(items[i])
                    if i + 1 < items.count { cell(items[i + 1]) } else { Color.clear.frame(maxWidth: .infinity, maxHeight: 1) }
                }
                .fixedSize(horizontal: false, vertical: true)
            }
        }
    }
}
