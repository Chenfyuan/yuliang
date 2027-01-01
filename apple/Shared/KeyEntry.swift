import SwiftUI
import YuanqueCore

extension Provider {
    /// 能查到什么。
    var offer: String {
        switch self {
        case .miniMax: L("套餐额度，填订阅 Key")
        case .moonshot: L("开放平台的余额")
        default: L("余额")
        }
    }
}

/// 填 Key 的那张表。先拿它问一次，问通了才存。
@MainActor @Observable final class KeyEntry {
    let provider: Provider
    /// 不为空就是换一个 Key。
    let account: Account?
    var key = ""
    var name = ""
    var region = Region.china
    private(set) var problem: String?
    private(set) var busy = false
    private let others: [Account]

    init(_ provider: Provider, _ account: Account?, _ config: Config) {
        (self.provider, self.account) = (provider, account)
        others = config.accounts.filter { $0.provider == provider && $0.id != account?.id }
    }

    /// 已经有一个了，再加的要起名字。
    var needsName: Bool { account == nil && !others.isEmpty }
    var asksRegion: Bool { provider.hasRegions && account == nil }
    var label: String { provider == .miniMax ? L("订阅 Key") : "API Key" }
    var notes: [String] {
        switch provider {
        case .miniMax: [L("要填套餐的订阅 Key，按量付费的普通 Key 查不到套餐额度。"), L("Key 加密后存在这台设备上，只发给它自己的服务商。")]
        case .moonshot: [L("查的是开放平台的余额，不是 Kimi 会员的额度。"), L("Key 加密后存在这台设备上，只发给它自己的服务商。")]
        default: [L("Key 加密后存在这台设备上，只发给它自己的服务商。")]
        }
    }

    /// 加上了返回 true。
    func submit(_ store: Store) async -> Bool {
        let clean = name.trimmingCharacters(in: .whitespacesAndNewlines)
        problem = needsName ? Account.problem(with: clean, for: provider, among: others) : nil
        guard problem == nil, !busy else { return false }
        busy = true
        problem = await store.tryKey(account ?? Account(provider, name: needsName ? clean : nil, region: provider.hasRegions ? region : nil), key)
        busy = false
        return problem == nil
    }
}
