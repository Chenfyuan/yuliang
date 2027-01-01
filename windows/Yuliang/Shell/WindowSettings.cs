using System.Text.Json;
using Yuliang.Host;
using Yuliang.Parse;

namespace Yuliang.Shell;

/// <summary>只和这台电脑的窗口有关的小事，和共用的 config.json 分开放。</summary>
public sealed class WindowSettings
{
    private const string File = "window.json";
    private Home? _home;

    public double Width { get; set; } = 880;
    public double Height { get; set; } = 560;
    public bool ToldAboutTray { get; set; }
    /// <summary>不用 Claude Code 的人可以让首页别再提它。</summary>
    public bool HideClaude { get; set; }

    public static WindowSettings Load(Home home)
    {
        WindowSettings? saved = null;
        try { saved = home.Read(File) is { } text ? JsonSerializer.Deserialize<WindowSettings>(text, Json.Wire) : null; }
        catch (JsonException) { /* 坏了就用默认的 */ }
        saved ??= new();
        // 1.0.0 默认的窗口太高，没自己调过大小的换成新的
        if (Math.Abs(saved.Width - 900) < 2 && Math.Abs(saved.Height - 680) < 2) (saved.Width, saved.Height) = (new WindowSettings().Width, new WindowSettings().Height);
        saved._home = home;
        return saved;
    }

    public void Save() => _home!.Write(File, JsonSerializer.Serialize(this, Json.Pretty));
}
