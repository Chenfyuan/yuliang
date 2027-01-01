using Microsoft.Win32;

namespace Yuanque.Host;

/// <summary>
/// WSL 里也可能装着这几个工具。只和正在运行的发行版打交道，从不为了查额度把它们唤醒。
/// </summary>
public class Wsl
{
    /// <summary>
    /// 装了哪些发行版，从注册表看。没装 WSL 时不能去碰 wsl.exe，它会弹出来问要不要安装。
    /// </summary>
    public virtual IReadOnlyList<string> Installed()
    {
        if (!OperatingSystem.IsWindows()) return [];
        using var root = Registry.CurrentUser.OpenSubKey(@"Software\Microsoft\Windows\CurrentVersion\Lxss");
        if (root is null) return [];
        var names = new List<string>();
        foreach (var id in root.GetSubKeyNames())
        {
            using var key = root.OpenSubKey(id);
            // 1 是装好了，别的值是正在装或正在卸
            if (key?.GetValue("DistributionName") is string name && key.GetValue("State") is 1 && !IsTool(name)) names.Add(name);
        }
        return names;
    }

    private static bool IsTool(string name) => name.StartsWith("docker-desktop", StringComparison.OrdinalIgnoreCase) || name.StartsWith("rancher-desktop", StringComparison.OrdinalIgnoreCase) || name.StartsWith("podman-", StringComparison.OrdinalIgnoreCase);

    public virtual async Task<IReadOnlyList<string>> Running()
    {
        var installed = Installed();
        if (installed.Count == 0) return [];
        var result = await Commands.Run(Program("--list", "--running", "--quiet").With(), TimeSpan.FromSeconds(10));
        if (result is not { Code: 0 }) return [];
        var running = result.Out.Split('\n', StringSplitOptions.TrimEntries | StringSplitOptions.RemoveEmptyEntries);
        return installed.Where(running.Contains).ToList();
    }

    /// <summary>在发行版里跑一小段 sh。args 是脚本里的 $1、$2。</summary>
    public virtual Task<Output?> Sh(string distro, string script, string? input = null, params string[] args) =>
        Commands.Run(Program("-d", distro, "-e", "sh", "-c", script, "yuanque").With(args), TimeSpan.FromSeconds(20), input);

    /// <summary>nvm 之类只在交互式登录 shell 里才把命令放进 PATH。</summary>
    public async Task<Launch?> Find(string name)
    {
        foreach (var distro in await Running())
        {
            var found = await Commands.Run(Login(distro, "command -v").With(name), TimeSpan.FromSeconds(20));
            // WSL 的 PATH 里带着 Windows 的目录，那边的命令已经另外找过了
            if (found is { Code: 0 } && found.Out.Split('\n').LastOrDefault(l => l.StartsWith('/')) is { } path && !path.StartsWith("/mnt/")) return Login(distro, name);
        }
        return null;
    }

    private static Launch Login(string distro, string command) =>
        Program("-d", distro, "-e", "sh", "-c", "exec \"${SHELL:-/bin/sh}\" -lic \"$0\"", command) with { Distro = distro, OneLine = true };

    private static Launch Program(params string[] prefix) => new(Path.Combine(Environment.SystemDirectory, "wsl.exe"), prefix);
}
