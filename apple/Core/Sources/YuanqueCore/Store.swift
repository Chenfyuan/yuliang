import Foundation
import Observation

/// 问一次的结果。trouble 为空就是拿到了。
public struct Answer: Sendable, Equatable {
    public var readings: [Reading] = []
    public var trouble: Trouble?
    public var problem: String?
    /// 用户点一下就能解决的话，要做什么。
    public var fix: Fix?
    /// 问不到，但还有日志可看，不算读不到。
    public var partial = false
    public var plan: String?

    public init(_ readings: [Reading], plan: String? = nil) { (self.readings, self.plan) = (readings, plan) }

    public init(_ trouble: Trouble, _ problem: String? = nil, fix: Fix? = nil, partial: Bool = false) {
        (self.trouble, self.problem, self.fix, self.partial) = (trouble, problem, fix, partial)
    }
}

/// 一个端现在连得怎么样。
public struct EndStatus: Equatable, Sendable {
    public var okAt: Date?
    public var problem: String?
}

/// 存盘、提醒、查 Key 类的服务和同步，Mac 和 iPhone 共用。界面只看 state，别的都是它自己的事。
@MainActor @Observable public final class Store {
    public private(set) var state: AppState
    public private(set) var spends: [Spend] = []
    public private(set) var ends: [String: EndStatus] = [:]
    /// “先用示例数据看看”开着。
    public var showsSample = false

    /// 有新提醒要发。
    @ObservationIgnored public var notify: (_ title: String, _ body: String) -> Void = { _, _ in }
    /// 数字、设置或者账户变了。小组件靠它知道该更新了。
    @ObservationIgnored public var changed: () -> Void = {}

    public let folder: Folder
    public let jobs = Jobs()
    @ObservationIgnored private let secrets: any SecretStore
    @ObservationIgnored private let http: Http
    @ObservationIgnored private var ledger: Ledger
    @ObservationIgnored private var remotes: [String: Remote]
    @ObservationIgnored private var fails: [String: Int] = [:]
    /// 这台设备自己数出来的用量，和同步来的分开放。
    @ObservationIgnored private var ownSpends: [Spend] = []
    @ObservationIgnored private var pushed: [String: Pushed] = [:]

    /// 从一个端拿到的最近一份。读数在流水里，不在这里。
    private struct Remote: Codable {
        var cursor: String?
        var devices: [DeviceInfo] = []
        var accounts: [SyncAccount] = []
        var usage: [Spend] = []
        var at: Date?
    }

    /// 往端推到哪里了。
    private struct Pushed: Codable {
        var until: Date?
        var usage: [Spend] = []
    }

    public init(_ folder: Folder, secrets: any SecretStore, http: Http = Http()) {
        (self.folder, self.secrets, self.http) = (folder, secrets, http)
        ledger = Ledger(folder)
        func load<T: Decodable>(_ name: String, _ type: T.Type) -> T? { folder.read(name).flatMap { Wire.decode(type, from: Data($0.utf8)) } }
        remotes = load("remotes.json", [String: Remote].self) ?? [:]
        pushed = load("pushed.json", [String: Pushed].self) ?? [:]
        state = AppState(config: load("config.json", Config.self) ?? Config())
        for (id, remote) in remotes { ends[id] = EndStatus(okAt: remote.at) }
        // 上次问到的套餐名和毛病先用着，问过再换
        state.tracked = (load("tracked.json", [Tracked].self) ?? []).map { entry in
            var entry = entry
            entry.asked = entry.trouble != nil
            return entry
        }
        rebuild()
    }

    /// 界面上看的那份。
    public var shown: AppState { showsSample ? Sample.state(.now, state.config) : state }

    // MARK: 定时

    /// 提醒、整理和每个账户、每个端各自的定时。程序自己的那些由各个 App 往 jobs 里加。
    public func start() {
        jobs.every(30, "alerts") { [weak self] in self?.checkAlerts() }
        jobs.every(6 * .hour, "tidy", after: 2 * .minute) { [weak self] in self?.tidy() }
        arrange()
        jobs.start()
    }

    /// 账户和端变了，把它们的定时也跟着改。
    private func arrange() {
        var wanted: Set<String> = []
        func keep(_ name: String, _ gap: @escaping @MainActor () -> TimeInterval, _ work: @escaping @MainActor () async -> Void) {
            wanted.insert(name)
            if !jobs.names.contains(name) { jobs.every(gap(), name, work) }
        }
        for account in state.config.accounts where account.provider.usesKey {
            keep("key-\(account.id)", { [weak self] in self?.patience(account.id) ?? .hour }) { [weak self] in await self?.askKey(account.id) }
        }
        for end in state.config.ends { keep("end-\(end.id)", { .minute }) { [weak self] in await self?.sync(end.id) } }
        for name in jobs.names where (name.hasPrefix("key-") || name.hasPrefix("end-")) && !wanted.contains(name) { jobs.drop(name) }
    }

    /// 每 5 分钟问一次，连着失败就慢慢拉长到 30 分钟。
    public func patience(_ id: String) -> TimeInterval { min(5 * .minute * pow(2, Double(max(0, (fails[id] ?? 0) - 1))), 30 * .minute) }

    /// 马上全部再查一次。
    public func refresh() {
        fails = [:]
        for name in jobs.names where ["key-", "end-", "cli-"].contains(where: name.hasPrefix) { jobs.wake(name) }
    }

    /// 后台被系统叫醒时用：手头的都问一遍，问完才返回。
    public func refreshNow() async {
        await withTaskGroup(of: Void.self) { group in
            for account in state.config.accounts where account.provider.usesKey { group.addTask { await self.askKey(account.id) } }
            for end in state.config.ends { group.addTask { await self.sync(end.id) } }
        }
        checkAlerts()
    }

    // MARK: 账户

    public func configure(_ change: (inout Config) -> Void) {
        var config = state.config
        change(&config)
        guard config != state.config else { return }
        state.config = config
        try? folder.write("config.json", Wire.encode(config, pretty: true))
        rebuild()
        arrange()
        changed()
    }

    /// key 是 API Key，只有填 Key 的服务有。先存好再加，存不进去就不加。
    public func add(_ account: Account, key: String? = nil) throws {
        if let key { try secrets.save(account.secret, key) }
        configure { config in
            config.accounts.append(account)
            config.dismissed.remove(account.provider)
        }
    }

    /// 先拿 Key 去问一次，问通了才加进来。返回哪里不对。
    public func tryKey(_ account: Account, _ key: String) async -> String? {
        let key = key.trimmingCharacters(in: .whitespacesAndNewlines)
        if key.isEmpty { return L("还没填 Key") }
        do {
            let readings = try await KeyApi(http).read(account, key: key)
            if state.config.accounts.contains(where: { $0.id == account.id }) { try secrets.save(account.secret, key) } else { try add(account, key: key) }
            take(account.id, answer(account, readings))
            return nil
        } catch { return Http.explain(error) }
    }

    public func rename(_ id: String, _ name: String?) {
        let name = name?.trimmingCharacters(in: .whitespacesAndNewlines)
        configure { config in
            if let place = config.accounts.firstIndex(where: { $0.id == id }) { config.accounts[place].name = name?.isEmpty == false ? name : nil }
        }
    }

    /// 连同它的 Key、历史和用完过的记录一起去掉。
    public func remove(_ id: String) {
        guard let account = state.config.accounts.first(where: { $0.id == id }) else { return }
        try? secrets.save(account.secret, "")
        configure { config in
            config.remove(id)
            if !config.accounts.contains(where: { $0.provider == account.provider }) { config.dismissed.insert(account.provider) }
        }
        tidy()
    }

    /// 记下问到的结果。
    public func take(_ id: String, _ answer: Answer) {
        guard let place = state.tracked.firstIndex(where: { $0.id == id && $0.from == nil }) else { return }
        fails[id] = answer.trouble == .failed || answer.trouble == .badKey ? (fails[id] ?? 0) + 1 : 0
        var entry = state.tracked[place]
        (entry.trouble, entry.problem, entry.fix, entry.partial, entry.asked) = (answer.trouble, answer.problem, answer.fix, answer.partial, true)
        entry.plan = answer.plan ?? entry.plan
        if entry != state.tracked[place] {
            state.tracked[place] = entry
            try? folder.write("tracked.json", Wire.encode(state.tracked.filter { $0.from == nil }))
            changed()
        }
        accept(answer.readings)
    }

    public func accept(_ readings: [Reading]) {
        guard !readings.isEmpty, !ledger.accept(readings).isEmpty else { return }
        state.readings = ledger.readings
        checkAlerts()
        state.ranOut = ledger.ranOut
        changed()
    }

    /// Claude Code 的设置里有没有填别家的地址。
    public func note(elsewhere: Bool) { if state.elsewhere != elsewhere { state.elsewhere = elsewhere } }

    /// 这台电脑上从日志里数出来的用量。
    public func count(_ spends: [Spend]) {
        guard spends != ownSpends else { return }
        ownSpends = spends
        gatherSpends()
    }

    private func askKey(_ id: String) async {
        guard let account = state.config.accounts.first(where: { $0.id == id }) else { return }
        guard let key = secrets.read(account.secret) else { return take(id, Answer(.badKey, L("Key 丢了，重新填一次"))) }
        do { take(id, answer(account, try await KeyApi(http).read(account, key: key))) } catch {
            take(id, Answer((error as? ApiError)?.status == 401 ? .badKey : .failed))
        }
    }

    private func answer(_ account: Account, _ readings: [Reading]) -> Answer {
        if !readings.isEmpty { return Answer(readings) }
        return account.provider == .openRouter ? Answer(.noPlan, L("这个 Key 没设额度上限，查不到余额")) : Answer(.noPlan, L("这个 Key 没有可以显示的额度"))
    }

    // MARK: 提醒和整理

    public func checkAlerts() {
        for alert in ledger.alerts(state, now: .now) { notify(alert.title, alert.body) }
        if ledger.ranOut.count != state.ranOut.count { state.ranOut = ledger.ranOut }
    }

    private func tidy() {
        ledger.tidy(Set(state.tracked.map(\.id)), now: .now)
        (state.readings, state.ranOut) = (ledger.readings, ledger.ranOut)
    }

    /// 自己添加的账户加上同步来的。同一个编号只算一次，自己的优先。
    private func rebuild() {
        let known = Dictionary(state.tracked.filter { $0.from == nil }.map { ($0.id, $0) }) { a, _ in a }
        var tracked = state.config.accounts.map { account in
            var entry = known[account.id] ?? Tracked(account.id, account.key, asked: false)
            entry.key = account.key
            return entry
        }
        for end in state.config.ends {
            for account in remotes[end.id]?.accounts ?? [] where !tracked.contains(where: { $0.id == account.id }) { tracked.append(account.tracked) }
        }
        let devices = state.config.ends.flatMap { remotes[$0.id]?.devices ?? [] }
        if tracked != state.tracked { state.tracked = tracked }
        if devices != state.devices { state.devices = devices }
        let ids = Set(tracked.map(\.id))
        state.readings = ledger.readings.filter { ids.contains($0.account) }
        state.ranOut = ledger.ranOut.filter { ids.contains($0.account) }
        gatherSpends()
    }

    private func gatherSpends() {
        let own = Set(state.config.accounts.map(\.id))
        var seen = own
        var all = ownSpends.filter { own.contains($0.account) }
        for end in state.config.ends {
            let items = (remotes[end.id]?.usage ?? []).filter { !seen.contains($0.account) }
            all += items
            seen.formUnion(items.map(\.account))
        }
        if all != spends { spends = all }
    }

    // MARK: 端

    /// 这台电脑要推的名字。手机不推，是空的。
    public var device: DeviceInfo?

    /// 扫码或者手填配对码。返回哪里不对。
    public func pair(_ link: PairLink, name: String, os: String) async -> String? {
        var problem = L("连不上")
        for address in link.addresses {
            do {
                let got = try await SyncApi(http, address: address, token: nil).claim(code: link.code, name: name, os: os)
                // 电脑要把额度推过去，拿手机的码换来的只能看
                if device != nil, !got.canPush { return L("这个码是给手机用的，电脑要用 yuanque-server pair computer 打印的码") }
                // 通的那个放最前面
                return await connect(End(name: link.name, addresses: [address] + link.addresses.filter { $0 != address }), got.token)
            } catch let error as ApiError {
                return device != nil && error.status == 410 ? L("这个码过期了，在后端上换一个新的") : error.message
            } catch { problem = Http.explain(error) }
        }
        return problem
    }

    /// 先试通再存。返回哪里不对。
    public func connect(_ end: End, _ token: String) async -> String? {
        var end = end
        do {
            let (got, _) = try await reach(end, token) { try await $0.state(after: nil) }
            if !got.name.isEmpty { end.name = got.name }
            end.os = got.os
            try secrets.save(end.secret, token)
            store(got, end.id)
        } catch { return Http.explain(error) }
        // 同一个地址重新连，换掉旧的
        let old = state.config.ends.filter { !Set($0.addresses).isDisjoint(with: end.addresses) }.map(\.id)
        for id in old { disconnect(id) }
        configure { $0.ends.append(end) }
        return nil
    }

    public func disconnect(_ id: String) {
        try? secrets.save("end-\(id)", "")
        (remotes[id], pushed[id], ends[id]) = (nil, nil, nil)
        saveRemotes()
        configure { $0.ends.removeAll { $0.id == id } }
        tidy()
    }

    /// 要一个配对码，给手机扫。
    public func invite(_ id: String) async throws -> PairLink {
        guard let end = state.config.ends.first(where: { $0.id == id }), let token = secrets.read(end.secret) else { throw ApiError(0, L("和后端断开了，要重新配对")) }
        let (code, _) = try await reach(end, token) { try await $0.pair() }
        return PairLink(code: code.code, name: end.name, addresses: end.addresses)
    }

    private func sync(_ id: String) async {
        guard let end = state.config.ends.first(where: { $0.id == id }) else { return }
        guard let token = secrets.read(end.secret) else {
            ends[id] = EndStatus(okAt: ends[id]?.okAt, problem: L("和后端断开了，要重新配对"))
            return
        }
        do {
            if let device { try await push(end, token, device) }
            let after = remotes[id]?.cursor
            let (got, address) = try await reach(end, token) { try await $0.state(after: after) }
            guard state.config.ends.contains(where: { $0.id == id }) else { return }
            store(got, id)
            if address != end.addresses.first { configure { config in
                if let place = config.ends.firstIndex(where: { $0.id == id }) { config.ends[place].addresses = [address] + end.addresses.filter { $0 != address } }
            } }
        } catch { ends[id] = EndStatus(okAt: ends[id]?.okAt, problem: Http.explain(error)) }
    }

    /// 从前往后试，第一个通的就用。对方明确说不行的，换地址也没用。
    private func reach<T: Sendable>(_ end: End, _ token: String, _ ask: @MainActor (SyncApi) async throws -> T) async throws -> (T, URL) {
        var failure: any Error = ApiError(0, L("连不上"))
        for address in end.addresses {
            do { return (try await ask(SyncApi(http, address: address, token: token)), address) } catch let error as ApiError { throw error } catch { failure = error }
        }
        throw failure
    }

    private func store(_ got: SyncState, _ id: String) {
        var remote = remotes[id] ?? Remote()
        (remote.devices, remote.accounts, remote.at) = (got.devices, got.accounts, .now)
        remote.cursor = got.cursor ?? remote.cursor
        // 同一个钟头再报是替换，31 天以前的和不在名单里的不留
        let known = Set(got.accounts.map(\.id)), since = Date.now - 31 * .day
        struct Hour: Hashable { let account: String, hour: Date }
        var hours = Dictionary(remote.usage.map { (Hour(account: $0.account, hour: $0.hour), $0.tokens) }) { _, b in b }
        for item in got.usage { hours[Hour(account: item.account, hour: item.hour)] = item.tokens }
        remote.usage = hours.filter { known.contains($0.key.account) && $0.key.hour >= since }.map { Spend($0.key.account, hour: $0.key.hour, tokens: $0.value) }
            .sorted { ($0.hour, $0.account) < ($1.hour, $1.account) }
        remotes[id] = remote
        ends[id] = EndStatus(okAt: remote.at)
        saveRemotes()
        let own = Set(state.config.accounts.map(\.id))
        _ = ledger.accept(got.readings.filter { !own.contains($0.account) })
        ledger.accept(got.ranOut.filter { !own.contains($0.account) })
        rebuild()
        checkAlerts()
        changed()
    }

    private func saveRemotes() { try? folder.write("remotes.json", Wire.encode(remotes)) }

    /// 名单每次都是全的，读数只推上次之后的，一次最多四千条，不会超过 1 MB。
    private func push(_ end: End, _ token: String, _ device: DeviceInfo) async throws {
        let own = Set(state.config.accounts.map(\.id))
        let accounts = state.tracked.filter { $0.from == nil }.map { SyncAccount($0) }
        var done = pushed[end.id] ?? Pushed()
        var fresh = ledger.readings.filter { own.contains($0.account) && $0.observedAt > done.until ?? .distantPast }.sorted { $0.observedAt < $1.observedAt }
        let before = Set(done.usage)
        let usage = ownSpends.filter { own.contains($0.account) && !before.contains($0) }
        let ranOut = ledger.ranOut.filter { own.contains($0.account) && $0.at > done.until ?? .distantPast }
        var first = true
        while first || !fresh.isEmpty {
            let batch = Array(fresh.prefix(4000))
            let body = SyncPush(device: device, accounts: accounts, readings: batch.isEmpty ? nil : batch, usage: first && !usage.isEmpty ? usage : nil, ranOut: first && !ranOut.isEmpty ? ranOut : nil)
            _ = try await reach(end, token) { try await $0.push(body) }
            fresh.removeFirst(batch.count)
            done.until = batch.last?.observedAt ?? done.until
            first = false
        }
        done.usage = ownSpends
        pushed[end.id] = done
        try? folder.write("pushed.json", Wire.encode(pushed))
    }
}
