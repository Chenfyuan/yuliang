namespace Yuanque.Host;

/// <summary>状态栏脚本的情况：从没运行过、运行过但没有额度、收到过额度。</summary>
public enum StatusLine { Never, NoLimits, Working }

/// <summary>
/// 一件用户点一下就能解决的事：打开 PowerShell，运行官方工具自己的安装或登录命令。
/// 登录全程由官方工具完成，圆缺不碰密码和令牌。
/// </summary>
/// <param name="Button">按钮上的字。</param>
/// <param name="Explain">运行之前说明会发生什么。</param>
public sealed record Fix(string Button, string Title, string Explain, string Command)
{
    private const string After = "登录由它自己完成，圆缺看不到你的密码和令牌。以后不用打开它，圆缺每 5 分钟问它一次，不消耗额度。";

    /// <summary>安装命令出自 https://code.claude.com/docs/en/setup，装好后的位置也是。</summary>
    public static readonly Fix InstallClaude = new("安装并登录", "安装官方的 Claude Code 终端版",
        "会打开一个 PowerShell 窗口，下载 Anthropic 官方的 Claude Code 终端版，再打开浏览器让你登录 Claude 账号。" + After,
        """irm https://claude.ai/install.ps1 | iex; & "$HOME\.local\bin\claude.exe" auth login""");

    public static Fix LoginClaude(Launch program) => new("登录", "用 Claude Code 登录",
        "会打开一个 PowerShell 窗口，由官方的 Claude Code 打开浏览器，让你登录 Claude 账号。" + After, program.Typed("auth login"));

    public static Fix UpdateClaude(Launch program) => new("更新", "更新 Claude Code", "会打开一个 PowerShell 窗口，让 Claude Code 更新到最新版。更新后才能查到套餐额度。", program.Typed("update"));

    public static Fix LoginCodex(Launch program) => new("登录", "用 Codex 登录",
        "会打开一个 PowerShell 窗口，由官方的 Codex 打开浏览器，让你登录 ChatGPT 账号。登录由它自己完成，圆缺看不到你的密码和令牌。", program.Typed("login"));
}
