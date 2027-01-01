import Foundation
import os

/// 界面用哪种语言。规则见 docs/文案.md：首选语言是中文就用简体中文，其他一律英文，设置里能改。
public enum Language: String, Codable, CaseIterable, Sendable {
    case chinese = "zh-Hans", english = "en"

    public static let system: Language = Locale.preferredLanguages.first?.hasPrefix("zh") == true ? .chinese : .english

    private static let chosen = OSAllocatedUnfairLock<Language?>(initialState: nil)

    /// 测试里换语言用。
    @TaskLocal static var testing: Language?

    public static var current: Language { testing ?? chosen.withLock { $0 } ?? system }

    static var isChinese: Bool { current == .chinese }

    /// 设置里选的，空的就是跟随系统。
    public static func choose(_ language: Language?) { chosen.withLock { $0 = language } }

    /// 语言的名字总用它自己写。
    public var label: String { self == .chinese ? "简体中文" : "English" } // 两种语言一样

    struct Entry: Decodable {
        /// 单数时的写法，没有就和复数一样。
        let one: String?
        let other: String

        enum CodingKeys: CodingKey { case one, other }

        init(from decoder: any Decoder) throws {
            if let text = try? decoder.singleValueContainer().decode(String.self) { (one, other) = (nil, text); return }
            let c = try decoder.container(keyedBy: CodingKeys.self)
            (one, other) = (try c.decode(String.self, forKey: .one), try c.decode(String.self, forKey: .other))
        }
    }

    /// 中文写在代码里，英文在 Resources/en.json，一句对一句。
    /// 各平台共用的句子以 docs/words.json 为准，由 apple/words.py 核对，也查有没有漏的。
    static let words: [String: Entry] = Bundle.module.url(forResource: "en", withExtension: "json")
        .flatMap { try? JSONDecoder().decode([String: Entry].self, from: Data(contentsOf: $0)) } ?? [:]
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

    func text(_ language: Language, _ name: String? = nil) -> String {
        var text = key
        if language == .english, let entry = Language.words[name.map { "\(key)#\($0)" } ?? key] { text = values.last == "1" ? entry.one ?? entry.other : entry.other }
        guard !values.isEmpty else { return text }
        func value(_ place: Substring) -> String { Int(place).flatMap { $0 < values.count ? values[$0] : nil } ?? "" }
        // {1|time|times}：一句里有几个数时，每个数自己挑单复数
        return text.replacing(/\{(\d)\|([^|}]*)\|([^}]*)\}/) { value($0.1) == "1" ? $0.2 : $0.3 }.replacing(/\{(\d)\}/) { value($0.1) }
    }
}

/// 界面上的每句话都从这里过，按现在的语言写出来。
/// 同一句中文在两处的英文不一样时，再写上它在 docs/words.json 里的名字。
public func L(_ phrase: Phrase, _ name: String? = nil) -> String { phrase.text(.current, name) }
