using System.Diagnostics;
using Yuliang.Model;
using Yuliang.Parse;

namespace Yuliang.Host;

/// <summary>问一次的结果。Problem 为空就是拿到了读数。</summary>
/// <param name="Missing">这台电脑上没装这个工具，不算出错。</param>
public sealed record Answer(List<Reading> Readings, string? Problem = null, bool Missing = false)
{
    public static Answer Fail(string problem, bool missing = false) => new([], problem, missing);
}

/// <summary>读状态栏脚本存下的最新用量。Windows 和每个 WSL 各写一份。</summary>
public sealed class ClaudeCollector(Home home)
{
    private readonly Dictionary<string, DateTime> _seen = [];

    /// <summary>Claude Code 跑过状态栏脚本，但给的内容里没有额度。</summary>
    public bool Silent => Directory.EnumerateFiles(home.Dir, "claude-status*.seen").Any();

    public List<Reading> Poll()
    {
        var readings = new List<Reading>();
        foreach (var file in new DirectoryInfo(home.Dir).GetFiles("claude-status*.json"))
        {
            if (_seen.GetValueOrDefault(file.Name) == file.LastWriteTimeUtc) continue;
            _seen[file.Name] = file.LastWriteTimeUtc;
            if (home.Read(file.Name) is { } text) readings.AddRange(ClaudeStatusLine.Parse(text, file.LastWriteTimeUtc));
        }
        return readings;
    }
}

public sealed class CodexCollector(Wsl wsl, string? dir = null)
{
    private const int Tail = 1_000_000;
    private readonly string _dir = dir ?? Environment.GetEnvironmentVariable("CODEX_HOME") ?? Path.Combine(Home.User, ".codex");
    private (string, long)? _seen;

    public bool Installed => Directory.Exists(_dir);

    /// <summary>从最近的几个会话日志里找最新的一条额度记录。日志可能很大，只读末尾。</summary>
    public List<Reading> PollLogs()
    {
        var files = RecentLogs();
        if (files.Count == 0) return [];
        var mark = (files[0].FullName, files[0].Length);
        if (mark == _seen) return [];
        _seen = mark;
        return files.Select(LastReading).Where(r => r.Count > 0).MaxBy(r => r[0].ObservedAt) ?? [];
    }

    private List<FileInfo> RecentLogs()
    {
        static IEnumerable<DirectoryInfo> NewestFirst(DirectoryInfo d) =>
            d.Exists ? d.GetDirectories().Where(x => x.Name.All(char.IsAsciiDigit)).OrderByDescending(x => x.Name, StringComparer.Ordinal) : [];
        var days = NewestFirst(new(Path.Combine(_dir, "sessions"))).SelectMany(NewestFirst).SelectMany(NewestFirst).Take(8);
        return days.SelectMany(d => d.GetFiles("*.jsonl")).OrderByDescending(f => f.LastWriteTimeUtc).Take(5).ToList();
    }

    private static List<Reading> LastReading(FileInfo file)
    {
        try
        {
            // Codex 正在往里写，要允许它继续写
            using var stream = new FileStream(file.FullName, FileMode.Open, FileAccess.Read, FileShare.ReadWrite | FileShare.Delete);
            if (stream.Length > Tail) stream.Seek(-Tail, SeekOrigin.End);
            using var reader = new StreamReader(stream);
            return reader.ReadToEnd().Split('\n').Reverse().Select(CodexUsage.ParseLogLine).FirstOrDefault(r => r.Count > 0) ?? [];
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException) { return []; }
    }

    /// <summary>问官方 CLI 自带的 app-server 要当前额度，登录由 Codex 自己处理，我们拿不到也不需要令牌。</summary>
    public async Task<Answer> Ask()
    {
        if ((Commands.Find("codex") ?? await wsl.Find("codex")) is not { } program) return Answer.Fail(Installed ? "没找到 codex 命令，只读会话日志" : "没找到 Codex", missing: !Installed);
        using var process = Commands.Start(program.With("app-server"));
        if (process is null) return Answer.Fail("codex 启动不了");
        process.ErrorDataReceived += static (_, _) => { };
        process.BeginErrorReadLine();
        using var limit = new CancellationTokenSource(TimeSpan.FromSeconds(25));
        try
        {
            await Send(process, """{"id":1,"method":"initialize","params":{"clientInfo":{"name":"yuliang","title":"Yuliang","version":"1.0.1"}}}""");
            if (await WaitFor(process, 1, limit.Token) is null) return Answer.Fail("codex 没有回应");
            await Send(process, """{"method":"initialized"}""");
            await Send(process, """{"id":2,"method":"account/rateLimits/read"}""");
            if (await WaitFor(process, 2, limit.Token) is not { } reply) return Answer.Fail("codex 没有回应");
            var readings = CodexUsage.ParseRateLimits(reply, DateTimeOffset.UtcNow);
            if (readings.Count > 0) return new(readings);
            return Answer.Fail(reply.Contains("authentication required") ? "codex 还没登录 ChatGPT 账号" : "codex 没给出额度");
        }
        catch (OperationCanceledException) { return Answer.Fail("codex 没有回应"); }
        catch (IOException) { return Answer.Fail("codex 提前退出了"); }
        finally { Commands.Kill(process); }
    }

    private static async Task Send(Process process, string line)
    {
        await process.StandardInput.WriteAsync(line + "\n");
        await process.StandardInput.FlushAsync();
    }

    private static async Task<string?> WaitFor(Process process, int id, CancellationToken stop)
    {
        while (await process.StandardOutput.ReadLineAsync(stop) is { } line)
            if (CodexUsage.ReplyId(line) == id) return line;
        return null;
    }
}

/// <summary>kiro-cli 没有专门的用量命令，只能让它执行 /usage。--v2 保证这是本地命令，不会当成提问发给模型。</summary>
public sealed class KiroCollector(Wsl wsl)
{
    public async Task<Answer> Ask()
    {
        if ((Commands.Find("kiro-cli") ?? await wsl.Find("kiro-cli")) is not { } program) return Answer.Fail("没找到 kiro-cli 命令", missing: true);
        if (await Commands.Run(program.With("chat", "--no-interactive", "/usage", "--v2"), TimeSpan.FromSeconds(40)) is not { } result) return Answer.Fail("kiro-cli 没有回应");
        var readings = KiroUsage.Parse(result.Out + "\n" + result.Err, DateTimeOffset.UtcNow);
        if (readings.Count > 0) return new(readings);
        return Answer.Fail(result.Code != 0 ? "kiro-cli 报错，可能没登录或版本太旧" : "没认出 kiro-cli 打印的用量");
    }
}
