using System.Diagnostics;
using System.Text;
using Yuanque.Model;
using Yuanque.Parse;

namespace Yuanque.Host;

/// <summary>问一次的结果。Problem 为空就是拿到了读数。</summary>
/// <param name="Why">问不到的原因，同步给手机时用。</param>
/// <param name="Fix">用户点一下就能解决的话，要做什么。</param>
/// <param name="Partial">问不到，但还有日志可看，不算读不到。</param>
public sealed record Answer(IReadOnlyList<Reading> Readings, string? Problem = null, Trouble? Why = null, Fix? Fix = null, bool Partial = false, string? Plan = null)
{
    public static Answer Fail(string problem, Trouble why = Trouble.Failed, Fix? fix = null) => new([], problem, why, fix);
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

    /// <summary>套餐不会天天变，开着的时候每个账户问一次就够。</summary>
    private readonly Dictionary<string, string> _plans = [];

    /// <summary>--safe-mode 不加载你的 hooks、插件和 MCP，--no-session-persistence 不留会话记录。</summary>
    private static ProcessStartInfo Usage(Launch program, params string[] more) =>
        program.With(["-p", "/usage", "--output-format", "stream-json", "--verbose", "--safe-mode", "--no-session-persistence", .. more]);

    /// <summary>桌面 App 也叫 claude.exe，不能误把它打开。</summary>
    public async Task<Launch?> Find() => Commands.Find("claude", "WindowsApps", "AnthropicClaude") ?? await wsl.Find("claude");

    /// <summary>登录了没有。别家供应商的环境变量不算。</summary>
    public async Task<bool> IsSignedIn(Launch program) => ClaudeUsage.LoginOf((await Commands.Run(Alone(program.With("auth", "status", "--json")), TimeSpan.FromSeconds(30)))?.Out ?? "") == "claude.ai";

    private ProcessStartInfo Alone(ProcessStartInfo info)
    {
        foreach (var name in Overrides) info.Environment.Remove(name);
        info.WorkingDirectory = home.Dir;
        return info;
    }

    public async Task<Answer> Ask(Tracked account)
    {
        if (await Find() is not { } found) return Answer.Fail(Words.Say("program.noClaude"), Trouble.NotInstalled, Fix.InstallClaude);
        var program = found.For(account);
        // CC Switch 之类把别家的地址写在用户设置里。这里只问订阅额度，所以先不读用户设置，切走了也照样问得到
        var result = await Commands.Run(Alone(Usage(program, "--setting-sources", "local")), TimeSpan.FromSeconds(60));
        var readings = ClaudeUsage.Parse(result?.Out ?? "", DateTimeOffset.UtcNow);
        var said = result?.Out + result?.Err;
        if (readings is not { Count: > 0 })
        {
            // 这样问不出来，就照它平时的设置再问一次
            result = await Commands.Run(Usage(program), TimeSpan.FromSeconds(60)) ?? result;
            said += result?.Out + result?.Err;
            readings = ClaudeUsage.Parse(result?.Out ?? "", DateTimeOffset.UtcNow) ?? readings;
        }
        if (result is null) return Answer.Fail(Words.Say("program.noReply", ("program", "Claude Code")));
        if (readings is { Count: 0 }) return Answer.Fail(Words.Say("program.claudeLater"));
        if (readings is not null)
        {
            if (!_plans.TryGetValue(account.Id, out var plan)) _plans[account.Id] = plan = Plans.OfClaude((await Commands.Run(program.With("auth", "status"), TimeSpan.FromSeconds(30)))?.Out ?? "") ?? "";
            return new(readings, Plan: plan == "" ? null : plan);
        }
        if (ClaudeUsage.IsTooOld(said)) return Answer.Fail(Words.Say("trouble.here.TOO_OLD", ("provider", Provider.ClaudeCode.Name())), Trouble.TooOld, Fix.UpdateClaude(found));
        var status = await Commands.Run(program.With("auth", "status"), TimeSpan.FromSeconds(30));
        return ClaudeUsage.LoginOf(status?.Out ?? "") switch
        {
            null => Answer.Fail(Words.Say("trouble.here.SIGNED_OUT", ("name", account.Who.Full)), Trouble.SignedOut, Fix.Login(Provider.ClaudeCode, program, account.Name)),
            "claude.ai" => Answer.Fail(Words.Say("program.noQuota", ("program", "Claude Code"))),
            // 圆缺自己建的目录不会被切走，只能是按量付费的账号
            _ when account.Dir is not null => Answer.Fail(Words.Say("trouble.here.NO_PLAN"), Trouble.NoPlan),
            _ => Answer.Fail(Words.Say("trouble.here.OTHER_PROVIDER", ("provider", Provider.ClaudeCode.Name())), Trouble.OtherProvider, Fix.Login(Provider.ClaudeCode, program)),
        };
    }
}

public sealed class CodexCollector(Wsl wsl, string? dir = null)
{
    private const int Tail = 1_000_000;
    private readonly string _dir = dir ?? Environment.GetEnvironmentVariable("CODEX_HOME") ?? Path.Combine(Home.User, ".codex");
    private (string, long)? _seen;

    public bool Installed => Directory.Exists(_dir);

    public static async Task<Launch?> Find(Wsl wsl) => Commands.Find("codex") ?? await wsl.Find("codex");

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
    public async Task<Answer> Ask(Tracked account)
    {
        if (await Find(wsl) is not { } found) return Answer.Fail(Installed ? Words.Say("program.noCodexButLogs") : Words.Say("program.notFound", ("program", "codex")), Trouble.NotInstalled) with { Partial = Installed };
        var program = found.For(account);
        using var process = Commands.Start(program.With("app-server"));
        if (process is null) return Answer.Fail(Words.Say("program.noStart", ("program", "codex")));
        process.ErrorDataReceived += static (_, _) => { };
        process.BeginErrorReadLine();
        using var limit = new CancellationTokenSource(TimeSpan.FromSeconds(25));
        try
        {
            await Send(process, """{"id":1,"method":"initialize","params":{"clientInfo":{"name":"yuanque","title":"Yuanque","version":"VERSION"}}}""".Replace("VERSION", About.Version));
            if (await WaitFor(process, 1, limit.Token) is null) return Answer.Fail(Words.Say("program.noReply", ("program", "codex")));
            await Send(process, """{"method":"initialized"}""");
            await Send(process, """{"id":2,"method":"account/rateLimits/read"}""");
            if (await WaitFor(process, 2, limit.Token) is not { } reply) return Answer.Fail(Words.Say("program.noReply", ("program", "codex")));
            var readings = CodexUsage.ParseRateLimits(reply, DateTimeOffset.UtcNow);
            if (readings.Count > 0) return new(readings, Plan: Plans.OfCodex(reply));
            return reply.Contains("authentication required") ? Answer.Fail(Words.Say("trouble.here.SIGNED_OUT", ("name", account.Who.Full)), Trouble.SignedOut, Fix.Login(Provider.Codex, program, account.Name)) : Answer.Fail(Words.Say("program.noQuota", ("program", "codex")));
        }
        catch (OperationCanceledException) { return Answer.Fail(Words.Say("program.noReply", ("program", "codex"))); }
        catch (IOException) { return Answer.Fail(Words.Say("program.quitEarly", ("program", "codex"))); }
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
        if ((Commands.Find("kiro-cli") ?? await wsl.Find("kiro-cli")) is not { } program) return Answer.Fail(Words.Say("program.notFound", ("program", "kiro-cli")), Trouble.NotInstalled);
        if (await Commands.Run(program.With("chat", "--no-interactive", "/usage", "--v2"), TimeSpan.FromSeconds(40)) is not { } result) return Answer.Fail(Words.Say("program.noReply", ("program", "kiro-cli")));
        var readings = KiroUsage.Parse(result.Out + "\n" + result.Err, DateTimeOffset.UtcNow);
        if (readings.Count > 0) return new(readings);
        return Answer.Fail(result.Code != 0 ? Words.Say("program.kiroFailed") : Words.Say("program.kiroUnknown"));
    }
}

/// <summary>官方的 Grok 终端版自带 grok usage --json，2.0 起才有。</summary>
public sealed class GrokCollector(Wsl wsl)
{
    public async Task<Answer> Ask()
    {
        if ((Commands.Find("grok") ?? await wsl.Find("grok")) is not { } program) return Answer.Fail(Words.Say("program.notFound", ("program", "grok")), Trouble.NotInstalled);
        // 还有别的程序也叫 grok，把后面的字当成提问发出去就花钱了。先看版本，对得上才往下问
        var version = GrokUsage.MajorOf((await Commands.Run(program.With("--version"), TimeSpan.FromSeconds(15)))?.Out ?? "");
        if (version is null) return Answer.Fail(Words.Say("program.noReply", ("program", "grok")));
        if (version < 2) return Answer.Fail(Words.Say("trouble.here.TOO_OLD", ("provider", Provider.Grok.Name())), Trouble.TooOld, Fix.UpdateGrok(program));
        if (await Commands.Run(program.With("usage", "--json"), TimeSpan.FromSeconds(15)) is not { } result) return Answer.Fail(Words.Say("program.noReply", ("program", "grok")));
        var (readings, plan) = GrokUsage.Parse(result.Out, DateTimeOffset.UtcNow);
        if (readings.Count > 0) return new(readings, Plan: plan);
        return GrokUsage.SaysSignIn(result.Out + result.Err) ? Answer.Fail(Words.Say("trouble.here.SIGNED_OUT", ("name", Provider.Grok.Name())), Trouble.SignedOut, Fix.Login(Provider.Grok, program)) : Answer.Fail(Words.Say("program.noQuota", ("program", "grok")));
    }
}

/// <summary>
/// 官方的 Copilot 终端版能当服务跑，用 JSON-RPC 问 account.getQuota，不花额度。
/// 文档：https://docs.github.com/en/copilot/how-tos/copilot-sdk/features/usage-and-billing
/// </summary>
public sealed class CopilotCollector(Wsl wsl)
{
    public async Task<Answer> Ask()
    {
        if ((Commands.Find("copilot") ?? await wsl.Find("copilot")) is not { } program) return Answer.Fail(Words.Say("program.notFound", ("program", "copilot")), Trouble.NotInstalled);
        using var process = Commands.Start(program.With("--headless", "--stdio", "--no-auto-update"));
        if (process is null) return Answer.Fail(Words.Say("program.noStart", ("program", "copilot")));
        process.ErrorDataReceived += static (_, _) => { };
        process.BeginErrorReadLine();
        using var limit = new CancellationTokenSource(TimeSpan.FromSeconds(40));
        try
        {
            await process.StandardInput.BaseStream.WriteAsync(Frames.Pack("""{"jsonrpc":"2.0","id":1,"method":"account.getQuota","params":{}}"""), limit.Token);
            await process.StandardInput.BaseStream.FlushAsync(limit.Token);
            while (await Frames.Read(process.StandardOutput.BaseStream, limit.Token) is { } message)
            {
                if (CodexUsage.ReplyId(message) != 1) continue;
                var readings = CopilotUsage.Parse(message, DateTimeOffset.UtcNow);
                if (readings.Count > 0) return new(readings);
                return message.Contains("Not authenticated") ? Answer.Fail(Words.Say("trouble.here.SIGNED_OUT", ("name", Provider.Copilot.Name())), Trouble.SignedOut, Fix.Login(Provider.Copilot, program))
                    : CopilotUsage.IsUnlimited(message) ? Answer.Fail(Words.Say("program.unlimited"), Trouble.NoPlan) : Answer.Fail(Words.Say("program.noQuota", ("program", "copilot")));
            }
            return Answer.Fail(Words.Say("program.quitEarly", ("program", "copilot")));
        }
        catch (OperationCanceledException) { return Answer.Fail(Words.Say("program.noReply", ("program", "copilot"))); }
        catch (IOException) { return Answer.Fail(Words.Say("program.quitEarly", ("program", "copilot"))); }
        finally { Commands.Kill(process); }
    }
}

/// <summary>JSON-RPC 的一种传法：先写 Content-Length，空一行，再写内容。</summary>
internal static class Frames
{
    public static byte[] Pack(string json)
    {
        var body = Encoding.UTF8.GetBytes(json);
        return [.. Encoding.ASCII.GetBytes($"Content-Length: {body.Length}\r\n\r\n"), .. body];
    }

    /// <summary>读完了返回 null。</summary>
    public static async Task<string?> Read(Stream stream, CancellationToken stop)
    {
        var length = 0;
        while (true)
        {
            var line = new StringBuilder();
            var one = new byte[1];
            while (true)
            {
                if (await stream.ReadAsync(one, stop) == 0) return null;
                if (one[0] == '\n') break;
                if (line.Length < 1000) line.Append((char)one[0]);
            }
            var text = line.ToString().Trim();
            if (text == "" && length > 0) break;
            if (text.StartsWith("Content-Length:", StringComparison.OrdinalIgnoreCase)) _ = int.TryParse(text["Content-Length:".Length..], out length);
            if (length is < 0 or > 10_000_000) return null;
        }
        var body = new byte[length];
        await stream.ReadExactlyAsync(body, stop);
        return Encoding.UTF8.GetString(body);
    }
}
