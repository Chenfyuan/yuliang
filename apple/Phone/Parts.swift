import SwiftUI
import YuanqueCore

/// 一块卡片。
struct Panel<Content: View>: View {
    @ViewBuilder let content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 0) { content }.padding(.horizontal, 18).padding(.vertical, 16).frame(maxWidth: .infinity, alignment: .leading)
            .background(Color.card, in: .rect(cornerRadius: Color.cardRadius))
    }
}

/// 一组行，中间有细线。
struct Rows<Content: View>: View {
    @ViewBuilder let content: Content

    var body: some View {
        // 每行顶上都带一条线，第一行的那条推到外面裁掉
        VStack(spacing: 0) { content }.padding(.top, -1).background(Color.card).clipShape(.rect(cornerRadius: Color.cardRadius))
    }
}

struct Row<Lead: View, End: View>: View {
    let title: String
    var note = ""
    var isQuiet = false
    @ViewBuilder let lead: Lead
    @ViewBuilder let end: End
    @Environment(\.dynamicTypeSize) private var type

    var body: some View {
        // 字放得很大时，右边的数字换到下一行
        let layout = type.isAccessibilitySize ? AnyLayout(VStackLayout(alignment: .leading, spacing: 8)) : AnyLayout(HStackLayout(spacing: 14))
        layout {
            HStack(spacing: 14) {
                lead
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).fontWeight(note.isEmpty ? .regular : .semibold).foregroundStyle(isQuiet ? .secondary : .primary).lineLimit(2).truncationMode(.middle)
                    if !note.isEmpty { Text(note).font(.subheadline).foregroundStyle(.secondary) }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            end
        }
        .padding(.horizontal, 16).padding(.vertical, 10).frame(minHeight: note.isEmpty ? 52 : 68)
        .overlay(alignment: .top) { Rectangle().fill(Color.hairline).frame(height: 1).padding(.leading, Lead.self == EmptyView.self ? 18 : 68).padding(.trailing, 16) }
        .contentShape(.rect)
    }
}

extension Row where Lead == EmptyView {
    init(_ title: String, @ViewBuilder end: () -> End) { self.init(title: title, lead: { EmptyView() }, end: end) }
}

/// 首页和提示页顶上的大字。
struct Big: View {
    let lines: [String]
    let detail: String

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            VStack(alignment: .leading, spacing: 0) { ForEach(lines, id: \.self) { Text($0).minimumScaleFactor(0.75) } }
                .font(.system(.largeTitle, weight: .bold)).accessibilityElement(children: .combine).accessibilityAddTraits(.isHeader)
            Text(detail).font(.callout).foregroundStyle(.secondary)
        }
        .fixedSize(horizontal: false, vertical: true).padding(.horizontal, 4).frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// 哪里不对，怎么办。
struct NoticeBar: View {
    let title: String
    let text: String
    var symbol = "exclamationmark.circle"
    var button = ""
    var action: () -> Void = {}

    var body: some View {
        HStack(alignment: .top, spacing: 13) {
            Image(systemName: symbol).font(.title3).foregroundStyle(Color.caution)
            VStack(alignment: .leading, spacing: 4) {
                Text(title).font(.callout).fontWeight(.semibold)
                Text(text).font(.subheadline).foregroundStyle(.secondary)
                if !button.isEmpty { Button(button, action: action).font(.subheadline.weight(.semibold)).padding(.top, 4) }
            }
            .fixedSize(horizontal: false, vertical: true).frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(16).background(Color(light: 0xFFEFD6, dark: 0x382A14), in: .rect(cornerRadius: Color.cardRadius))
    }
}

/// 一整页：灰底，可以滚动，下拉马上再问一次。
struct Page<Content: View>: View {
    @ViewBuilder let content: Content
    @Environment(Desk.self) private var desk

    var body: some View {
        ScrollView { VStack(spacing: 12) { content }.padding(.horizontal, 16).padding(.bottom, 24) }
            .background(Color(uiColor: .systemGroupedBackground))
            .refreshable { if !desk.board.isSample { await desk.store.refreshNow(); desk.compute() } }
    }
}

struct WideButton: View {
    let title: String
    let symbol: String
    var isMain = true
    let action: () -> Void

    var body: some View {
        let button = Button(action: action) { Label(title, systemImage: symbol).fontWeight(.semibold).frame(maxWidth: .infinity).padding(.vertical, 4) }.controlSize(.large).buttonBorderShape(.capsule)
        if isMain { button.buttonStyle(.borderedProminent) } else { button.buttonStyle(.bordered) }
    }
}

struct DoneMark: View {
    var body: some View { Label { Text(L("已添加")).foregroundStyle(.secondary) } icon: { Image(systemName: "checkmark").foregroundStyle(.blue) }.font(.subheadline).fixedSize() }
}

/// 列表里的图标，都占一样宽。
struct Icon: View {
    private let symbol: String
    init(_ symbol: String) { self.symbol = symbol }

    var body: some View { Image(systemName: symbol).font(.title3).foregroundStyle(.blue).frame(width: 30) }
}
