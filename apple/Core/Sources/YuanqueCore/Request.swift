import Foundation

/// 一个最简单的 HTTP 请求。只给“同步到手机”用：一次一问一答，答完就断开。
struct Request: Equatable {
    /// 请求里只会有配对码和设备的名字，再大的一定不对。
    static let limit = 64 * 1024

    var method = ""
    var path = ""
    var query: [String: String] = [:]
    var token: String?
    var body = Data()

    enum Progress: Equatable { case more, bad, done(Request) }

    static func read(_ data: Data) -> Progress {
        guard data.count <= limit + 16 * 1024 else { return .bad }
        guard let end = data.range(of: Data("\r\n\r\n".utf8)) else { return data.count > 16 * 1024 ? .bad : .more }
        let lines = String(decoding: data[..<end.lowerBound], as: UTF8.self).components(separatedBy: "\r\n")
        let first = lines[0].split(separator: " ")
        guard first.count == 3, first[2].hasPrefix("HTTP/1."), let url = URLComponents(string: String(first[1])) else { return .bad }
        var request = Request(method: String(first[0]), path: url.path)
        for item in url.queryItems ?? [] { request.query[item.name] = item.value }
        var length = 0, isChunked = false
        for line in lines.dropFirst() {
            guard let colon = line.firstIndex(of: ":") else { return .bad }
            let value = line[line.index(after: colon)...].trimmingCharacters(in: .whitespaces)
            switch line[..<colon].lowercased() {
            case "content-length":
                guard let n = Int(value), n >= 0, n <= limit else { return .bad }
                length = n
            case "transfer-encoding":
                guard value.lowercased() == "chunked" else { return .bad }
                isChunked = true
            case "authorization": if value.lowercased().hasPrefix("bearer ") { request.token = value.dropFirst(7).trimmingCharacters(in: .whitespaces) }
            default: break
            }
        }
        let body = data[end.upperBound...]
        if isChunked {
            switch chunks(body) {
            case .bad: return .bad
            case .more: return .more
            case let .done(whole): request.body = whole
            }
            return .done(request)
        }
        guard body.count >= length else { return .more }
        request.body = Data(body.prefix(length))
        return .done(request)
    }

    private enum Chunks { case more, bad, done(Data) }

    /// 分段发来的内容拼起来。
    private static func chunks(_ sent: Data) -> Chunks {
        var rest = sent, whole = Data()
        while let line = rest.range(of: Data("\r\n".utf8)) {
            let size = String(decoding: rest[..<line.lowerBound], as: UTF8.self).prefix { $0 != ";" }.trimmingCharacters(in: .whitespaces)
            guard let length = Int(size, radix: 16), (0 ... limit).contains(length), whole.count + length <= limit else { return .bad }
            if length == 0 { return .done(whole) }
            guard rest.distance(from: line.upperBound, to: rest.endIndex) >= length + 2 else { return .more }
            let end = line.upperBound + length
            whole += rest[line.upperBound ..< end]
            rest = rest[(end + 2)...]
        }
        return rest.count > 1024 ? .bad : .more
    }
}

struct Reply: Equatable {
    var status: Int
    var body = Data()
    var isJSON = true

    var data: Data {
        let words = [200: "OK", 400: "Bad Request", 401: "Unauthorized", 403: "Forbidden", 404: "Not Found", 410: "Gone"]
        let head = "HTTP/1.1 \(status) \(words[status] ?? "Error")\r\nContent-Type: \(isJSON ? "application/json" : "text/plain")\r\nContent-Length: \(body.count)\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n"
        return Data(head.utf8) + body
    }
}
