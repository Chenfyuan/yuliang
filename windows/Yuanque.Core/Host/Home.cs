using System.Globalization;
using System.Security.Cryptography;
using System.Text.Json;
using System.Text.Json.Nodes;
using System.Text.Json.Serialization;
using Yuanque.Model;
using Yuanque.Parse;

namespace Yuanque.Host;

[JsonConverter(typeof(JsonStringEnumConverter<Look>))]
public enum Look
{
    [JsonStringEnumMemberName("SYSTEM")] System,
    [JsonStringEnumMemberName("LIGHT")] Light,
    [JsonStringEnumMemberName("DARK")] Dark,
}

/// <summary>这台电脑上跟踪的一个账户。</summary>
/// <param name="Id">第一次跟踪时随机生成，以后不变。读数、历史和同步都靠它对上，改名字不影响。</param>
public sealed record Tracked(string Id, Provider Provider)
{
    /// <summary>用户起的名字，没起就是空的。</summary>
    public string Name { get; init; } = "";
    /// <summary>官方程序把这个账户的登录放在哪个目录。空的是平时用的那个。</summary>
    public string? Dir { get; init; }
    /// <summary>填的是国际版的 Key。</summary>
    public bool Global { get; init; }

    [JsonIgnore]
    public Who Who => new(Provider, Name);

    public static Tracked New(Provider provider, string name = "") => new(RandomNumberGenerator.GetString("abcdefghijklmnopqrstuvwxyz0123456789", 10), provider) { Name = name };
}

public sealed record Config
{
    /// <summary>跟踪的账户，按界面上的顺序。</summary>
    [JsonConverter(typeof(TolerantList<Tracked>))]
    public IReadOnlyList<Tracked> Accounts { get; init => field = [.. (value ?? []).OrderBy(a => a.Provider)]; } = [];
    /// <summary>已经自动加过的工具。新版本多认识一个工具时会自动加上，用户移除过的不再加。</summary>
    [JsonConverter(typeof(TolerantList<Provider>))]
    public IReadOnlyList<Provider> Offered { get; init => field = value ?? []; } = [];
    /// <summary>照样查，只是不放在概览和托盘面板里。</summary>
    [JsonConverter(typeof(TolerantList<Who>))]
    public IReadOnlyList<Who> Hidden { get; init => field = value ?? []; } = [];
    /// <summary>快用完时不提醒的账户。</summary>
    [JsonConverter(typeof(TolerantList<Who>))]
    public IReadOnlyList<Who> Muted { get; init => field = value ?? []; } = [];
    public string Server { get; init; } = "";
    /// <summary>让局域网里配对过的手机来拿数据。配了自己的后端时不用，手机直接连后端。</summary>
    public bool Phones { get; init; }
    /// <summary>上次用的端口，手机记着它，能不换就不换。</summary>
    public int Port { get; init; }
    public bool Alerts { get; init; } = true;
    /// <summary>用完过的额度重置后说一声。</summary>
    public bool Back { get; init; } = true;
    public Look Look { get; init; } = Look.System;

    // 2.0 里每个工具只有一个账户，存的是要不要跟踪。读进来换成上面的 Accounts，不再写回去
    public bool? Claude { get; init; }
    public bool? Codex { get; init; }
    public bool? Kiro { get; init; }
    public bool? OpenRouter { get; init; }
    public bool? DeepSeek { get; init; }

    private bool Wanted(Provider provider) => provider switch
    {
        Provider.ClaudeCode => Claude,
        Provider.Codex => Codex,
        Provider.Kiro => Kiro,
        Provider.OpenRouter => OpenRouter,
        Provider.DeepSeek => DeepSeek,
        _ => null,
    } != false;

    /// <summary>补上还没加过的工具，把 2.0 的设置换成新的样子。</summary>
    /// <param name="oldKeys">2.0 里存过 Key 的服务。</param>
    public Config Settled(params Provider[] oldKeys) => this with
    {
        Accounts = [.. Accounts, .. Kinds.Programs.Except(Offered).Concat(oldKeys).Where(p => Wanted(p) && Accounts.All(a => a.Provider != p)).Select(p => Tracked.New(p))],
        Offered = [.. Offered.Union(Kinds.Programs)],
        Claude = null, Codex = null, Kiro = null, OpenRouter = null, DeepSeek = null,
    };

    /// <summary>平时用的那个，也就是这个工具的第一个账户。</summary>
    public Tracked? First(Provider provider) => Accounts.FirstOrDefault(a => a.Provider == provider && a.Dir is null);

    public Tracked? Find(string id) => Accounts.FirstOrDefault(a => a.Id == id);

    public bool Shows(Who who) => !Hidden.Contains(who);

    public Config Show(Who who, bool on) => this with { Hidden = With(Hidden, who, !on) };

    public Config Mute(Who who, bool on) => this with { Muted = With(Muted, who, on) };

    public Config Rename(string id, string name)
    {
        if (Find(id) is not { } old) return this;
        var now = old with { Name = name };
        IReadOnlyList<Who> Moved(IReadOnlyList<Who> list) => [.. list.Select(w => w == old.Who ? now.Who : w)];
        return this with { Accounts = [.. Accounts.Select(a => a.Id == id ? now : a)], Hidden = Moved(Hidden), Muted = Moved(Muted) };
    }

    /// <summary>名字哪里不行，返回 null 表示可以用。</summary>
    /// <param name="id">改名时是它自己的编号，新加时是空的。</param>
    public string? ProblemWith(string name, Provider provider, string? id = null)
    {
        name = name.Trim();
        if (name == "") return id is not null && Find(id) is { } own && own == First(provider) ? null : Words.Say("account.name.needed");
        if (new StringInfo(name).LengthInTextElements > 12) return Words.Say("account.name.tooLong");
        if (name.Any(char.IsControl)) return Words.Say("account.name.control");
        return Accounts.Any(a => a.Provider == provider && a.Id != id && a.Name == name) ? Words.Say("account.name.taken", ("name", name)) : null;
    }

    private static IReadOnlyList<Who> With(IReadOnlyList<Who> list, Who who, bool on) => on ? [.. list.Where(w => w != who), who] : [.. list.Where(w => w != who)];
}

/// <summary>装回旧版时，新版存下的东西可能认不出来。跳过那一项，别的设置不受影响。</summary>
internal sealed class TolerantList<T> : JsonConverter<IReadOnlyList<T>>
{
    public override IReadOnlyList<T> Read(ref Utf8JsonReader reader, Type type, JsonSerializerOptions options)
    {
        var items = new List<T>();
        foreach (var node in JsonNode.Parse(ref reader) as JsonArray ?? [])
        {
            try { if (node.Deserialize<T>(options) is { } item) items.Add(item); }
            catch (JsonException) { /* 认不出，跳过 */ }
        }
        return items;
    }

    public override void Write(Utf8JsonWriter writer, IReadOnlyList<T> value, JsonSerializerOptions options) => JsonSerializer.Serialize(writer, value.ToList(), options);
}

/// <summary>
/// 所有数据都在用户目录下的 .yuanque 里。以前叫“余量”时放在 .yuliang 里，装过的人继续用那个文件夹：
/// Claude Code 的设置里写着那里的脚本路径，搬走就断了。
/// </summary>
public sealed class Home
{
    private const string Folder = ".yuanque", OldFolder = ".yuliang";

    public string Dir { get; }

    public Home(string? dir = null)
    {
        Dir = dir ?? Environment.GetEnvironmentVariable("YUANQUE_HOME") ?? Choose(User);
        Directory.CreateDirectory(Dir);
    }

    public static string Choose(string user)
    {
        var (now, old) = (Path.Combine(user, Folder), Path.Combine(user, OldFolder));
        return !Directory.Exists(now) && new[] { "config.json", "history.jsonl", "window.json" }.Any(f => System.IO.File.Exists(Path.Combine(old, f))) ? old : now;
    }

    /// <summary>设置里写的路径是不是我们的数据文件夹。</summary>
    internal static bool IsOurs(string path) => path.Contains(Folder) || path.Contains(OldFolder);

    public static string User => Environment.GetFolderPath(Environment.SpecialFolder.UserProfile);

    public string File(string name) => Path.Combine(Dir, name);

    public Config LoadConfig()
    {
        try { return JsonSerializer.Deserialize<Config>(Read("config.json") ?? "{}", Json.Wire) ?? new(); }
        catch (JsonException) { return new(); }
    }

    public void SaveConfig(Config config) => Write("config.json", JsonSerializer.Serialize(config, Json.Pretty));

    /// <summary>先写临时文件再改名，写到一半断电也不会留下半截文件。</summary>
    public void Write(string name, string text) => Replace(File(name), text);

    public void Append(string name, string text) => System.IO.File.AppendAllText(File(name), text);

    public string? Read(string name)
    {
        try { return System.IO.File.ReadAllText(File(name)); }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException) { return null; }
    }

    public void Delete(string name) => System.IO.File.Delete(File(name));

    internal static void Replace(string path, string text)
    {
        var temp = path + ".yuanque-tmp";
        System.IO.File.WriteAllText(temp, text);
        System.IO.File.Move(temp, path, overwrite: true);
    }
}
