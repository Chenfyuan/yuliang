import Foundation

/// 存盘和同步用的格式，和其他平台一致：时间写成 UTC 的 2027-01-01T08:00:00.123Z，空的字段不写。
public enum Wire {
    public static func encode(_ value: some Encodable, pretty: Bool = false) -> Data {
        let encoder = JSONEncoder()
        encoder.outputFormatting = pretty ? [.prettyPrinted, .sortedKeys, .withoutEscapingSlashes] : [.sortedKeys, .withoutEscapingSlashes]
        encoder.dateEncodingStrategy = .custom { date, encoder in
            var container = encoder.singleValueContainer()
            try container.encode(Instant.text(date))
        }
        // 这些类型里没有写不出来的东西
        return try! encoder.encode(value)
    }

    public static func line(_ value: some Encodable) -> String { String(decoding: encode(value), as: UTF8.self) + "\n" }

    public static func decode<T: Decodable>(_ type: T.Type, from data: Data) -> T? {
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .custom { decoder in
            let container = try decoder.singleValueContainer()
            guard let date = Instant.parse(try container.decode(String.self)) else {
                throw DecodingError.dataCorruptedError(in: container, debugDescription: "not a time")
            }
            return date
        }
        return try? decoder.decode(type, from: data)
    }

    /// 别的电脑或后端可能比这里新，认不出的那一条跳过，不影响其他的。
    public static func lenient<T: Decodable>(_ type: T.Type, from data: Data) -> [T]? {
        decode([Maybe<T>].self, from: data)?.compactMap(\.value)
    }

    public static func lines<T: Decodable>(_ type: T.Type, in text: String) -> [T] {
        text.split(whereSeparator: \.isNewline).compactMap { decode(type, from: Data($0.utf8)) }
    }

    private struct Maybe<T: Decodable>: Decodable {
        let value: T?
        init(from decoder: any Decoder) { value = try? T(from: decoder) }
    }
}

/// 时间文字和时间互转。各家写的小数位数不一样，系统自带的要先知道有没有小数，这里都认。
public enum Instant {
    public static func parse(_ text: some StringProtocol) -> Date? {
        let b = Array(text.utf8)
        guard b.count >= 20, b[4] == 45, b[7] == 45, b[10] | 32 == 116, b[13] == 58, b[16] == 58 else { return nil }
        func number(_ from: Int, _ length: Int) -> Int? {
            var n = 0
            for i in from ..< from + length {
                guard i < b.count, (48 ... 57).contains(b[i]) else { return nil }
                n = n * 10 + Int(b[i] - 48)
            }
            return n
        }
        guard let year = number(0, 4), let month = number(5, 2), let day = number(8, 2), let hour = number(11, 2), let minute = number(14, 2), let second = number(17, 2),
              (1 ... 12).contains(month), (1 ... 31).contains(day), hour < 24, minute < 60, second <= 60 else { return nil }
        var at = 19
        var fraction = 0.0
        if b[at] == 46 {
            at += 1
            var unit = 0.1
            while at < b.count, (48 ... 57).contains(b[at]) {
                fraction += Double(b[at] - 48) * unit
                unit /= 10
                at += 1
            }
        }
        guard at < b.count else { return nil }
        var offset = 0
        switch b[at] {
        case 90, 122: guard at == b.count - 1 else { return nil }
        case 43, 45:
            guard let hours = number(at + 1, 2), let minutes = number(at + (at + 3 < b.count && b[at + 3] == 58 ? 4 : 3), 2) else { return nil }
            offset = (hours * 60 + minutes) * (b[at] == 43 ? 60 : -60)
        default: return nil
        }
        let seconds = days(year, month, day) * 86400 + hour * 3600 + minute * 60 + second - offset
        return Date(timeIntervalSince1970: Double(seconds) + fraction)
    }

    /// 精确到毫秒，正好是整秒就不写小数。
    public static func text(_ date: Date) -> String {
        let total = Int64((date.timeIntervalSince1970 * 1000).rounded())
        let (seconds, millis) = (Int(floorDivide(total, 1000)), Int(total - floorDivide(total, 1000) * 1000))
        let day = Int(floorDivide(Int64(seconds), 86400))
        let rest = seconds - day * 86400
        let (y, m, d) = civil(day)
        func two(_ n: Int) -> String { n < 10 ? "0\(n)" : "\(n)" }
        let year = String(repeating: "0", count: max(0, 4 - "\(y)".count)) + "\(y)"
        let fraction = millis == 0 ? "" : "." + String(repeating: "0", count: 3 - "\(millis)".count) + "\(millis)"
        return "\(year)-\(two(m))-\(two(d))T\(two(rest / 3600)):\(two(rest / 60 % 60)):\(two(rest % 60))\(fraction)Z"
    }

    private static func floorDivide(_ a: Int64, _ b: Int64) -> Int64 { a >= 0 ? a / b : -((-a + b - 1) / b) }

    /// 公历日期到 1970 年 1 月 1 日的天数。
    private static func days(_ year: Int, _ month: Int, _ day: Int) -> Int {
        let y = month <= 2 ? year - 1 : year
        let era = (y >= 0 ? y : y - 399) / 400
        let yoe = y - era * 400
        let doy = (153 * (month + (month > 2 ? -3 : 9)) + 2) / 5 + day - 1
        return era * 146_097 + yoe * 365 + yoe / 4 - yoe / 100 + doy - 719_468
    }

    private static func civil(_ days: Int) -> (Int, Int, Int) {
        let z = days + 719_468
        let era = (z >= 0 ? z : z - 146_096) / 146_097
        let doe = z - era * 146_097
        let yoe = (doe - doe / 1460 + doe / 36524 - doe / 146_096) / 365
        let doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        let mp = (5 * doy + 2) / 153
        let month = mp < 10 ? mp + 3 : mp - 9
        return (yoe + era * 400 + (month <= 2 ? 1 : 0), month, doy - (153 * mp + 2) / 5 + 1)
    }
}
