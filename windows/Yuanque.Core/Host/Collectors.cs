using System.Diagnostics;
using Yuanque.Model;
using Yuanque.Parse;

namespace Yuanque.Host;

/// <summary>问一次的结果。Problem 为空就是拿到了读数。</summary>
/// <param name="Missing">这台电脑上没装这个工具，不算出错。</param>
/// <param name="Fix">用户点一下就能解决的话，要做什么。</param>
/// <param name="Switched">Claude Code 被切到了别的供应商，问不到订阅的额度。</param>
/// <param name="Partial">问不到，但还有日志可看，不算读不到。</param>
public sealed record Answer(List<Reading> Readings, string? Problem = null, bool Missing = false, Fix? Fix = null, bool Switched = false, bool Partial = false, string? Plan = null)
{
    public static Answer Fail(string problem, bool missing = false, Fix? fix = null) => new([], problem, missing, fix);
}

/// <summary>读状态栏脚本存下的最新用量。Windows 和每个 WSL 各写一份。</summary>
public sealed class ClaudeCollector(Home home)
{
    private readonly Dictionary<string, DateTime> _seen = [];

    /// <summary>状态栏脚本有没有被 Claude Code 运行过，运行时有没有收到额度。</summary>
    public StatusLine Heard => Directory.EnumerateFiles(home.Dir, "claude-status*.json").Any() ? StatusLine.Working
        : Directory.EnumerateFiles(home.Dir, "claude-status*.seen").Any() ? StatusLine.NoLimits : StatusLine.Never;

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

/// <summary>
/// 官方的 Claude Code 终端版，只装好、登录过就行，不用开着。让它自己执行 /usage，登录和令牌都由它管。
/// 桌面 App 和 VS Code 插件里的 Claude Code 不对外提供命令，但套餐额度是同一份，从这里查到的数字一样准。
/// </summary>
public sealed class ClaudeCli(Wsl wsl, Home home)
{
    /// <summary>
    /// 用了其中任何一个，Claude Code 就不用订阅登录，改用别的供应商或者 API Key。
    /// 顺序见 https://code.claude.com/docs/en/authentication 的 Authentication precedence。
    /// </summary>
    private static readonly string[] Overrides =
    [
        "CLAUDE_CODE_USE_BEDROCK", "CLAUDE_CODE_USE_VERTEX", "CLAUDE_CODE_USE_FOUNDRY", "ANTHROPIC_AUTH_TOKEN", "ANTHROPIC_API_KEY", "ANTHROPIC_BASE_URL", "ANTHROPIC_PROFILE",
    ];

    /// <summary>套餐不会天天变，开着的时候问一次就够。</summary>
    private string? _plan;

    /// <summary>--safe-mode 不加载你的 hooks、插件和 MCP，--no-session-persistence 不留会话记录。</summary>
    private static ProcessStartInfo Usage(Launch program, params string[] more) =>
        program.With(["-p", "/usage", "--output-format", "stream-json", "--verbose", "--safe-mode", "--no-session-persistence", .. more]);

    public async Task<Answer> Ask()
    {
        // 桌面 App 也叫 claude.exe，不能误把它打开
        if ((Commands.Find("claude", "WindowsApps", "AnthropicClaude") ?? await wsl.Find("claude")) is not { } program)
            return Answer.Fail("没找到官方的终端版", missing: true, Fix.InstallClaude);
        // CC Switch 之类把别家的地址写在用户设置里。这里只问订阅额度，所以先不读用户设置，切走了也照样问得到
        var alone = Usage(program, "--setting-sources", "local");
        foreach (var name in Overrides) alone.Environment.Remove(name);
        alone.WorkingDirectory = home.Dir;
        var result = await Commands.Run(alone, TimeSpan.FromSeconds(60));
        var readings = ClaudeUsage.Parse(result?.Out ?? "", DateTimeOffset.UtcNow);
        var said = result?.Out + result?.Err;
        if (readings is not { Count: > 0 })
        {
            // 这样问不出来，就照它平时的设置再问一次
            result = await Commands.Run(Usage(program), TimeSpan.FromSeconds(60)) ?? result;
            said += result?.Out + result?.Err;
            readings = ClaudeUsage.Parse(result?.Out ?? "", DateTimeOffset.UtcNow) ?? readings;
        }
        if (result is null) return Answer.Fail("Claude Code 没有回应");
        if (readings is { Count: 0 }) return Answer.Fail("Claude Code 暂时查不到套餐用量，过几分钟会再试");
        if (readings is not null)
        {
            _plan ??= Plans.OfClaude((await Commands.Run(program.With("auth", "status"), TimeSpan.FromSeconds(30)))?.Out ?? "") ?? "";
            return new(readings, Plan: _plan == "" ? null : _plan);
        }
        if (ClaudeUsage.IsTooOld(said)) return Answer.Fail("Claude Code 的版本太旧", fix: Fix.UpdateClaude(program));
        var status = await Commands.Run(program.With("auth", "status"), TimeSpan.FromSeconds(30));
        return ClaudeUsage.LoginOf(status?.Out ?? "") switch
        {
            null => Answer.Fail("Claude Code 还没登录", fix: Fix.LoginClaude(program)),
            "claude.ai" => Answer.Fail("Claude Code 没给出套餐用量"),
            _ => Answer.Fail("Claude Code 正在用其他供应商", fix: Fix.LoginClaude(program)) with { Switched = true },
        };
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
        if ((Commands.Find("codex") ?? await wsl.Find("codex")) is not { } program) return Answer.Fail(Installed ? "没找到 codex 命令，只读会话日志" : "没找到 Codex", missing: !Installed) with { Partial = Installed };
        using var process = Commands.Start(program.With("app-server"));
        if (process is null) return Answer.Fail("codex 启动不了");
        process.ErrorDataReceived += static (_, _) => { };
        process.BeginErrorReadLine();
        using var limit = new CancellationTokenSource(TimeSpan.FromSeconds(25));
        try
        {
            await Send(process, """{"id":1,"method":"initialize","params":{"clientInfo":{"name":"yuanque","title":"Yuanque","version":"2.0.0"}}}""");
            if (await WaitFor(process, 1, limit.Token) is null) return Answer.Fail("codex 没有回应");
            await Send(process, """{"method":"initialized"}""");
            await Send(process, """{"id":2,"method":"account/rateLimits/read"}""");
            if (await WaitFor(process, 2, limit.Token) is not { } reply) return Answer.Fail("codex 没有回应");
            var readings = CodexUsage.ParseRateLimits(reply, DateTimeOffset.UtcNow);
            if (readings.Count > 0) return new(readings, Plan: Plans.OfCodex(reply));
            return reply.Contains("authentication required") ? Answer.Fail("Codex 还没登录 ChatGPT 账号", fix: Fix.LoginCodex(program)) : Answer.Fail("codex 没给出额度");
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
