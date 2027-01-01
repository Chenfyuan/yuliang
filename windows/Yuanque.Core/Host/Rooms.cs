using Yuanque.Model;

namespace Yuanque.Host;

/// <summary>
/// 另外登录的账户各有一个目录，登录、设置和对话记录都在里面，和平时用的那个互不影响。
/// 这是官方的办法：Claude Code 见 https://code.claude.com/docs/en/authentication 的“Log in with multiple accounts”，
/// Codex 见 https://learn.chatgpt.com/docs/config-file/environment-variables 的 CODEX_HOME。
/// </summary>
public sealed class Rooms(Home home, Wsl wsl)
{
    private static string Folder(Provider provider) => provider == Provider.ClaudeCode ? "claude" : "codex";

    /// <summary>官方程序装在 WSL 里时，目录也在那边。</summary>
    internal static string InWsl(Tracked account) => $".yuanque/{Folder(account.Provider)}/{account.Id}";

    public string PathOf(Tracked account) => Path.Combine(home.Dir, Folder(account.Provider), account.Id);

    /// <summary>Codex 要求目录先建好。</summary>
    public async Task Open(Tracked account, Launch program)
    {
        Directory.CreateDirectory(PathOf(account));
        if (program.Distro is { } distro) await wsl.Sh(distro, "mkdir -p \"$HOME/$1\"", null, InWsl(account));
    }

    /// <summary>只删圆缺自己建的那个目录。</summary>
    public async Task Close(Tracked account, Launch? program)
    {
        if (account.Dir != PathOf(account)) return;
        try { Directory.Delete(account.Dir, recursive: true); }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException) { /* 有程序还开着它，里面已经退出登录了 */ }
        if (program?.Distro is { } distro) await wsl.Sh(distro, "rm -rf -- \"$HOME/$1\"", null, InWsl(account));
    }
}
