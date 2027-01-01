using System.Text.Json;
using System.Text.Json.Serialization;
using Yuliang.Model;
using Yuliang.Parse;

namespace Yuliang.Host;

[JsonConverter(typeof(JsonStringEnumConverter<Look>))]
public enum Look
{
    [JsonStringEnumMemberName("SYSTEM")] System,
    [JsonStringEnumMemberName("LIGHT")] Light,
    [JsonStringEnumMemberName("DARK")] Dark,
}

public sealed record Config
{
    public bool Claude { get; init; } = true;
    public bool Codex { get; init; } = true;
    public bool Kiro { get; init; } = true;
    public string Server { get; init; } = "";
    public bool Alerts { get; init; } = true;
    public Look Look { get; init; } = Look.System;

    public Config Show(Provider provider, bool on) => provider switch
    {
        Provider.ClaudeCode => this with { Claude = on },
        Provider.Codex => this with { Codex = on },
        Provider.Kiro => this with { Kiro = on },
        _ => this,
    };

    /// <summary>关掉的工具不再查，以前的读数也不再显示和提醒。</summary>
    public bool Shows(Provider provider) => provider switch { Provider.ClaudeCode => Claude, Provider.Codex => Codex, Provider.Kiro => Kiro, _ => true };
}

/// <summary>所有数据都在用户目录下的 .yuliang 里，和通用电脑版用同一份。</summary>
public sealed class Home
{
    public string Dir { get; }

    public Home(string? dir = null)
    {
        Dir = dir ?? Environment.GetEnvironmentVariable("YULIANG_HOME") ?? Path.Combine(User, ".yuliang");
        Directory.CreateDirectory(Dir);
    }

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
        var temp = path + ".yuliang-tmp";
        System.IO.File.WriteAllText(temp, text);
        System.IO.File.Move(temp, path, overwrite: true);
    }
}
