using System.Reflection;
using System.Text.Encodings.Web;
using System.Text.Json;
using System.Text.Json.Nodes;
using Yuanque.Model;

namespace Yuanque.Host;

public enum ClaudeState { NotFound, Ready, Connected, Broken }

/// <summary>
/// 把一段脚本接进 Claude Code 官方的状态栏设置。脚本把用量存到 .yuanque 里，
/// 再原样调用用户本来的状态栏命令，所以原来的显示不变。全程不碰登录令牌。
/// </summary>
public abstract class ClaudeSetup
{
    internal const string Data = "claude-status.json";
    /// <summary>脚本被调用过、但没收到额度时留下的空文件。</summary>
    internal static string SeenOf(string data) => Path.ChangeExtension(data, ".seen");
    private const string Previous = "previous-statusline";
    private const string PreviousJson = "previous-statusline.json";
    private const string Backup = "claude-settings-backup.json";
    private static readonly JsonSerializerOptions Pretty = new() { WriteIndented = true, Encoder = JavaScriptEncoder.UnsafeRelaxedJsonEscaping };

    protected abstract string ScriptName { get; }
    protected abstract Task<bool> HasClaude();
    /// <summary>没有这个文件返回空文字，读不了返回 null。</summary>
    protected abstract Task<string?> ReadSettings();
    protected abstract Task WriteSettings(string text);
    protected abstract Task<string?> Read(string name);
    protected abstract Task Write(string name, string text);
    protected abstract Task Delete(params string[] names);
    protected abstract Task<(string Script, string Command)> Script();

    public async Task<ClaudeState> State()
    {
        if (!await HasClaude()) return ClaudeState.NotFound;
        if (Parse(await ReadSettings()) is not { } root) return ClaudeState.Broken;
        return IsOurs(root) && await Read(ScriptName) is not null ? ClaudeState.Connected : ClaudeState.Ready;
    }

    /// <summary>设置里有没有填别家的地址或 Key（CC Switch 就是这么切换的）。只看这几项是不是空的，里面的内容不显示也不保存。</summary>
    public async Task<bool> UsesAnotherProvider() => Parse(await ReadSettings()) is { } root && (root.ContainsKey("apiKeyHelper") ||
        (root["env"] is JsonObject env && Elsewhere.Any(name => env[name] is JsonValue v && v.ToString() != "")));

    private static readonly string[] Elsewhere = ["ANTHROPIC_BASE_URL", "ANTHROPIC_AUTH_TOKEN", "ANTHROPIC_API_KEY", "CLAUDE_CODE_USE_BEDROCK", "CLAUDE_CODE_USE_VERTEX", "CLAUDE_CODE_USE_FOUNDRY"];

    public async Task Connect()
    {
        var before = await ReadSettings();
        var root = Parse(before) ?? throw Broken();
        var current = root["statusLine"] as JsonObject;
        if (!IsOurs(root))
        {
            await Delete(Previous, PreviousJson);
            if (current is not null) await Write(PreviousJson, current.ToJsonString(Pretty));
            if (CommandOf(root) is { } command) await Write(Previous, command);
        }
        var (script, ours) = await Script();
        await Write(ScriptName, script);
        if (before != "") await Write(Backup, before!);
        // 留着用户设过的 padding 之类，只换命令
        current ??= new();
        current["type"] = "command";
        current["command"] = ours;
        if (current.Parent is null) root["statusLine"] = current;
        await WriteSettings(root.ToJsonString(Pretty) + "\n");
    }

    /// <summary>已经接入的，把脚本换成这一版的，别的都不动。</summary>
    public async Task Renew()
    {
        var (script, _) = await Script();
        if (await Read(ScriptName) != script) await Write(ScriptName, script);
    }

    public async Task Disconnect()
    {
        var root = Parse(await ReadSettings()) ?? throw Broken();
        if (IsOurs(root))
        {
            root.Remove("statusLine");
            if (await Read(PreviousJson) is { } saved && Parse(saved) is { } previous) root["statusLine"] = previous;
            await WriteSettings(root.ToJsonString(Pretty) + "\n");
        }
        await Delete(Previous, PreviousJson, ScriptName);
    }

    private static InvalidOperationException Broken() => new(Words.Say("line.badJson"));

    private bool IsOurs(JsonObject root) => CommandOf(root) is { } c && c.Contains("claude-statusline.") && (Home.IsOurs(c) || c.Contains(HomeName));

    protected abstract string HomeName { get; }

    private static string? CommandOf(JsonObject root) => (root["statusLine"] as JsonObject)?["command"] is JsonValue v && v.TryGetValue<string>(out var s) ? s : null;

    private static JsonObject? Parse(string? text)
    {
        if (text is null) return null;
        if (string.IsNullOrWhiteSpace(text)) return [];
        try
        {
            var root = JsonNode.Parse(text) as JsonObject;
            // 有重复的键时要到真正访问才会报错，先碰一下
            _ = root?.ContainsKey("statusLine");
            return root;
        }
        catch (Exception e) when (e is JsonException or ArgumentException) { return null; }
    }

    protected static string Resource(string name)
    {
        using var stream = Assembly.GetExecutingAssembly().GetManifestResourceStream(name)!;
        using var reader = new StreamReader(stream);
        return reader.ReadToEnd().Replace("\r\n", "\n");
    }
}

/// <summary>直接装在 Windows 里的 Claude Code。</summary>
public sealed class LocalClaudeSetup(Home home, string? claudeDir = null, bool? windows = null) : ClaudeSetup
{
    private readonly string _claude = claudeDir ?? Environment.GetEnvironmentVariable("CLAUDE_CONFIG_DIR") ?? Path.Combine(Home.User, ".claude");
    private readonly bool _windows = windows ?? OperatingSystem.IsWindows();

    private string Settings => Path.Combine(_claude, "settings.json");
    protected override string HomeName => Path.GetFileName(home.Dir);
    protected override string ScriptName => _windows ? "claude-statusline.ps1" : "claude-statusline.sh";
    protected override Task<bool> HasClaude() => Task.FromResult(Directory.Exists(_claude));

    protected override Task<string?> ReadSettings()
    {
        try { return Task.FromResult<string?>(File.Exists(Settings) ? File.ReadAllText(Settings) : ""); }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException) { return Task.FromResult<string?>(null); }
    }

    protected override Task WriteSettings(string text)
    {
        // settings.json 可能是指向 dotfiles 仓库的链接，要写到真正的文件里，不能把链接换掉
        var target = File.Exists(Settings) ? File.ResolveLinkTarget(Settings, returnFinalTarget: true)?.FullName ?? Settings : Settings;
        Home.Replace(target, text);
        return Task.CompletedTask;
    }

    protected override Task<string?> Read(string name) => Task.FromResult(home.Read(name));

    protected override Task Write(string name, string text)
    {
        // Windows 自带的 PowerShell 5 看到 BOM 才按 UTF-8 读脚本，没有的话中文会乱
        home.Write(name, name.EndsWith(".ps1") ? "\uFEFF" + text : text);
        if (!OperatingSystem.IsWindows() && name.EndsWith(".sh")) File.SetUnixFileMode(home.File(name), UnixFileMode.UserRead | UnixFileMode.UserWrite | UnixFileMode.UserExecute);
        return Task.CompletedTask;
    }

    protected override Task Delete(params string[] names)
    {
        foreach (var name in names) home.Delete(name);
        if (names.Contains(ScriptName)) { home.Delete(Data); home.Delete(SeenOf(Data)); }
        return Task.CompletedTask;
    }

    protected override Task<(string, string)> Script()
    {
        // Claude Code 在 Windows 上可能用 Git Bash 也可能用 PowerShell 执行，路径写正斜杠两边都认
        var path = home.File(ScriptName).Replace('\\', '/');
        return Task.FromResult(_windows
            ? (Resource(ScriptName), $"powershell -NoProfile -ExecutionPolicy Bypass -File \"{path}\"")
            : (Resource(ScriptName).Replace("@DATA@", home.File(Data)), $"\"{path}\""));
    }
}

/// <summary>
/// 装在 WSL 里的 Claude Code。脚本放在 WSL 自己的用户目录，用量直接写到 Windows 这边的 .yuanque，
/// 所以平时不用去读 WSL 里的文件，也就不会把它唤醒。
/// </summary>
public sealed class WslClaudeSetup(Home home, Wsl wsl, string distro) : ClaudeSetup
{
    // 以前叫“余量”时接过的，脚本还在 .yuliang 里，继续用那里
    private const string Folder = "d=\"$HOME/.yuanque\"; [ -e \"$HOME/.yuliang/claude-statusline.sh\" ] && d=\"$HOME/.yuliang\"; ";

    private string DataName => $"claude-status.{string.Concat(distro.Where(c => char.IsAsciiLetterOrDigit(c) || c is '-' or '_'))}.json";

    public string Distro => distro;
    protected override string HomeName => ".yuanque";
    protected override string ScriptName => "claude-statusline.sh";

    protected override async Task<bool> HasClaude() => (await wsl.Sh(distro, "test -d \"$HOME/.claude\""))?.Code == 0;

    protected override async Task<string?> ReadSettings() =>
        await wsl.Sh(distro, "f=\"$HOME/.claude/settings.json\"; if [ -e \"$f\" ]; then cat \"$f\"; fi") is { Code: 0 } r ? r.Out : null;

    protected override Task WriteSettings(string text) => Do(
        "f=\"$HOME/.claude/settings.json\"; [ -e \"$f\" ] && f=$(readlink -f \"$f\"); cat > \"$f.yuanque-tmp\" && { [ ! -e \"$f\" ] || chmod --reference=\"$f\" \"$f.yuanque-tmp\" 2>/dev/null || true; } && mv -f \"$f.yuanque-tmp\" \"$f\"", text);

    protected override async Task<string?> Read(string name) => await wsl.Sh(distro, Folder + "cat \"$d/$1\"", null, name) is { Code: 0 } r ? r.Out : null;

    protected override Task Write(string name, string text) => Do(
        Folder + "umask 077; mkdir -p \"$d\" && cat > \"$d/$1\" && { case \"$1\" in *.sh) chmod 700 \"$d/$1\";; esac; }", text, name);

    protected override async Task Delete(params string[] names)
    {
        foreach (var name in names) await Do(Folder + "rm -f \"$d/$1\"", null, name);
        if (names.Contains(ScriptName)) { home.Delete(DataName); home.Delete(SeenOf(DataName)); }
    }

    protected override async Task<(string, string)> Script()
    {
        var target = await wsl.Sh(distro, "wslpath -u \"$1\"", null, home.Dir);
        var dir = target is { Code: 0 } ? target.Out.Trim() : "";
        if (!dir.StartsWith('/') || dir.Contains('\'')) throw new InvalidOperationException(Words.Say("line.noDisk", ("distro", distro)));
        var root = await wsl.Sh(distro, Folder + "printf %s \"$d\"");
        if (root is not { Code: 0 }) throw new InvalidOperationException(Words.Say("line.noReply", ("distro", distro)));
        return (Resource(ScriptName).Replace("@DATA@", $"{dir}/{DataName}"), $"\"{root.Out}/{ScriptName}\"");
    }

    private async Task Do(string script, string? input, params string[] args)
    {
        if (await wsl.Sh(distro, script, input, args) is not { Code: 0 }) throw new InvalidOperationException(Words.Say("line.noWrite", ("distro", distro)));
    }
}
