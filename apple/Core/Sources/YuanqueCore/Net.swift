import Foundation

public struct ApiError: LocalizedError, Equatable {
    public let status: Int
    public let message: String
    public var errorDescription: String? { message }

    public init(_ status: Int, _ message: String) { (self.status, self.message) = (status, message) }
}

/// 所有网络请求都从这里走：不跟随重定向（令牌不能被带去别处），不留缓存和 Cookie。
public struct Http: Sendable {
    public typealias Send = @Sendable (URLRequest) async throws -> (Data, Int)

    private let send: Send

    public init(send: Send? = nil) {
        if let send { self.send = send; return }
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForRequest = 20
        config.timeoutIntervalForResource = 60
        config.httpCookieStorage = nil
        config.urlCache = nil
        let session = URLSession(configuration: config, delegate: NoRedirect(), delegateQueue: nil)
        self.send = { request in
            let (data, response) = try await session.data(for: request)
            return (data, (response as? HTTPURLResponse)?.statusCode ?? 0)
        }
    }

    public func callAsFunction(_ method: String = "GET", _ url: URL, token: String? = nil, body: Data? = nil) async throws -> (Data, Int) {
        var request = URLRequest(url: url)
        request.httpMethod = method
        if let token { request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization") }
        if let body {
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
            request.httpBody = body
        }
        return try await send(request)
    }

    private final class NoRedirect: NSObject, URLSessionTaskDelegate {
        func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse, newRequest request: URLRequest) async -> URLRequest? { nil }
    }

    /// 把网络错误说成人话。
    public static func explain(_ error: any Error) -> String {
        if let error = error as? ApiError { return error.message }
        guard let code = (error as? URLError)?.code else { return "连接失败" }
        return switch code {
        case .cannotFindHost, .dnsLookupFailed: "找不到这个地址"
        case .notConnectedToInternet, .networkConnectionLost: "没有网络"
        case .cannotConnectToHost: "连不上"
        case .timedOut: "连接超时"
        case .appTransportSecurityRequiresSecureConnection: "这个地址要用 https"
        case .secureConnectionFailed, .serverCertificateUntrusted, .serverCertificateHasBadDate, .serverCertificateNotYetValid, .serverCertificateHasUnknownRoot: "证书有问题，没有连接"
        default: "连接失败"
        }
    }
}

/// 按量付费服务的官方接口。Key 只发给它自己的服务商。
public struct KeyApi: Sendable {
    private let http: Http

    public init(_ http: Http) { self.http = http }

    public func read(_ account: AccountID, key: String, now: Date = .now) async throws -> [Reading] {
        switch account.provider {
        case .openRouter: Balances.openRouter(try await fetch("https://openrouter.ai/api/v1/key", key), account, at: now)
        case .deepSeek: Balances.deepSeek(try await fetch("https://api.deepseek.com/user/balance", key), account, at: now)
        default: []
        }
    }

    private func fetch(_ url: String, _ key: String) async throws -> Data {
        let (data, status) = try await http(URL(string: url)!, token: key)
        if status == 401 { throw ApiError(status, "Key 不对") }
        guard (200 ..< 300).contains(status) else { throw ApiError(status, "返回 \(status)") }
        return data
    }
}
