using System.Globalization;
using System.Text.Json.Nodes;
using System.Text.RegularExpressions;
using Yuliang.Model;

namespace Yuliang.Parse;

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

/// <summary>两家按量付费服务的官方余额接口。</summary>
public static class Balances
{
    /// <summary>GET https://openrouter.ai/api/v1/key。Key 没设上限时 limit_remaining 是 null，这时没有余额可显示。</summary>
    public static List<Reading> ParseOpenRouter(string json, DateTimeOffset at) =>
        Json.Object(json).Obj("data").Num("limit_remaining") is { } left ? [Of(Provider.OpenRouter, left, "USD", at)] : [];

    /// <summary>GET https://api.deepseek.com/user/balance，可能同时有人民币和美元两个钱包。</summary>
    public static List<Reading> ParseDeepSeek(string json, DateTimeOffset at)
    {
        if (Json.Object(json)?["balance_infos"] is not JsonArray wallets) return [];
        var all = wallets.OfType<JsonObject>().Where(w => w.Num("total_balance") is not null)
            .Select(w => Of(Provider.DeepSeek, w.Num("total_balance")!.Value, w.Str("currency") ?? "CNY", at)).ToList();
        var filled = all.Where(r => r.Balance != 0).ToList();
        return filled.Count > 0 ? filled : all.Take(1).ToList();
    }

    private static Reading Of(Provider provider, double amount, string unit, DateTimeOffset at) => new(provider, WindowKind.Balance, at, Source.OfficialApi, Balance: amount, Unit: unit);
}
