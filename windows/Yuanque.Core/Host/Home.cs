using System.Text.Json;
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

public sealed record Config
{
    // 这几个是“添加了没有”。没添加的不查，以前的读数也不再显示和提醒
    public bool Claude { get; init; } = true;
    public bool Codex { get; init; } = true;
    public bool Kiro { get; init; } = true;
    public bool OpenRouter { get; init; } = true;
    public bool DeepSeek { get; init; } = true;
    /// <summary>照样查，只是不放在概览和托盘面板里。</summary>
    public IReadOnlyList<Provider> Hidden { get; init => field = value ?? []; } = [];
    /// <summary>快用完时不提醒的账户。</summary>
    public IReadOnlyList<Provider> Muted { get; init => field = value ?? []; } = [];
    public string Server { get; init; } = "";
    public bool Alerts { get; init; } = true;
    /// <summary>用完过的额度重置后说一声。</summary>
    public bool Back { get; init; } = true;
    public Look Look { get; init; } = Look.System;

    public bool Tracks(Provider provider) => provider switch
    {
        Provider.ClaudeCode => Claude,
        Provider.Codex => Codex,
        Provider.Kiro => Kiro,
        Provider.OpenRouter => OpenRouter,
        _ => DeepSeek,
    };

    public Config Track(Provider provider, bool on) => provider switch
    {
        Provider.ClaudeCode => this with { Claude = on },
        Provider.Codex => this with { Codex = on },
        Provider.Kiro => this with { Kiro = on },
        Provider.OpenRouter => this with { OpenRouter = on },
        _ => this with { DeepSeek = on },
    };

    public bool Shows(Provider provider) => Tracks(provider) && !Hidden.Contains(provider);

    public Config Show(Provider provider, bool on) => this with { Hidden = With(Hidden, provider, !on) };

    public Config Mute(Provider provider, bool on) => this with { Muted = With(Muted, provider, on) };

    private static IReadOnlyList<Provider> With(IReadOnlyList<Provider> list, Provider provider, bool on) => on ? [.. list.Where(p => p != provider), provider] : [.. list.Where(p => p != provider)];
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
