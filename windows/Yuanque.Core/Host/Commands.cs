using System.Diagnostics;
using System.Text;
using Yuanque.Model;

namespace Yuanque.Host;

/// <summary>怎么启动一个命令：程序本身，加上它前面必须带的参数。</summary>
public sealed record Launch(string File, params string[] Prefix)
{
    /// <summary>在 WSL 里时是发行版的名字。</summary>
    public string? Distro { get; init; }

    /// <summary>WSL 里的命令整条交给登录 shell，不能拆成一个个参数。</summary>
    public bool OneLine { get; init; }

    /// <summary>另外登录的账户：用官方规定的环境变量，把登录和设置指到它自己的目录。</summary>
    private (string Name, string Value)? Room { get; init; }

    public Launch For(Tracked account) => account.Dir is null ? this : this with
    {
        Room = (account.Provider == Provider.ClaudeCode ? "CLAUDE_CONFIG_DIR" : "CODEX_HOME", Distro is null ? account.Dir : "$HOME/" + Rooms.InWsl(account)),
    };

    /// <summary>写进 PowerShell 里给人看、给人运行的样子。</summary>
    public string Typed(string args) => Distro is null
        ? $"{(Room is { } room ? $"$env:{room.Name} = '{room.Value.Replace("'", "''")}'; " : "")}& \"{(Prefix.Length > 0 ? Prefix[^1] : File)}\" {args}"
        : $"wsl -d {Distro} -- bash -lic '{InRoom(Prefix[^1])} {args}'";

    private string InRoom(string command) => Room is { } room ? $"env {room.Name}={room.Value} {command}" : command;

    public ProcessStartInfo With(params string[] args)
    {
        var info = new ProcessStartInfo(File)
        {
            UseShellExecute = false,
            CreateNoWindow = true,
            RedirectStandardInput = true,
            RedirectStandardOutput = true,
            RedirectStandardError = true,
            StandardInputEncoding = new UTF8Encoding(false),
            StandardOutputEncoding = Encoding.UTF8,
            StandardErrorEncoding = Encoding.UTF8,
            WorkingDirectory = Home.User,
        };
        foreach (var arg in Prefix) info.ArgumentList.Add(arg);
        if (OneLine) info.ArgumentList[^1] = InRoom(info.ArgumentList[^1]) + " " + string.Join(' ', args);
        else if (Room is { } room) info.Environment[room.Name] = room.Value;
        if (OneLine) { /* 参数已经在那一条里了 */ }
        else foreach (var arg in args) info.ArgumentList.Add(arg);
        info.Environment["PATH"] = Commands.SearchPath;
        info.Environment["NO_COLOR"] = "1";
        // 老版本的 wsl.exe 不认这个，会输出 UTF-16，读的时候再兜一次底
        info.Environment["WSL_UTF8"] = "1";
        return info;
    }
}

public sealed record Output(int Code, string Out, string Err);

public static class Commands
{
    /// <summary>
    /// 每次都重新读注册表里的 PATH：圆缺常驻托盘，你后来才装的命令也要找得到。
    /// 再补上几个常见的安装位置。
    /// </summary>
    public static string SearchPath
    {
        get
        {
            var parts = new List<string?> { Environment.GetEnvironmentVariable("PATH") };
            if (OperatingSystem.IsWindows())
            {
                parts.Add(Environment.GetEnvironmentVariable("PATH", EnvironmentVariableTarget.User));
                parts.Add(Environment.GetEnvironmentVariable("PATH", EnvironmentVariableTarget.Machine));
                var roaming = Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData);
                var local = Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData);
                parts.AddRange(
                [
                    Path.Combine(roaming, "npm"), Path.Combine(local, "Kiro-Cli"), Path.Combine(local, "Kiro-Cli", "bin"), Path.Combine(local, "pnpm"),
                    Path.Combine(local, "Volta", "bin"), Path.Combine(local, "Microsoft", "WinGet", "Links"), Path.Combine(Home.User, ".local", "bin"),
                    Path.Combine(Home.User, ".bun", "bin"), Path.Combine(Home.User, ".cargo", "bin"), Path.Combine(Home.User, "scoop", "shims"),
                ]);
            }
            var dirs = parts.SelectMany(p => (p ?? "").Split(Path.PathSeparator)).Select(d => d.Trim().Trim('"')).Where(d => d != "");
            return string.Join(Path.PathSeparator, dirs.Distinct(OperatingSystem.IsWindows() ? StringComparer.OrdinalIgnoreCase : StringComparer.Ordinal));
        }
    }

    /// <param name="skip">这些目录里的同名程序不算。</param>
    public static Launch? Find(string name, params string[] skip)
    {
        string[] names = OperatingSystem.IsWindows() ? [name + ".exe", name + ".cmd", name + ".bat"] : [name];
        foreach (var dir in SearchPath.Split(Path.PathSeparator).Where(d => !skip.Any(s => d.Contains(s, StringComparison.OrdinalIgnoreCase))))
            foreach (var file in names)
            {
                var path = Path.Combine(dir, file);
                if (!File.Exists(path)) continue;
                // npm 装的命令是 .cmd，要经过 cmd 才能启动
                return path.EndsWith(".exe", StringComparison.OrdinalIgnoreCase) || !OperatingSystem.IsWindows()
                    ? new(path)
                    : new(Path.Combine(Environment.SystemDirectory, "cmd.exe"), "/d", "/c", path);
            }
        return null;
    }

    /// <summary>超时或启动不了返回 null。</summary>
    public static async Task<Output?> Run(ProcessStartInfo info, TimeSpan timeout, string? input = null)
    {
        using var process = Start(info);
        if (process is null) return null;
        using var limit = new CancellationTokenSource(timeout);
        try
        {
            var output = ReadAll(process.StandardOutput, limit.Token);
            var error = ReadAll(process.StandardError, limit.Token);
            if (input is not null) await process.StandardInput.WriteAsync(input.AsMemory(), limit.Token);
            process.StandardInput.Close();
            await process.WaitForExitAsync(limit.Token);
            return new(process.ExitCode, await output, await error);
        }
        catch (Exception e) when (e is OperationCanceledException or IOException)
        {
            return null;
        }
        finally
        {
            Kill(process);
        }
    }

    public static Process? Start(ProcessStartInfo info)
    {
        try { return Process.Start(info); }
        catch (Exception e) when (e is System.ComponentModel.Win32Exception or InvalidOperationException or IOException) { return null; }
    }

    public static void Kill(Process process)
    {
        try { if (!process.HasExited) process.Kill(entireProcessTree: true); }
        catch (Exception e) when (e is System.ComponentModel.Win32Exception or InvalidOperationException or AggregateException) { /* 已经自己退出了 */ }
    }

    // UTF-16 的输出按 UTF-8 读，每个字母后面会多一个空字符，去掉就行
    private static async Task<string> ReadAll(StreamReader reader, CancellationToken stop) => (await reader.ReadToEndAsync(stop)).Replace("\0", "");
}
