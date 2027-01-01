import Foundation

/// 界面用哪种语言。首选语言是中文就用中文，其他一律英文。
/// Mac 和 iPhone 的系统设置里都能给单个 App 另选语言，这里读到的就是选过之后的。
public enum Language: String, CaseIterable, Sendable {
    case chinese = "zh-Hans", english = "en"

    public static let system: Language = Locale.preferredLanguages.first?.hasPrefix("zh") == true ? .chinese : .english

    /// 测试里换语言用。
    @TaskLocal public static var current = Language.system

    public static var isChinese: Bool { current == .chinese }

    /// 中文就写在代码里，英文在 Resources/en.json，一句对一句。有没有漏的由 apple/words.py 查。
    static let words: [String: String] = Bundle.module.url(forResource: "en", withExtension: "json")
        .flatMap { try? JSONDecoder().decode([String: String].self, from: Data(contentsOf: $0)) } ?? [:]
}

/// 界面上的一句话，里面的数字和名字单独放着，换语言时位置可以变。
public struct Phrase: ExpressibleByStringInterpolation, Sendable {
    let key: String
    let values: [String]

    public init(stringLiteral value: String) { (key, values) = (value, []) }
    public init(stringInterpolation: Interpolation) { (key, values) = (stringInterpolation.key, stringInterpolation.values) }

    public struct Interpolation: StringInterpolationProtocol {
        var key = "", values: [String] = []

        public init(literalCapacity: Int, interpolationCount: Int) {}
        public mutating func appendLiteral(_ literal: String) { key += literal }
        public mutating func appendInterpolation(_ value: some CustomStringConvertible) {
            key += "{\(values.count)}"
            values.append(value.description)
        }
    }

    func text(_ language: Language) -> String {
        let text = language == .chinese ? key : Language.words[key] ?? key
        guard !values.isEmpty else { return text }
        return text.replacing(/\{(\d)(?:\|([^|}]*)\|([^|}]*))?\}/) { match in
            guard let n = Int(match.1), n < values.count else { return String(match.0) }
            // {0|day|days}：英文的单复数
            return match.2.map { String(values[n] == "1" ? $0 : match.3!) } ?? values[n]
        }
    }
}

/// 界面上的每句话都从这里过，按现在的语言写出来。
public func L(_ phrase: Phrase) -> String { phrase.text(.current) }
