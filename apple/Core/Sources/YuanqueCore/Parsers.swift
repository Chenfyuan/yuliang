import Foundation

/// 各家格式随时会加字段、改类型，解析一律宽容：认不出就当没有，不报错。
public struct Loose: @unchecked Sendable {
    // 只装 JSONSerialization 解出来的不可变值
    private let value: Any?

    private init(_ value: Any?) { self.value = value is NSNull ? nil : value }

    public init(_ text: some StringProtocol) { self.init(data: Data(text.utf8)) }

    public init(data: Data) { value = try? JSONSerialization.jsonObject(with: data, options: [.fragmentsAllowed]) }

    public subscript(_ key: String) -> Loose { Loose((value as? [String: Any])?[key]) }

    public var exists: Bool { value != nil }
    public var isObject: Bool { value is [String: Any] }
    public var items: [Loose]? { (value as? [Any])?.map(Loose.init) }

    public var text: String? {
        if let text = value as? String { return text }
        guard let number = value as? NSNumber else { return nil }
        return CFGetTypeID(number) == CFBooleanGetTypeID() ? (number.boolValue ? "true" : "false") : number.stringValue
    }

    public var number: Double? {
        let n = (value as? NSNumber)?.doubleValue ?? (value as? String).flatMap { Double($0.trimmingCharacters(in: .whitespaces)) }
        return n.flatMap { $0.isFinite ? $0 : nil }
    }

    /// 非负的整数，不是数字就当 0。
    public var tally: Int { number.map { Int(min(max($0, 0), 1e15)) } ?? 0 }

    /// 从 1970 年起的秒数。
    public var seconds: Date? { number.flatMap { $0 > 0 && $0 < 100_000_000_000 ? Date(timeIntervalSince1970: $0) : nil } }

    public var instant: Date? { text.flatMap { Instant.parse($0) } }
}

private func percent(_ n: Double) -> Double { min(max(n, 0), 100) }

/// Claude Code 官方状态栏脚本从标准输入收到的 JSON。只取 rate_limits，里面的会话、路径等信息一概不留。
/// 文档：https://code.claude.com/docs/en/statusline
public enum ClaudeStatusLine {
    public static func parse(_ json: String, _ account: String, at: Date) -> [Reading] {
        let limits = Loose(json)["rate_limits"]
        return [("five_hour", WindowKind.fiveHour), ("seven_day", .week)].compactMap { key, kind in
            limits[key]["used_percentage"].number.map {
                Reading(account, kind, at: at, from: .claudeStatusLine, usedPercent: percent($0), resetsAt: limits[key]["resets_at"].seconds)
            }
        }
    }
}

/// 官方终端版执行 claude -p "/usage" --output-format stream-json --verbose 的输出。这是本地命令，不发消息给模型，不消耗额度。
/// 文档：https://code.claude.com/docs/en/agent-sdk/typescript 里的 SDKUsageReport，标着“实验性”，所以认不出就当没有。
public enum ClaudeUsage {
    /// 没有用量报告返回 nil：没登录、不是订阅账号，或者版本太旧。有报告但暂时没有数字是空列表。
    public static func parse(_ output: String, _ account: String, at: Date) -> [Reading]? {
        for line in output.split(whereSeparator: \.isNewline) where line.contains("\"usage_report\"") {
            let report = Loose(line)["usage_report"]
            guard report.isObject else { continue }
            var readings: [Reading] = []
            for row in report["rate_limits"]["limits"].items ?? [] {
                // 还有按模型单算的每周额度（weekly_scoped），首页只看总的
                let kind: WindowKind? = switch row["kind"].text {
                case "session": .fiveHour
                case "weekly_all": .week
                default: nil
                }
                guard let kind, let used = row["percent"].number, !readings.contains(where: { $0.window == kind }) else { continue }
                readings.append(Reading(account, kind, at: at, from: .officialApi, usedPercent: percent(used), resetsAt: row["resets_at"].instant))
            }
            return readings
        }
        return nil
    }

    /// 2.1.273 起才有结构化的用量报告。
    public static func isTooOld(_ output: String) -> Bool {
        for line in output.split(whereSeparator: \.isNewline) where line.contains("claude_code_version") {
            guard let version = Loose(line)["claude_code_version"].text else { continue }
            let parts = version.split(separator: ".").map { Int($0) ?? 0 }
            return parts.count >= 2 && parts.lexicographicallyPrecedes([2, 1, 273])
        }
        return output.contains("unknown option")
    }

    /// claude auth status 的输出里的登录方式，没登录是 nil。
    public static func login(_ status: String) -> String? {
        let status = Loose(status)
        return status["loggedIn"].text == "true" ? status["authMethod"].text ?? "" : nil
    }
}

/// 套餐的名字。只认得这几个，别的当不知道，不乱写。
public enum Plans {
    private static let known = ["Free", "Go", "Plus", "Pro", "Max", "Ultra", "Team", "Business", "Enterprise", "Edu"]

    /// claude auth status 里的 subscriptionType。别的内容（邮箱、组织）不看。
    public static func claude(_ status: String) -> String? { name(Loose(status)["subscriptionType"].text) }

    /// codex 回复里的 planType。
    public static func codex(_ json: String) -> String? { name(CodexUsage.limits(in: json)["planType"].text) }

    public static func name(_ plan: String?) -> String? { known.first { $0.caseInsensitiveCompare(plan ?? "") == .orderedSame } }
}

public enum CodexUsage {
    /// 会话日志里的一行。只认 token_count 事件里账号级的额度，单个模型自己的额度（limit_id 不是 codex）跳过。
    public static func logLine(_ line: some StringProtocol, _ account: String) -> [Reading] {
        guard line.contains("\"rate_limits\"") else { return [] }
        let entry = Loose(line)
        let limits = entry["payload"]["rate_limits"]
        guard entry["payload"]["type"].text == "token_count", let at = entry["timestamp"].instant, limits.isObject, [nil, "codex"].contains(limits["limit_id"].text) else { return [] }
        return windows(limits, account, at, .codexLog, used: "used_percent", minutes: "window_minutes", resets: "resets_at")
    }

    /// codex app-server 对 account/rateLimits/read 的回复，整个 JSON-RPC 对象或只有 result 都行。
    public static func rateLimits(_ json: String, _ account: String, at: Date) -> [Reading] {
        windows(limits(in: json), account, at, .codexAppServer, used: "usedPercent", minutes: "windowDurationMins", resets: "resetsAt")
    }

    static func limits(in json: String) -> Loose {
        let root = Loose(json)
        let result = root["result"].isObject ? root["result"] : root
        let own = result["rateLimitsByLimitId"]["codex"]
        return own.isObject ? own : result["rateLimits"]
    }

    /// JSON-RPC 回复的编号；通知没有编号，返回 nil。
    public static func replyId(_ line: String) -> Int? {
        let message = Loose(line)
        return message["method"].exists ? nil : message["id"].number.map { Int($0) }
    }

    private static func windows(_ limits: Loose, _ account: String, _ at: Date, _ source: Source, used: String, minutes: String, resets: String) -> [Reading] {
        var found: [Reading] = []
        for (slot, fallback) in [("primary", WindowKind.fiveHour), ("secondary", .week)] {
            let window = limits[slot]
            guard let share = window[used].number, let kind = window[minutes].number.map({ kind(minutes: $0) }) ?? fallback, !found.contains(where: { $0.window == kind }) else { continue }
            // 旧版日志写的是“几秒后重置”
            let reset = window[resets].seconds ?? window["resets_in_seconds"].number.map { at + $0 }
            found.append(Reading(account, kind, at: at, from: source, usedPercent: percent(share), resetsAt: reset))
        }
        return found
    }

    /// 窗口长度是各家自己报的，套餐会变，所以按分钟数归类，不按字段名猜。
    private static func kind(minutes: Double) -> WindowKind? {
        switch minutes {
        case 1 ... 360: .fiveHour
        case 9_000 ... 11_000: .week
        case 39_000 ... 46_000: .month
        default: nil
        }
    }
}

/// kiro-cli 执行 /usage 打印的文字。这不是稳定接口，版本一换就可能变样，
/// 所以只找三样东西：已用多少、总共多少、哪天重置。没有总量就不出读数，不猜。
public enum KiroUsage {
    /// 999999 是 Kiro 给“没有个人上限”的占位数。
    private static let noLimit = 999_999.0

    public static func parse(_ output: String, _ account: String, at: Date) -> [Reading] {
        let text = output.replacing(/\u{1B}\[[0-9;?]*[ -\/]*[@-~]/, with: "")
        let covered = text.firstMatch(of: /([\d,]+(?:\.\d+)?)\s+of\s+([\d,]+(?:\.\d+)?)\s+(?:credits\s+)?covered/.ignoresCase()).map { ($0.1, $0.2) }
        let ratio = text.firstMatch(of: /credits(?:\s+used)?\s*:\s*([\d,]+(?:\.\d+)?)\s*(?:\/|of)\s*([\d,]+(?:\.\d+)?)/.ignoresCase()).map { ($0.1, $0.2) }
        guard let (a, b) = covered ?? ratio, let used = number(a), let limit = number(b), limit > 0, limit < noLimit else { return [] }
        return [Reading(account, .month, at: at, from: .kiroCli, used: used, limit: limit, unit: "credits", resetsAt: resetDate(text, at) ?? nextMonth(at))]
    }

    private static func number(_ text: Substring) -> Double? { Double(text.replacing(",", with: "")) }

    private static var utc: Calendar {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = .gmt
        return calendar
    }

    private static func resetDate(_ text: String, _ now: Date) -> Date? {
        guard let match = text.firstMatch(of: /resets\s+on\s+(?:(\d{4})-)?(\d{1,2})[\/-](\d{1,2})/.ignoresCase()), let month = Int(match.2), let day = Int(match.3) else { return nil }
        let year = utc.component(.year, from: now)
        for y in match.1.flatMap({ Int($0) }).map({ [$0] }) ?? [year, year + 1] {
            let parts = DateComponents(year: y, month: month, day: day)
            guard parts.isValidDate(in: utc), let date = utc.date(from: parts) else { continue }
            if date > now, date.timeIntervalSince(now) < 40 * .day { return date }
        }
        return nil
    }

    /// 官方说明：额度在每月 1 日 00:00 UTC 重置。
    public static func nextMonth(_ now: Date) -> Date { utc.dateInterval(of: .month, for: now)!.end }
}

/// 官方终端程序 grok usage --json 的输出。字段来自论坛上的答复，还没用真账号试过。
public enum GrokUsage {
    /// 报告不完整或者状态不对时返回 nil。
    public static func parse(_ output: String, _ account: String, at: Date) -> [Reading]? {
        let line = report(output)
        guard line["status"].text == "ok", !line["partialFailure"].exists else { return nil }
        let kind: WindowKind? = ["weekly": .week, "monthly": .month][line["period"].text ?? ""]
        guard let kind, let used = line["usedPercent"].number else { return [] }
        return [Reading(account, kind, at: at, from: .officialApi, usedPercent: percent(used), resetsAt: line["resetsAt"].instant)]
    }

    public static func plan(_ output: String) -> String? { Plans.name(report(output)["plan"].text) }

    /// 前面可能多几行说明。
    private static func report(_ output: String) -> Loose { Loose(output.split(whereSeparator: \.isNewline).drop { !$0.hasPrefix("{") }.joined(separator: "\n")) }
}

/// GitHub Copilot 官方程序回的 account.getQuota，只看 premium_interactions。
public enum CopilotUsage {
    /// 没给出数字返回 nil。不限量的返回空列表。
    public static func parse(_ json: String, _ account: String, at: Date) -> [Reading]? {
        let root = Loose(json)
        let quota = (root["result"].isObject ? root["result"] : root)["quotaSnapshots"]["premium_interactions"]
        guard quota.isObject else { return nil }
        let limit = quota["entitlementRequests"].number
        if quota["isUnlimitedEntitlement"].text == "true" || limit == -1 { return [] }
        guard let left = quota["remainingPercentage"].number else { return nil }
        return [Reading(account, .month, at: at, from: .officialApi, usedPercent: percent(100 - left), used: quota["usedRequests"].number, limit: limit,
                        unit: "requests", resetsAt: quota["resetDate"].instant)]
    }

    public static func isSignedOut(_ json: String) -> Bool { Loose(json)["error"]["message"].text?.contains("Not authenticated") ?? false }
}

/// 填 Key 就能查的服务，各家官方接口的回复。别的内容（名字、邮箱、报错原文）不读。
public enum KeyReplies {
    public static func parse(_ provider: Provider, _ region: Region?, _ json: Data, _ account: String, at: Date) throws -> [Reading] {
        let root = Loose(data: json)
        func money(_ amount: Double?, _ unit: String) -> [Reading] { amount.map { [Reading(account, .balance, at: at, from: .officialApi, balance: $0, unit: unit)] } ?? [] }
        switch provider {
        case .miniMax:
            let code = root["base_resp"]["status_code"].number
            if [1003, 1004, 1016].contains(code) { throw ApiError(401, L("Key 不对")) }
            guard code == 0 else { throw ApiError(0, L("返回的内容认不出来")) }
            let plan = root["model_remains"].items?.first { $0["model_name"].text == "general" } ?? root["model_remains"].items?.first
            return [("current_interval", "end_time", WindowKind.fiveHour), ("current_weekly", "weekly_end_time", .week)].compactMap { name, end, kind in
                guard let row = plan, let status = row["\(name)_status"].number, status != 3 else { return nil }
                let share: Double? = if status == 2 { 100 } else if let used = row["\(name)_used_percent"].number, let total = row["\(name)_total_percent"].number, total > 0 { used / total * 100 } else { nil }
                return share.map { Reading(account, kind, at: at, from: .officialApi, usedPercent: percent($0), resetsAt: row[end].number.flatMap { $0 > 0 ? Date(timeIntervalSince1970: $0 / 1000) : nil }) }
            }
        case .moonshot:
            guard root["code"].number == 0 else { throw ApiError(0, L("返回的内容认不出来")) }
            return money(root["data"]["available_balance"].number, region == .global ? "USD" : "CNY")
        case .siliconFlow: return money(root["data"]["totalBalance"].number, region == .global ? "USD" : "CNY")
        // Key 没设上限时 limit_remaining 是 null，这时没有余额可显示
        case .openRouter: return money(root["data"]["limit_remaining"].number, "USD")
        case .deepSeek:
            // 可能同时有人民币和美元两个钱包
            let all = (root["balance_infos"].items ?? []).flatMap { money($0["total_balance"].number, $0["currency"].text ?? "CNY") }
            let filled = all.filter { $0.balance != 0 }
            return filled.isEmpty ? Array(all.prefix(1)) : filled
        default: return []
        }
    }

    static func url(_ provider: Provider, _ region: Region?) -> URL? {
        let china = region != .global
        let text: String? = switch provider {
        case .miniMax: "https://\(china ? "api.minimax.cn" : "api.minimax.io")/backend/account/token_plan/remains_percent"
        case .moonshot: "https://\(china ? "api.moonshot.cn" : "api.moonshot.ai")/v1/users/me/balance"
        case .siliconFlow: "https://\(china ? "api.siliconflow.cn" : "api.siliconflow.com")/v1/user/info"
        case .openRouter: "https://openrouter.ai/api/v1/key"
        case .deepSeek: "https://api.deepseek.com/user/balance"
        default: nil
        }
        return text.flatMap(URL.init(string:))
    }
}
