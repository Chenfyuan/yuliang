using System.Text.Json;
using Yuliang.Host;
using Yuliang.Parse;

namespace Yuliang.Shell;

/// <summary>只和这台电脑的窗口有关的小事，和共用的 config.json 分开放。</summary>
public sealed class WindowSettings
{
    private const string File = "window.json";
    private Home? _home;

    public double Width { get; set; } = 900;
    public double Height { get; set; } = 680;
    public bool ToldAboutTray { get; set; }

    public static WindowSettings Load(Home home)
    {
        WindowSettings? saved = null;
        try { saved = home.Read(File) is { } text ? JsonSerializer.Deserialize<WindowSettings>(text, Json.Wire) : null; }
        catch (JsonException) { /* 坏了就用默认的 */ }
        saved ??= new();
        saved._home = home;
        return saved;
    }

    public void Save() => _home!.Write(File, JsonSerializer.Serialize(this, Json.Pretty));
}
