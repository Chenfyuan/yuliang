using System.Text.Json.Serialization;

namespace Yuanque.Model;

// 序列化出来的名字和安卓、后端用的一致，几边才能互通。
[JsonConverter(typeof(JsonStringEnumConverter<Provider>))]
public enum Provider
{
    [JsonStringEnumMemberName("CLAUDE_CODE")] ClaudeCode,
    [JsonStringEnumMemberName("CODEX")] Codex,
    [JsonStringEnumMemberName("KIRO")] Kiro,
    [JsonStringEnumMemberName("OPENROUTER")] OpenRouter,
    [JsonStringEnumMemberName("DEEPSEEK")] DeepSeek,
}

[JsonConverter(typeof(JsonStringEnumConverter<WindowKind>))]
public enum WindowKind
{
    [JsonStringEnumMemberName("FIVE_HOUR")] FiveHour,
    [JsonStringEnumMemberName("WEEK")] Week,
    [JsonStringEnumMemberName("MONTH")] Month,
    [JsonStringEnumMemberName("BALANCE")] Balance,
}

[JsonConverter(typeof(JsonStringEnumConverter<Source>))]
public enum Source
{
    [JsonStringEnumMemberName("CLAUDE_STATUS_LINE")] ClaudeStatusLine,
    [JsonStringEnumMemberName("CODEX_LOG")] CodexLog,
    [JsonStringEnumMemberName("CODEX_APP_SERVER")] CodexAppServer,
    [JsonStringEnumMemberName("KIRO_CLI")] KiroCli,
    /// <summary>直接问来的：两家的余额接口，和 Claude Code 自己的 /usage。</summary>
    [JsonStringEnumMemberName("OFFICIAL_API")] OfficialApi,
    [JsonStringEnumMemberName("SAMPLE")] Sample,
}

public static class Kinds
{
    public static readonly Provider[] Metered = [Provider.ClaudeCode, Provider.Codex, Provider.Kiro];
    public static readonly Provider[] Prepaid = [Provider.OpenRouter, Provider.DeepSeek];

    public static readonly Provider[] All = [.. Metered, .. Prepaid];

    public static bool IsPrepaid(this Provider provider) => Prepaid.Contains(provider);

    public static string Name(this Provider provider) => provider == Provider.ClaudeCode ? "Claude Code" : provider.ToString();

    public static string ShortName(this Provider provider) => provider == Provider.ClaudeCode ? "Claude" : provider.ToString();

    public static string Label(this WindowKind kind) => kind switch
    {
        WindowKind.FiveHour => "5 小时",
        WindowKind.Week => "每周",
        WindowKind.Month => "本月",
        _ => "余额",
    };

    /// <summary>自然月长度不固定，平均速度按 30 天估。</summary>
    public static TimeSpan? Length(this WindowKind kind) => kind switch
    {
        WindowKind.FiveHour => TimeSpan.FromHours(5),
        WindowKind.Week => TimeSpan.FromDays(7),
        WindowKind.Month => TimeSpan.FromDays(30),
        _ => null,
    };
}

/// <summary>某个工具某个额度窗口在某一刻的读数。界面和提醒全部从读数算出来。</summary>
public sealed record Reading(
    Provider Provider,
    WindowKind Window,
    DateTimeOffset ObservedAt,
    Source Source,
    double? UsedPercent = null,
    double? Used = null,
    double? Limit = null,
    double? Balance = null,
    string? Unit = null,
    DateTimeOffset? ResetsAt = null)
{
    public static readonly TimeSpan StaleAfter = TimeSpan.FromMinutes(30);

    /// <summary>已用比例，0 到 100。拿不到上限时是 null。</summary>
    [JsonIgnore]
    public double? UsedShare
    {
        get
        {
            var share = UsedPercent ?? (Used is { } u && Limit is > 0 ? u / Limit.Value * 100 : null);
            return share is { } s ? Math.Clamp(s, 0, 100) : null;
        }
    }

    /// <summary>
    /// 重置时间一到就按满额算。Claude Code 和 Codex 空闲时不会产生新读数，
    /// 不这样处理就会一直显示上个窗口的旧数字。
    /// </summary>
    public Reading At(DateTimeOffset now) =>
        ResetsAt is { } reset && reset <= now && Window != WindowKind.Balance
            ? this with { UsedPercent = 0, Used = Used is null ? null : 0, ResetsAt = null }
            : this;
}
