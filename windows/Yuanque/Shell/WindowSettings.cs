using System.Text.Json;
using Yuanque.Host;
using Yuanque.Parse;

namespace Yuanque.Shell;

/// <summary>只和这台电脑的窗口有关的小事，和共用的 config.json 分开放。</summary>
public sealed class WindowSettings
{
    private const string File = "window.json";
    private Home? _home;

    public double Width { get; set; } = 1100;
    public double Height { get; set; } = 720;
    public bool ToldAboutTray { get; set; }
    /// <summary>界面用哪种语言：zh、en，空的是跟随系统。</summary>
    public string? Language { get; set; }
    /// <summary>看过第一次打开的那一页了。</summary>
    public bool Welcomed { get; set; }

    public static WindowSettings Load(Home home)
    {
        WindowSettings? saved = null;
        var used = home.Read(File) is not null || home.Read("history.jsonl") is not null;
        try { saved = home.Read(File) is { } text ? JsonSerializer.Deserialize<WindowSettings>(text, Json.Wire) : null; }
        catch (JsonException) { /* 坏了就用默认的 */ }
        saved ??= new();
        // 以前默认的窗口小，没自己调过大小的换成新的
        foreach (var (width, height) in new[] { (900, 680), (880, 560) })
            if (Math.Abs(saved.Width - width) < 2 && Math.Abs(saved.Height - height) < 2) (saved.Width, saved.Height) = (new WindowSettings().Width, new WindowSettings().Height);
        // 从旧版升级上来的，已经有读数了，不用再从头介绍
        saved.Welcomed |= home.Read("history.jsonl") is not null;
        // 2.0 以前只有中文。用惯了的人升级后还是中文，想换自己在设置里换
        saved.Language ??= used ? "zh" : "";
        saved._home = home;
        return saved;
    }

    public void Save() => _home!.Write(File, JsonSerializer.Serialize(this, Json.Pretty));
}
