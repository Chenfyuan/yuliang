using System.Text.Json;
using System.Text.Json.Serialization;

namespace Yuanque.Model;

// 序列化出来的名字和其他平台、后端用的一致，见 docs/功能清单.md。排列的顺序就是界面上的顺序。
[JsonConverter(typeof(JsonStringEnumConverter<Provider>))]
public enum Provider
{
    [JsonStringEnumMemberName("CLAUDE_CODE")] ClaudeCode,
    [JsonStringEnumMemberName("CODEX")] Codex,
    [JsonStringEnumMemberName("GROK")] Grok,
    [JsonStringEnumMemberName("COPILOT")] Copilot,
    [JsonStringEnumMemberName("KIRO")] Kiro,
    [JsonStringEnumMemberName("MINIMAX")] MiniMax,
    [JsonStringEnumMemberName("MOONSHOT")] Moonshot,
    [JsonStringEnumMemberName("SILICONFLOW")] SiliconFlow,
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
    /// <summary>直接问官方接口或官方程序得来的，新服务都用它。</summary>
    [JsonStringEnumMemberName("OFFICIAL_API")] OfficialApi,
    [JsonStringEnumMemberName("SAMPLE")] Sample,
}

/// <summary>一个账户现在为什么读不到。手机也靠它决定写什么，认不出的当 Failed。</summary>
[JsonConverter(typeof(JsonStringEnumConverter<Trouble>))]
public enum Trouble
{
    /// <summary>网络不通、没回应之类，过会儿再试。</summary>
    [JsonStringEnumMemberName("FAILED")] Failed,
    /// <summary>Claude Code 正在用别家的供应商，订阅额度问不到。</summary>
    [JsonStringEnumMemberName("OTHER_PROVIDER")] OtherProvider,
    [JsonStringEnumMemberName("SIGNED_OUT")] SignedOut,
    [JsonStringEnumMemberName("NOT_INSTALLED")] NotInstalled,
    [JsonStringEnumMemberName("TOO_OLD")] TooOld,
    [JsonStringEnumMemberName("BAD_KEY")] BadKey,
    /// <summary>登录的账号没有订阅套餐，没有额度可报。</summary>
    [JsonStringEnumMemberName("NO_PLAN")] NoPlan,
}

public static class Kinds
{
    public static readonly Provider[] All = Enum.GetValues<Provider>();

    public static readonly Provider[] Prepaid = [Provider.Moonshot, Provider.SiliconFlow, Provider.OpenRouter, Provider.DeepSeek];

    public static readonly Provider[] Metered = [.. All.Except(Prepaid)];

    /// <summary>填 Key 查的。其余的要问装在电脑上的官方程序。</summary>
    public static readonly Provider[] Keyed = [Provider.MiniMax, .. Prepaid];

    public static readonly Provider[] Programs = [.. All.Except(Keyed)];

    public static bool IsPrepaid(this Provider provider) => Prepaid.Contains(provider);

    public static bool IsKeyed(this Provider provider) => Keyed.Contains(provider);

    /// <summary>能不能同时看几个账户。</summary>
    public static bool CanRepeat(this Provider provider) => provider is Provider.ClaudeCode or Provider.Codex || provider.IsKeyed();

    /// <summary>国内版和国际版的账号、Key 互相不通，要让用户选。</summary>
    public static bool HasRegions(this Provider provider) => provider is Provider.MiniMax or Provider.Moonshot or Provider.SiliconFlow;

    public static string Name(this Provider provider) => provider switch
    {
        Provider.ClaudeCode => "Claude Code",
        Provider.Copilot => "GitHub Copilot",
        Provider.Moonshot => "Kimi API",
        Provider.SiliconFlow => Words.Say("provider.siliconflow"),
        _ => provider.ToString(),
    };

    public static string ShortName(this Provider provider) => provider switch { Provider.ClaudeCode => "Claude", Provider.Copilot => "Copilot", _ => provider.Name() };

    public static string Label(this WindowKind kind) => kind switch
    {
        WindowKind.FiveHour => Words.Say("window.fiveHour"),
        WindowKind.Week => Words.Say("window.week"),
        WindowKind.Month => Words.Say("window.month"),
        _ => Words.Say("quota.balance"),
    };

    /// <summary>“5 小时额度”“每周额度”“本月额度”。英文是小写的，放在开头时要用 <see cref="Words.Cap"/>。</summary>
    public static string Quota(this WindowKind kind) => kind switch
    {
        WindowKind.FiveHour => Words.Say("window.fiveHour.quota"),
        WindowKind.Week => Words.Say("window.week.quota"),
        WindowKind.Month => Words.Say("window.month.quota"),
        _ => Words.Say("window.balance.quota"),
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

/// <summary>
/// 界面上说的“一个账户”：哪个工具，用户给它起的名字。没起名字的名字是空的。
/// 几台电脑上工具和名字都一样的，就是同一个账户。
/// </summary>
[JsonConverter(typeof(WhoConverter))]
public readonly record struct Who(Provider Provider, string Name = "") : IComparable<Who>
{
    /// <summary>Claude Code · 公司。</summary>
    public string Full => Join(Provider.Name());

    /// <summary>地方小的时候用：Claude · 公司。</summary>
    public string Short => Join(Provider.ShortName());

    private string Join(string tool) => string.IsNullOrEmpty(Name) ? tool : $"{tool} · {Name}";

    public static implicit operator Who(Provider provider) => new(provider);

    /// <summary>存进设置、也当导航的参数：CLAUDE_CODE 或 CLAUDE_CODE/公司。</summary>
    public override string ToString()
    {
        var provider = JsonSerializer.Serialize(Provider).Trim('"');
        return string.IsNullOrEmpty(Name) ? provider : $"{provider}/{Name}";
    }

    public static Who? Parse(string text)
    {
        var cut = text.IndexOf('/');
        try { return new(JsonSerializer.Deserialize<Provider>($"\"{(cut < 0 ? text : text[..cut])}\""), cut < 0 ? "" : text[(cut + 1)..]); }
        catch (JsonException) { return null; }
    }

    public int CompareTo(Who other) => Provider.CompareTo(other.Provider) is var byTool && byTool != 0 ? byTool : string.CompareOrdinal(Name, other.Name);
}

internal sealed class WhoConverter : JsonConverter<Who>
{
    public override Who Read(ref Utf8JsonReader reader, Type type, JsonSerializerOptions options) => Who.Parse(reader.GetString() ?? "") ?? throw new JsonException("认不出的账户");

    public override void Write(Utf8JsonWriter writer, Who value, JsonSerializerOptions options) => writer.WriteStringValue(value.ToString());
}

/// <summary>某个账户某个额度窗口在某一刻的读数。界面和提醒全部从读数算出来。</summary>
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

    /// <summary>账户的编号。2.0 存下来的没有，读进来时会补上。</summary>
    public string? Account { get; init; }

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
