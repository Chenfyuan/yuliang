import Foundation

/// 改用户的 settings.json 用的：原来的顺序和数字的写法都留着，只动要动的那一项。
/// 格式不对、有注释或者有重复的键都当作坏的，不去碰它。
enum OrderedJSON: Equatable {
    case object([Member])
    case array([OrderedJSON])
    case text(String)
    /// 数字、true、false、null，照原样留着。
    case raw(String)

    struct Member: Equatable {
        var key: String
        var value: OrderedJSON
    }

    init?(_ source: String) {
        var parser = Parser(Array(source.unicodeScalars))
        guard let value = parser.document() else { return nil }
        self = value
    }

    subscript(_ key: String) -> OrderedJSON? {
        get { if case let .object(members) = self { members.first { $0.key == key }?.value } else { nil } }
        set {
            guard case var .object(members) = self else { return }
            let place = members.firstIndex { $0.key == key }
            switch (place, newValue) {
            case let (place?, value?): members[place].value = value
            case let (place?, nil): members.remove(at: place)
            case let (nil, value?): members.append(Member(key: key, value: value))
            case (nil, nil): break
            }
            self = .object(members)
        }
    }

    var string: String? { if case let .text(text) = self { text } else { nil } }

    func written(_ indent: String = "") -> String {
        let inner = indent + "  "
        switch self {
        case let .object(members):
            return members.isEmpty ? "{}" : "{\n" + members.map { "\(inner)\(Self.quoted($0.key)): \($0.value.written(inner))" }.joined(separator: ",\n") + "\n\(indent)}"
        case let .array(items):
            return items.isEmpty ? "[]" : "[\n" + items.map { inner + $0.written(inner) }.joined(separator: ",\n") + "\n\(indent)]"
        case let .text(text): return Self.quoted(text)
        case let .raw(text): return text
        }
    }

    private static func quoted(_ text: String) -> String {
        var out = "\""
        for c in text.unicodeScalars {
            switch c {
            case "\"": out += "\\\""
            case "\\": out += "\\\\"
            case "\n": out += "\\n"
            case "\r": out += "\\r"
            case "\t": out += "\\t"
            case _ where c.value < 0x20: out += "\\u" + String(repeating: "0", count: 4 - String(c.value, radix: 16).count) + String(c.value, radix: 16)
            default: out.unicodeScalars.append(c)
            }
        }
        return out + "\""
    }

    private struct Parser {
        let source: [Unicode.Scalar]
        var at = 0

        init(_ source: [Unicode.Scalar]) { self.source = source }

        mutating func document() -> OrderedJSON? {
            if source.first == "\u{FEFF}" { at = 1 }
            guard let value = value(depth: 0) else { return nil }
            skip()
            return at == source.count ? value : nil
        }

        private var next: Unicode.Scalar? { at < source.count ? source[at] : nil }

        private mutating func skip() { while let c = next, c == " " || c == "\n" || c == "\r" || c == "\t" { at += 1 } }

        private mutating func take(_ c: Unicode.Scalar) -> Bool {
            skip()
            guard next == c else { return false }
            at += 1
            return true
        }

        private mutating func value(depth: Int) -> OrderedJSON? {
            guard depth < 200 else { return nil }
            skip()
            switch next {
            case "{":
                at += 1
                var members: [Member] = []
                if take("}") { return .object(members) }
                repeat {
                    skip()
                    guard let key = text(), !members.contains(where: { $0.key == key }), take(":"), let value = value(depth: depth + 1) else { return nil }
                    members.append(Member(key: key, value: value))
                } while take(",")
                return take("}") ? .object(members) : nil
            case "[":
                at += 1
                var items: [OrderedJSON] = []
                if take("]") { return .array(items) }
                repeat {
                    guard let value = value(depth: depth + 1) else { return nil }
                    items.append(value)
                } while take(",")
                return take("]") ? .array(items) : nil
            case "\"": return text().map(OrderedJSON.text)
            default:
                let start = at
                while let c = next, c.properties.isAlphabetic || ("0" ... "9").contains(c) || "+-.".unicodeScalars.contains(c) { at += 1 }
                let word = String(String.UnicodeScalarView(source[start ..< at]))
                return ["true", "false", "null"].contains(word) || word.wholeMatch(of: /-?(0|[1-9][0-9]*)(\.[0-9]+)?([eE][+-]?[0-9]+)?/) != nil ? .raw(word) : nil
            }
        }

        private mutating func text() -> String? {
            guard next == "\"" else { return nil }
            at += 1
            var out = String.UnicodeScalarView()
            while let c = next {
                at += 1
                if c == "\"" { return String(out) }
                if c.value < 0x20 { return nil }
                guard c == "\\" else { out.append(c); continue }
                guard let e = next else { return nil }
                at += 1
                switch e {
                case "\"", "\\", "/": out.append(e)
                case "n": out.append("\n")
                case "t": out.append("\t")
                case "r": out.append("\r")
                case "b": out.append("\u{8}")
                case "f": out.append("\u{C}")
                case "u":
                    guard var code = hex() else { return nil }
                    if (0xD800 ..< 0xDC00).contains(code) {
                        guard next == "\\" else { return nil }
                        at += 1
                        guard next == "u" else { return nil }
                        at += 1
                        guard let low = hex(), (0xDC00 ..< 0xE000).contains(low) else { return nil }
                        code = 0x10000 + (code - 0xD800) << 10 + (low - 0xDC00)
                    }
                    guard let scalar = Unicode.Scalar(code) else { return nil }
                    out.append(scalar)
                default: return nil
                }
            }
            return nil
        }

        private mutating func hex() -> UInt32? {
            guard at + 4 <= source.count, let code = UInt32(String(String.UnicodeScalarView(source[at ..< at + 4])), radix: 16) else { return nil }
            at += 4
            return code
        }
    }
}
