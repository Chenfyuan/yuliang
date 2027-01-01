using Yuanque.Model;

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
    /// <summary>安装命令出自 https://code.claude.com/docs/en/setup，装好后的位置也是。</summary>
    public static Fix InstallClaude => new(Words.Say("button.installSignIn"), Words.Say("fix.installClaude"), Words.Sentences(Words.Say("fix.installClaude.explain"), Words.Say("fix.after")),
        """irm https://claude.ai/install.ps1 | iex; & "$HOME\.local\bin\claude.exe" auth login""");

    public static Fix UpdateClaude(Launch program) => Update(Provider.ClaudeCode, "fix.updateClaude.explain", program);

    public static Fix UpdateGrok(Launch program) => Update(Provider.Grok, "fix.updateGrok.explain", program);

    private static Fix Update(Provider provider, string explain, Launch program) => new(Words.Say("button.update"), Words.Say("fix.update", ("provider", provider.Name())), Words.Say(explain), program.Typed("update"));

    /// <summary>登录一个账户。另外登录的账户写清楚名字，免得在浏览器里选错了人。</summary>
    public static Fix Login(Provider provider, Launch program, string name = "")
    {
        var (command, site) = provider switch
        {
            Provider.ClaudeCode => ("auth login", "Claude"),
            Provider.Codex => ("login", "ChatGPT"),
            Provider.Copilot => ("login", "GitHub"),
            _ => ("login", "Grok"),
        };
        var tool = ("provider", provider.Name());
        return new(Words.Say("button.signIn"), name == "" ? Words.Say("fix.login", tool) : Words.Say("fix.loginAs", tool, ("name", name)),
            Words.Sentences(Words.Say("fix.login.explain", tool, ("site", site)), name == "" ? "" : Words.Say("fix.login.which", ("name", name)), Words.Say("fix.after")), program.Typed(command));
    }
}
