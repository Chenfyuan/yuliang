#if os(macOS)
import Foundation
import Network
import Observation
import SystemConfiguration
import YuanqueCore

/// “同步到手机”：只在打开开关后监听，关掉马上停。谁能看、给什么由 PhoneDoor 管。
@MainActor @Observable public final class Porter {
    public let door: PhoneDoor
    /// 正在听的端口，没开是空的。
    public private(set) var port: Int?
    public private(set) var problem: String?

    @ObservationIgnored private let store: Store
    @ObservationIgnored private var listener: NWListener?
    @ObservationIgnored private var open: [ObjectIdentifier: NWConnection] = [:]
    static let usual = 8787

    public init(_ store: Store) { (self.store, door) = (store, PhoneDoor(store)) }

    /// 照设置里的开关来。有自己的后端时手机直接连后端，这台电脑不用听。
    public func follow() {
        if store.state.config.sharing, store.state.config.ends.isEmpty { if listener == nil { start(store.state.config.port ?? Self.usual) } } else { stop() }
    }

    /// 端口被占了就让系统挑一个空着的，记下来以后一直用，免得手机找不到。
    private func start(_ wanted: Int) {
        problem = nil
        let options = NWParameters.tcp
        options.allowLocalEndpointReuse = true
        // 下面只认得出 IPv4 的局域网地址，就只听 IPv4
        (options.defaultProtocolStack.internetProtocol as? NWProtocolIP.Options)?.version = .v4
        guard let listener = try? NWListener(using: options, on: wanted == 0 ? .any : NWEndpoint.Port(rawValue: UInt16(clamping: wanted)) ?? .any) else { return problem = L("没能打开，重新开一次试试") }
        self.listener = listener
        listener.newConnectionHandler = { [weak self] connection in MainActor.assumeIsolated { self?.greet(connection) } }
        listener.stateUpdateHandler = { [weak self, weak listener] state in
            MainActor.assumeIsolated {
                guard let self, let listener, self.listener === listener else { return }
                switch state {
                case .ready:
                    self.port = listener.port.map { Int($0.rawValue) }
                    if let port = self.port, port != self.store.state.config.port { self.store.configure { $0.port = port } }
                case .failed:
                    listener.cancel()
                    self.listener = nil
                    self.port = nil
                    if wanted != 0 { self.start(0) } else { self.problem = L("没能打开，重新开一次试试") }
                default: break
                }
            }
        }
        listener.start(queue: .main)
    }

    public func stop() {
        listener?.cancel()
        for connection in open.values { connection.cancel() }
        (listener, port, problem, open) = (nil, nil, nil, [:])
        door.forget()
    }

    private func greet(_ connection: NWConnection) {
        guard Self.isNear(connection.endpoint), open.count < 32 else { return connection.cancel() }
        let id = ObjectIdentifier(connection)
        open[id] = connection
        connection.stateUpdateHandler = { [weak self] state in
            switch state {
            case .failed, .cancelled: MainActor.assumeIsolated { _ = self?.open.removeValue(forKey: id) }
            default: break
            }
        }
        connection.start(queue: .main)
        listen(connection, Data())
        // 连上了又不说话的，不一直等
        Task { [weak self] in
            try? await Task.sleep(for: .seconds(20))
            self?.open[id]?.cancel()
        }
    }

    /// 有的 Mac 直接有公网地址，而这里传的没有加密，所以只理局域网和 Tailscale 来的，别的不回话。
    nonisolated static func isNear(_ from: NWEndpoint) -> Bool {
        guard case let .hostPort(host: .ipv4(ip), port: _) = from else { return false }
        return Address.isPrivate(ip.rawValue.map { String($0) }.joined(separator: "."))
    }

    private func listen(_ connection: NWConnection, _ heard: Data) {
        connection.receive(minimumIncompleteLength: 1, maximumLength: 64 * 1024) { [weak self] data, _, isEnd, error in
            MainActor.assumeIsolated {
                guard let self, error == nil else { return connection.cancel() }
                let heard = heard + (data ?? Data())
                if let reply = self.door.answer(heard) {
                    connection.send(content: reply, contentContext: .finalMessage, isComplete: true, completion: .contentProcessed { _ in connection.cancel() })
                } else if isEnd { connection.cancel() } else { self.listen(connection, heard) }
            }
        }
    }

    /// 手机可以试的地址，最可能通的在前：局域网的 IP、Tailscale 的 IP，最后是换了 IP 也不变的 .local 名字。
    public var addresses: [URL] {
        guard let port else { return [] }
        let local = (SCDynamicStoreCopyLocalHostName(nil) as String?).map { "\($0).local" }
        return (Self.ips() + [local].compactMap { $0 }).compactMap { Address.check("http://\($0):\(port)").url }
    }

    /// 二维码里的内容。
    public var link: PairLink? { door.code.map { PairLink(code: $0.text, name: store.device?.name ?? "Mac", addresses: addresses) } }

    private static func ips() -> [String] {
        var first: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&first) == 0 else { return [] }
        defer { freeifaddrs(first) }
        let reachable = routed()
        var found: [(rank: Int, name: String, ip: String)] = []
        for entry in sequence(first: first, next: { $0?.pointee.ifa_next }) {
            guard let entry = entry?.pointee, let address = entry.ifa_addr, address.pointee.sa_family == UInt8(AF_INET), entry.ifa_flags & UInt32(IFF_UP) != 0, entry.ifa_flags & UInt32(IFF_LOOPBACK) == 0 else { continue }
            var text = [CChar](repeating: 0, count: Int(NI_MAXHOST))
            guard getnameinfo(address, socklen_t(address.pointee.sa_len), &text, socklen_t(text.count), nil, 0, NI_NUMERICHOST) == 0 else { continue }
            let ip = String(decoding: text.prefix { $0 != 0 }.map(UInt8.init(bitPattern:)), as: UTF8.self), name = String(cString: entry.ifa_name)
            // 没有网关的多半是虚拟机和容器自己的网，手机到不了
            let parts = ip.split(separator: ".").compactMap { Int($0) }, isTail = parts.count == 4 && parts[0] == 100 && (64 ... 127).contains(parts[1])
            if isTail || (Address.check("http://\(ip)").url != nil && reachable.contains(name)) { found.append((isTail ? 1 : 0, name, ip)) }
        }
        return found.sorted { ($0.rank, $0.name) < ($1.rank, $1.name) }.map(\.ip)
    }

    /// 有网关的网卡。
    private static func routed() -> Set<String> {
        let services = SCDynamicStoreCopyMultiple(nil, nil, ["State:/Network/Service/[^/]+/IPv4"] as CFArray) as? [String: [String: Any]] ?? [:]
        return Set(services.values.filter { $0["Router"] != nil }.compactMap { $0["InterfaceName"] as? String })
    }
}
#endif
