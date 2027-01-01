using System.Globalization;
using System.Text.Json.Nodes;
using System.Text.RegularExpressions;
using Yuanque.Model;

namespace Yuanque.Parse;

/// <summary>
/// Claude Code 官方状态栏脚本从标准输入收到的 JSON。只取 rate_limits，里面的会话、路径等信息一概不留。
/// 文档：https://code.claude.com/docs/en/statusline
/// </summary>
public static class ClaudeStatusLine
{
    public static List<Reading> Parse(string json, DateTimeOffset observedAt)
    {
        var limits = Json.Object(json).Obj("rate_limits");
        var readings = new List<Reading>();
        foreach (var (key, kind) in new[] { ("five_hour", WindowKind.FiveHour), ("seven_day", WindowKind.Week) })
        {
            var window = limits.Obj(key);
            if (window.Num("used_percentage") is { } used)
                readings.Add(new(Provider.ClaudeCode, kind, observedAt, Source.ClaudeStatusLine, UsedPercent: Math.Clamp(used, 0, 100), ResetsAt: window.Seconds("resets_at")));
        }
        return readings;
    }
}

/// <summary>
/// 官方终端版执行 claude -p "/usage" --output-format stream-json --verbose 的输出。这是本地命令，不发消息给模型，不消耗额度。
/// 文档：https://code.claude.com/docs/en/agent-sdk/typescript 里的 SDKUsageReport，标着“实验性”，所以认不出就当没有。
/// </summary>
public static class ClaudeUsage
{
    /// <summary>没有用量报告返回 null：没登录、不是订阅账号，或者版本太旧。有报告但暂时没有数字是空列表。</summary>
    public static List<Reading>? Parse(string output, DateTimeOffset at)
    {
        foreach (var line in output.Split('\n'))
        {
            if (!line.Contains("\"usage_report\"") || Json.Object(line).Obj("usage_report") is not { } report) continue;
            var readings = new List<Reading>();
            if (report.Obj("rate_limits")?["limits"] is not JsonArray rows) return readings;
            foreach (var row in rows.OfType<JsonObject>())
            {
                // 还有按模型单算的每周额度（weekly_scoped），首页只看总的
                WindowKind? kind = row.Str("kind") switch { "session" => WindowKind.FiveHour, "weekly_all" => WindowKind.Week, _ => null };
                if (kind is null || row.Num("percent") is not { } used || readings.Any(r => r.Window == kind)) continue;
                var reset = DateTimeOffset.TryParse(row.Str("resets_at"), CultureInfo.InvariantCulture, DateTimeStyles.AssumeUniversal | DateTimeStyles.AdjustToUniversal, out var t) ? t : (DateTimeOffset?)null;
                readings.Add(new(Provider.ClaudeCode, kind.Value, at, Source.OfficialApi, UsedPercent: Math.Clamp(used, 0, 100), ResetsAt: reset));
            }
            return readings;
        }
        return null;
    }

    /// <summary>2.1.273 起才有结构化的用量报告。</summary>
    public static bool IsTooOld(string output) =>
        output.Split('\n').Select(l => l.Contains("claude_code_version") ? Json.Object(l).Str("claude_code_version") : null).FirstOrDefault(v => v is not null) is { } text
            ? Version.TryParse(text, out var version) && version < new Version(2, 1, 273)
            : output.Contains("unknown option");

    /// <summary>claude auth status 的输出里的登录方式，没登录是 null。</summary>
    public static string? LoginOf(string status) => Json.Object(status) is { } s && s.Str("loggedIn") == "true" ? s.Str("authMethod") ?? "" : null;
}

/// <summary>套餐的名字。只认得这几个，别的当不知道，不乱写。</summary>
public static class Plans
{
    private static readonly string[] Known = ["Free", "Go", "Plus", "Pro", "Max", "Ultra", "Team", "Business", "Enterprise", "Edu"];

    /// <summary>claude auth status 里的 subscriptionType。别的内容（邮箱、组织）不看。</summary>
    public static string? OfClaude(string status) => Name(Json.Object(status).Str("subscriptionType"));

    /// <summary>codex 回复里的 planType，日志里是 plan_type。</summary>
    public static string? OfCodex(string json)
    {
        var root = Json.Object(json);
        var result = root.Obj("result") ?? root;
        return Name((result.Obj("rateLimitsByLimitId").Obj("codex") ?? result.Obj("rateLimits")).Str("planType"));
    }

    /// <summary>官方程序直接给的名字。太长的不像套餐名，不要。</summary>
    public static string? Short(string? plan) => Name(plan) ?? (plan is { Length: > 0 and <= 20 } && !plan.Contains('@') ? plan : null);

    private static string? Name(string? plan) => Known.FirstOrDefault(k => string.Equals(k, plan, StringComparison.OrdinalIgnoreCase));
}

public static class CodexUsage
{
    /// <summary>会话日志里的一行。只认 token_count 事件里账号级的额度，单个模型自己的额度（limit_id 不是 codex）跳过。</summary>
    public static List<Reading> ParseLogLine(string line)
    {
        if (!line.Contains("\"rate_limits\"")) return [];
        var entry = Json.Object(line);
        var payload = entry.Obj("payload");
        if (payload.Str("type") != "token_count") return [];
        if (!DateTimeOffset.TryParse(entry.Str("timestamp"), CultureInfo.InvariantCulture, DateTimeStyles.AssumeUniversal | DateTimeStyles.AdjustToUniversal, out var at)) return [];
        var limits = payload.Obj("rate_limits");
        if (limits is null || limits.Str("limit_id") is not (null or "codex")) return [];
        return Windows(limits, at, Source.CodexLog, "used_percent", "window_minutes", "resets_at");
    }

    /// <summary>codex app-server 对 account/rateLimits/read 的回复，整个 JSON-RPC 对象或只有 result 都行。</summary>
    public static List<Reading> ParseRateLimits(string json, DateTimeOffset observedAt)
    {
        var root = Json.Object(json);
        var result = root.Obj("result") ?? root;
        var limits = result.Obj("rateLimitsByLimitId").Obj("codex") ?? result.Obj("rateLimits");
        return limits is null ? [] : Windows(limits, observedAt, Source.CodexAppServer, "usedPercent", "windowDurationMins", "resetsAt");
    }

    /// <summary>JSON-RPC 回复的编号；通知没有编号，返回 null。</summary>
    public static int? ReplyId(string line) => Json.Object(line) is { } o && !o.ContainsKey("method") && o.Num("id") is { } id ? (int)id : null;

    private static List<Reading> Windows(JsonObject limits, DateTimeOffset at, Source source, string used, string minutes, string resets)
    {
        var found = new List<Reading>();
        foreach (var (slot, fallback) in new[] { ("primary", WindowKind.FiveHour), ("secondary", WindowKind.Week) })
        {
            var window = limits.Obj(slot);
            if (window.Num(used) is not { } percent) continue;
            var kind = window.Num(minutes) is { } length ? Json.WindowOf((long)length) : fallback;
            if (kind is null || found.Any(r => r.Window == kind)) continue;
            // 旧版日志写的是“几秒后重置”
            var reset = window.Seconds(resets) ?? (window.Num("resets_in_seconds") is { } s ? at + TimeSpan.FromSeconds(s) : null);
            found.Add(new(Provider.Codex, kind.Value, at, source, UsedPercent: Math.Clamp(percent, 0, 100), ResetsAt: reset));
        }
        return found;
    }
}

/// <summary>
/// kiro-cli 执行 /usage 打印的文字。这不是稳定接口，版本一换就可能变样，
/// 所以只找三样东西：已用多少、总共多少、哪天重置。没有总量就不出读数，不猜。
/// </summary>
public static partial class KiroUsage
{
    /// <summary>999999 是 Kiro 给“没有个人上限”的占位数。</summary>
    private const double NoLimit = 999_999;

    [GeneratedRegex(@"\u001B\[[0-9;?]*[ -/]*[@-~]")]
    private static partial Regex Ansi { get; }

    [GeneratedRegex(@"([\d,]+(?:\.\d+)?)\s+of\s+([\d,]+(?:\.\d+)?)\s+(?:credits\s+)?covered", RegexOptions.IgnoreCase | RegexOptions.CultureInvariant)]
    private static partial Regex Covered { get; }

    [GeneratedRegex(@"credits(?:\s+used)?\s*:\s*([\d,]+(?:\.\d+)?)\s*(?:/|of)\s*([\d,]+(?:\.\d+)?)", RegexOptions.IgnoreCase | RegexOptions.CultureInvariant)]
    private static partial Regex Ratio { get; }

    [GeneratedRegex(@"resets\s+on\s+(?:(\d{4})-)?(\d{1,2})[/-](\d{1,2})", RegexOptions.IgnoreCase | RegexOptions.CultureInvariant)]
    private static partial Regex Resets { get; }

    public static List<Reading> Parse(string output, DateTimeOffset observedAt)
    {
        var text = Ansi.Replace(output, "");
        var match = Covered.Match(text) is { Success: true } covered ? covered : Ratio.Match(text);
        if (!match.Success || Number(match.Groups[1].Value) is not { } used || Number(match.Groups[2].Value) is not (> 0 and < NoLimit and var limit)) return [];
        return [new(Provider.Kiro, WindowKind.Month, observedAt, Source.KiroCli, Used: used, Limit: limit, Unit: "credits", ResetsAt: ResetDate(text, observedAt) ?? NextMonth(observedAt))];
    }

    private static double? Number(string text) => double.TryParse(text.Replace(",", ""), NumberStyles.Float, CultureInfo.InvariantCulture, out var n) ? n : null;

    private static DateTimeOffset? ResetDate(string text, DateTimeOffset now)
    {
        var match = Resets.Match(text);
        if (!match.Success) return null;
        int[] years = match.Groups[1].Success ? [int.Parse(match.Groups[1].Value)] : [now.UtcDateTime.Year, now.UtcDateTime.Year + 1];
        foreach (var year in years)
        {
            if (!DateTime.TryParseExact($"{year:0000}-{int.Parse(match.Groups[2].Value)}-{int.Parse(match.Groups[3].Value)}", "yyyy-M-d", CultureInfo.InvariantCulture, DateTimeStyles.None, out var date)) continue;
            var at = new DateTimeOffset(date, TimeSpan.Zero);
            if (at > now && at - now < TimeSpan.FromDays(40)) return at;
        }
        return null;
    }

    /// <summary>官方说明：额度在每月 1 日 00:00 UTC 重置。</summary>
    public static DateTimeOffset NextMonth(DateTimeOffset now) => new DateTimeOffset(now.UtcDateTime.Year, now.UtcDateTime.Month, 1, 0, 0, 0, TimeSpan.Zero).AddMonths(1);
}

/// <summary>grok usage --json 的输出。status 不是 ok、或者只拿到一部分时都不用。</summary>
public static partial class GrokUsage
{
    [GeneratedRegex(@"(?<![\d.])(\d+)\.\d+")]
    private static partial Regex Dotted { get; }

    /// <summary>grok --version 里的主版本号。</summary>
    public static int? MajorOf(string output) => Dotted.Match(output) is { Success: true } m && int.TryParse(m.Groups[1].Value, out var n) ? n : null;

    public static (List<Reading> Readings, string? Plan) Parse(string output, DateTimeOffset at)
    {
        var start = output.IndexOf('{');
        var usage = Json.Object(start < 0 ? "" : output[start..]);
        if (usage.Str("status") != "ok" || usage!["partialFailure"] is not null) return ([], null);
        WindowKind? kind = usage.Str("period") switch { "weekly" => WindowKind.Week, "monthly" => WindowKind.Month, _ => null };
        if (kind is null || usage.Num("usedPercent") is not { } used) return ([], null);
        return ([new(Provider.Grok, kind.Value, at, Source.OfficialApi, UsedPercent: Math.Clamp(used, 0, 100), ResetsAt: usage.Time("resetsAt"))], Plans.Short(usage.Str("plan")));
    }

    public static bool SaysSignIn(string output) => output.Contains("grok login", StringComparison.OrdinalIgnoreCase) || output.Contains("not logged in", StringComparison.OrdinalIgnoreCase) || output.Contains("sign in", StringComparison.OrdinalIgnoreCase);
}

/// <summary>account.getQuota 的回复，整个 JSON-RPC 对象。只看付费的那份额度，不限量的不显示。</summary>
public static class CopilotUsage
{
    private static JsonObject? Premium(string json) => Json.Object(json).Obj("result").Obj("quotaSnapshots").Obj("premium_interactions");

    public static List<Reading> Parse(string json, DateTimeOffset at)
    {
        var quota = Premium(json);
        if (IsUnlimited(json) || quota.Num("remainingPercentage") is not { } left) return [];
        return [new(Provider.Copilot, WindowKind.Month, at, Source.OfficialApi, UsedPercent: Math.Clamp(100 - left, 0, 100), Used: quota.Num("usedRequests"), Limit: quota.Num("entitlementRequests"), Unit: "requests", ResetsAt: quota.Time("resetDate"))];
    }

    public static bool IsUnlimited(string json) => Premium(json) is { } quota && (quota.Str("isUnlimitedEntitlement") == "true" || quota.Num("entitlementRequests") == -1);
}

/// <summary>填 Key 查的服务，各家官方接口的回复。出处和样例见 docs/功能清单.md。</summary>
public static class KeyedServices
{
    /// <param name="global">国际版。</param>
    public static string Address(Provider provider, bool global) => provider switch
    {
        Provider.MiniMax => $"https://api.minimax.{(global ? "io" : "cn")}/backend/account/token_plan/remains_percent",
        Provider.Moonshot => $"https://api.moonshot.{(global ? "ai" : "cn")}/v1/users/me/balance",
        Provider.SiliconFlow => $"https://api.siliconflow.{(global ? "com" : "cn")}/v1/user/info",
        Provider.OpenRouter => "https://openrouter.ai/api/v1/key",
        _ => "https://api.deepseek.com/user/balance",
    };

    public static List<Reading> Parse(Provider provider, string json, bool global, DateTimeOffset at) => provider switch
    {
        Provider.MiniMax => MiniMax(json, at),
        // 国内版是人民币，国际版是美元
        Provider.Moonshot => Json.Object(json) is var reply && reply.Num("code") == 0 && reply.Obj("data").Num("available_balance") is { } left ? [Of(provider, left, global ? "USD" : "CNY", at)] : [],
        Provider.SiliconFlow => Json.Object(json).Obj("data").Num("totalBalance") is { } total ? [Of(provider, total, global ? "USD" : "CNY", at)] : [],
        // Key 没设上限时 limit_remaining 是 null，这时没有余额可显示
        Provider.OpenRouter => Json.Object(json).Obj("data").Num("limit_remaining") is { } rest ? [Of(provider, rest, "USD", at)] : [],
        _ => DeepSeek(json, at),
    };

    /// <summary>回了 200，但内容里说 Key 不对。</summary>
    public static bool IsBadKey(Provider provider, string json) => provider == Provider.MiniMax && Json.Object(json).Obj("base_resp").Num("status_code") is 1003 or 1004 or 1016;

    private static List<Reading> MiniMax(string json, DateTimeOffset at)
    {
        var reply = Json.Object(json);
        if (reply.Obj("base_resp").Num("status_code") is not (null or 0) || (reply?["model_remains"] as JsonArray)?.OfType<JsonObject>().FirstOrDefault() is not { } quota) return [];
        var found = new List<Reading>();
        foreach (var (kind, name, end) in new[] { (WindowKind.FiveHour, "current_interval", "end_time"), (WindowKind.Week, "current_weekly", "weekly_end_time") })
        {
            // 1 正常，2 用完，3 不限量
            var status = quota.Num(name + "_status");
            if (status == 3 || quota.Num(name + "_used_percent") is not { } used || quota.Num(name + "_total_percent") is not { } total || total <= 0) continue;
            var reset = quota.Num(end) is > 0 and < 100_000_000_000_000 and var ms ? DateTimeOffset.FromUnixTimeMilliseconds((long)ms) : (DateTimeOffset?)null;
            found.Add(new(Provider.MiniMax, kind, at, Source.OfficialApi, UsedPercent: status == 2 ? 100 : Math.Clamp(used / total * 100, 0, 100), ResetsAt: reset));
        }
        return found;
    }

    /// <summary>可能同时有人民币和美元两个钱包。</summary>
    private static List<Reading> DeepSeek(string json, DateTimeOffset at)
    {
        if (Json.Object(json)?["balance_infos"] is not JsonArray wallets) return [];
        var all = wallets.OfType<JsonObject>().Where(w => w.Num("total_balance") is not null)
            .Select(w => Of(Provider.DeepSeek, w.Num("total_balance")!.Value, w.Str("currency") ?? "CNY", at)).ToList();
        var filled = all.Where(r => r.Balance != 0).ToList();
        return filled.Count > 0 ? filled : all.Take(1).ToList();
    }

    private static Reading Of(Provider provider, double amount, string unit, DateTimeOffset at) => new(provider, WindowKind.Balance, at, Source.OfficialApi, Balance: amount, Unit: unit);
}
