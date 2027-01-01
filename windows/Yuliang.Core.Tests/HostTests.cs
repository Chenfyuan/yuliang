using System.Diagnostics;
using System.Net;
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;
using static Yuliang.Tests.Samples;
using Yuliang.Host;
using Yuliang.Net;

namespace Yuliang.Tests;

public sealed class HostTests : IDisposable
{
    private const string Input = """{"session_id":"s","cwd":"/a b","rate_limits":{"five_hour":{"used_percentage":78.4,"resets_at":1799999999},"seven_day":{"used_percentage":39,"resets_at":1800000000}}}""";
    private static readonly bool Windows = OperatingSystem.IsWindows();

    private readonly string _root = Directory.CreateTempSubdirectory("yuliang test 空格").FullName;
    private readonly Home _home;
    private readonly string _claude;
    private readonly string _settings;
    private readonly LocalClaudeSetup _setup;

    public HostTests()
    {
        _home = new(Path.Combine(_root, ".yuliang"));
        _claude = Directory.CreateDirectory(Path.Combine(_root, ".claude")).FullName;
        _settings = Path.Combine(_claude, "settings.json");
        _setup = new(_home, _claude);
    }

    public void Dispose()
    {
        try { Directory.Delete(_root, recursive: true); }
        catch (IOException) { /* 刚结束的子进程可能还占着 */ }
    }

    /// <summary>照 Claude Code 的做法执行设置里的状态栏命令。</summary>
    private async Task<string> StatusLine(Launch shell, string? settings = null, string input = Input)
    {
        var command = (string)JsonNode.Parse(File.ReadAllText(settings ?? _settings))!["statusLine"]!["command"]!;
        var result = await Commands.Run(shell.With(command), TimeSpan.FromSeconds(60), input);
        Assert.NotNull(result);
        Assert.Equal("", result.Err);
        return result.Out.Replace("\r\n", "\n");
    }

    /// <summary>Windows 上装了 Git 就用 Git Bash，没装就用 PowerShell，两种都要能跑。</summary>
    private static IEnumerable<Launch> Shells()
    {
        if (!Windows) return [new("/bin/sh", "-c")];
        return [new(@"C:\Program Files\Git\bin\bash.exe", "-c"), new("powershell", "-NoProfile", "-Command")];
    }

    [Fact]
    public async Task ConnectsWithoutExistingStatusLine()
    {
        const string before = """{"model":"opus","permissions":{"allow":["Bash(ls:*)"]}}""";
        File.WriteAllText(_settings, before);
        Assert.Equal(ClaudeState.Ready, await _setup.State());
        await _setup.Connect();
        Assert.Equal(ClaudeState.Connected, await _setup.State());
        foreach (var shell in Shells())
        {
            File.Delete(_home.File("claude-status.json"));
            Assert.Equal("5 小时剩 21%  每周剩 61%".Replace("21", Windows ? "21" : "22"), (await StatusLine(shell)).Trim());
            var got = new ClaudeCollector(_home).Poll();
            Assert.Equal([(WindowKind.FiveHour, 78.4), (WindowKind.Week, 39.0)], got.Select(r => (r.Window, r.UsedPercent!.Value)));
        }
        await _setup.Disconnect();
        Assert.Equal(before, JsonNode.Parse(File.ReadAllText(_settings))!.ToJsonString());
    }

    /// <summary>接上了但没有额度（刚开始的会话，或者不是订阅账号），要能说得出来。</summary>
    [Fact]
    public async Task NoticesSessionsWithoutLimits()
    {
        await _setup.Connect();
        var collector = new ClaudeCollector(_home);
        foreach (var shell in Shells())
        {
            Assert.Equal(Host.StatusLine.Never, collector.Heard);
            await StatusLine(shell, input: """{"model":{"id":"opus"}}""");
            Assert.Equal(Host.StatusLine.NoLimits, collector.Heard);
            await StatusLine(shell);
            Assert.Equal(Host.StatusLine.Working, collector.Heard);
            File.Delete(_home.File("claude-status.json"));
        }
        await StatusLine(Shells().Last(), input: "{}");
        await _setup.Disconnect();
        Assert.Equal(Host.StatusLine.Never, collector.Heard);
    }

    [Fact]
    public async Task RenewsScriptFromAnOlderVersion()
    {
        await _setup.Connect();
        var name = Windows ? "claude-statusline.ps1" : "claude-statusline.sh";
        var current = _home.Read(name);
        _home.Write(name, "旧的");
        await _setup.Renew();
        Assert.Equal(current, _home.Read(name));
        Assert.Equal(ClaudeState.Connected, await _setup.State());
    }

    /// <summary>首页：没数据的工具要说明原因，没装的 Codex 和 Kiro 不占地方，关掉的不再出现。</summary>
    [Fact]
    public void HomeSaysWhatIsMissing()
    {
        var codex = Of(Provider.Codex, WindowKind.FiveHour, 0, default, Hours(5));
        var start = new AppState(new Config()) { Readings = [codex] };
        static List<Slot> Home(AppState s) => Slots.Of(s, s.Overview(Now));
        static AppState With(AppState s, string link, Link value) => s with { Links = s.Links.SetItem(link, value) };
        Assert.Equal([Provider.Codex], Home(start).Select(s => s.Provider));

        var missing = With(With(start, Engine.Kiro, new("没找到 kiro-cli 命令", Missing: true)), Engine.Claude, new("没找到官方的终端版", Missing: true, Fix: Fix.InstallClaude));
        Assert.Equal([(Provider.ClaudeCode, Slots.MissingClaude, Fix.InstallClaude), (Provider.Codex, "", null)], Home(missing).Select(s => (s.Provider, s.Note, s.Fix)));
        Assert.Equal([Provider.Codex], Home(missing with { Config = missing.Config.Show(Provider.ClaudeCode, false) }).Select(s => s.Provider));

        var login = Fix.LoginClaude(new("C:\\x\\claude.exe"));
        Assert.Equal(("Claude Code 还没登录。", login), Home(With(start, Engine.Claude, new("Claude Code 还没登录", Fix: login))).Select(s => (s.Note, s.Fix)).First());
        Assert.Equal("& \"C:\\x\\claude.exe\" auth login", login.Command);

        // 有新读数时不提旧毛病，读数旧了才说为什么
        var broken = With(start, Engine.Codex, new("codex 没有回应"));
        Assert.Equal("", Home(broken).Single().Note);
        Assert.Equal("codex 没有回应。", Slots.Of(broken, broken.Overview(Now + Hours(1))).Single().Note);
        var nothing = start.Config.Show(Provider.ClaudeCode, false).Show(Provider.Codex, false).Show(Provider.Kiro, false);
        Assert.Empty(Home(broken with { Config = nothing }));
        Assert.Empty((broken with { Config = nothing }).Overview(Now).Tools);
    }

    /// <summary>照官方文档里的格式回答 /usage。没登录时的回答是从真的程序里抄来的。</summary>
    private const string FakeClaude = """
        const args = process.argv.slice(2).join(' ');
        if (args === 'auth status') { console.log(JSON.stringify({loggedIn: LOGIN !== 'none', authMethod: LOGIN})); process.exit(LOGIN === 'none' ? 1 : 0); }
        if (args !== '-p /usage --output-format stream-json --verbose --safe-mode --no-session-persistence') process.exit(3);
        console.log(JSON.stringify({type: 'system', subtype: 'init', claude_code_version: 'VERSION'}));
        console.log(JSON.stringify({type: 'assistant', message: {content: [{type: 'text', text: 'Estimated cost: $0.0000'}]}, REPORT}));
        console.log(JSON.stringify({type: 'result', subtype: 'success', num_turns: 0}));
        """;

    [Theory]
    [InlineData("claude.ai", "2.1.358", "usage_report: {rate_limits: {limits: [{kind: 'session', group: 'session', percent: 39, resets_at: '2099-01-01T10:00:00Z'}, {kind: 'weekly_all', group: 'weekly', percent: 12.5, resets_at: null}, {kind: 'weekly_scoped', group: 'weekly', percent: 90, resets_at: null}]}}", null, null)]
    [InlineData("claude.ai", "2.1.358", "usage_report: {rate_limits: null}", "Claude Code 暂时查不到套餐用量，过几分钟会再试", null)]
    [InlineData("none", "2.1.358", "", "Claude Code 还没登录", "登录")]
    [InlineData("api_key", "2.1.358", "", "Claude Code 用的不是订阅账号，没有套餐额度", "登录")]
    [InlineData("claude.ai", "2.1.200", "", "Claude Code 的版本太旧", "更新")]
    public async Task AsksClaudeCodeForPlanUsage(string login, string version, string report, string? problem, string? button)
    {
        var bin = FakeCommand("claude", FakeClaude.Replace("LOGIN", $"'{login}'").Replace("VERSION", version).Replace("REPORT", report));
        var path = Environment.GetEnvironmentVariable("PATH");
        Environment.SetEnvironmentVariable("PATH", bin + Path.PathSeparator + path);
        try
        {
            var got = await new ClaudeCli(new Wsl()).Ask();
            Assert.Equal((problem, button), (got.Problem, got.Fix?.Button));
            if (problem is null) Assert.Equal([(WindowKind.FiveHour, 39.0, true), (WindowKind.Week, 12.5, false)], got.Readings.Select(r => (r.Window, r.UsedPercent!.Value, r.ResetsAt is not null)));
        }
        finally { Environment.SetEnvironmentVariable("PATH", path); }
    }

    /// <summary>拿真的官方程序试：没登录时要认得出来。只在设了环境变量时跑，用单独的空目录，不碰谁的登录。</summary>
    [Fact]
    public async Task WorksWithTheRealClaudeCode()
    {
        if (Environment.GetEnvironmentVariable("YULIANG_TEST_CLAUDE") is null) return;
        var got = await new ClaudeCli(new Wsl()).Ask();
        Assert.Equal(("Claude Code 还没登录", "登录"), (got.Problem, got.Fix?.Button));
    }

    [Fact]
    public async Task KeepsTheUsersOwnStatusLine()
    {
        const string own = """{"statusLine":{"type":"command","command":"read x; echo \"mine: ${#x}\" && echo '第二行'","padding":0,"refreshInterval":5},"z":1}""";
        File.WriteAllText(_settings, own);
        await _setup.Connect();
        await _setup.Connect();
        Assert.Equal(5, (int)JsonNode.Parse(File.ReadAllText(_settings))!["statusLine"]!["refreshInterval"]!);
        Assert.Equal($"mine: {Input.Length}\n第二行\n", await StatusLine(Shells().First()));
        await _setup.Disconnect();
        Assert.True(JsonNode.DeepEquals(JsonNode.Parse(own), JsonNode.Parse(File.ReadAllText(_settings))));
        Assert.Equal(["claude-settings-backup.json"], Directory.GetFiles(_home.Dir).Select(Path.GetFileName));
    }

    /// <summary>没装 Git 的 Windows 上，状态栏命令是 PowerShell 写的。</summary>
    [Fact]
    public async Task KeepsPowerShellStatusLineWithoutGitBash()
    {
        if (!Windows) return;
        File.WriteAllText(_settings, """{"statusLine":{"type":"command","command":"$j = [Console]::In.ReadToEnd() | ConvertFrom-Json; Write-Output \"id: $($j.session_id)\""}}""");
        await _setup.Connect();
        Environment.SetEnvironmentVariable("CLAUDE_CODE_GIT_BASH_PATH", "none");
        try { Assert.Equal("id: s\n", await StatusLine(Shells().Last())); }
        finally { Environment.SetEnvironmentVariable("CLAUDE_CODE_GIT_BASH_PATH", null); }
    }

    [Theory]
    [InlineData("{ // 注释\n \"a\": 1 }")]
    [InlineData("""{"statusLine":{},"statusLine":{}}""")]
    [InlineData("[1]")]
    public async Task NeverTouchesBrokenSettings(string text)
    {
        File.WriteAllText(_settings, text);
        Assert.Equal(ClaudeState.Broken, await _setup.State());
        await Assert.ThrowsAsync<InvalidOperationException>(_setup.Connect);
        Assert.Equal(text, File.ReadAllText(_settings));
    }

    [Fact]
    public async Task WritesThroughSymlink()
    {
        var real = Path.Combine(_root, "dotfiles.json");
        File.WriteAllText(real, "{}");
        try { File.CreateSymbolicLink(_settings, real); }
        catch (IOException) when (Windows) { return; /* 没开开发者模式就建不了链接 */ }
        await _setup.Connect();
        Assert.NotNull(new FileInfo(_settings).LinkTarget);
        Assert.Contains("claude-statusline", File.ReadAllText(real));
    }

    /// <summary>用本机的 sh 冒充一个发行版，脚本和真的 WSL 里跑的一字不差。</summary>
    private sealed class FakeWsl(string linuxHome) : Wsl
    {
        public override IReadOnlyList<string> Installed() => ["Ubuntu", "Debian"];
        public override Task<IReadOnlyList<string>> Running() => Task.FromResult<IReadOnlyList<string>>(["Ubuntu"]);

        public override Task<Output?> Sh(string distro, string script, string? input = null, params string[] args)
        {
            var info = new Launch("/bin/sh", "-c", "wslpath() { printf %s \"$2\"; }; " + script, "yuliang").With(args);
            info.Environment["HOME"] = linuxHome;
            return Commands.Run(info, TimeSpan.FromSeconds(10), input);
        }
    }

    [Fact]
    public async Task ConnectsClaudeCodeInsideWsl()
    {
        if (Windows) return;
        var linux = Directory.CreateDirectory(Path.Combine(_root, "linux home")).FullName;
        var setup = new WslClaudeSetup(_home, new FakeWsl(linux), "Ubuntu");
        Assert.Equal(ClaudeState.NotFound, await setup.State());
        Directory.CreateDirectory(Path.Combine(linux, ".claude"));
        Assert.Equal(ClaudeState.Ready, await setup.State());
        var settings = Path.Combine(linux, ".claude", "settings.json");
        var real = Path.Combine(linux, "dotfiles.json");
        File.WriteAllText(real, """{"statusLine":{"type":"command","command":"cat >/dev/null; echo mine"}}""");
        File.CreateSymbolicLink(settings, real);
        await setup.Connect();
        Assert.Equal(ClaudeState.Connected, await setup.State());
        Assert.NotNull(new FileInfo(settings).LinkTarget);
        Assert.Equal("mine\n", await StatusLine(Shells().First(), settings));
        Assert.True(File.Exists(_home.File("claude-status.Ubuntu.json")));
        Assert.Equal(2, new ClaudeCollector(_home).Poll().Count);
        await setup.Disconnect();
        Assert.Equal("cat >/dev/null; echo mine", (string)JsonNode.Parse(File.ReadAllText(real))!["statusLine"]!["command"]!);
        Assert.False(File.Exists(_home.File("claude-status.Ubuntu.json")));
    }

    /// <summary>在真的 WSL 里走一遍。要先装好一个发行版，把名字放进 YULIANG_TEST_WSL。</summary>
    [Fact]
    public async Task WorksWithRealWsl()
    {
        if (Environment.GetEnvironmentVariable("YULIANG_TEST_WSL") is not { Length: > 0 } distro) return;
        var wsl = new Wsl();
        Assert.Contains(distro, wsl.Installed());
        // 有进程在跑，才算正在运行
        using var awake = Commands.Start(new Launch(Path.Combine(Environment.SystemDirectory, "wsl.exe"), "-d", distro, "-e", "sleep", "120").With())!;
        try
        {
            await Until(() => wsl.Running().Result.Contains(distro), "发行版运行起来");
            const string codex = """
                #!/bin/sh
                while read -r line; do case "$line" in
                  *'"id":1'*) echo '{"id":1,"result":{}}';;
                  *'"id":2'*) echo '{"id":2,"result":{"rateLimits":{"primary":{"usedPercent":12,"windowDurationMins":300,"resetsAt":1799999999}}}}';;
                esac; done
                """;
            var ready = await wsl.Sh(distro, "mkdir -p \"$HOME/.claude\" /usr/local/bin && cat > /usr/local/bin/codex && chmod 755 /usr/local/bin/codex", codex.Replace("\r\n", "\n"));
            Assert.Equal((0, ""), (ready!.Code, ready.Err));

            var setup = new WslClaudeSetup(_home, wsl, distro);
            Assert.Equal(ClaudeState.Ready, await setup.State());
            await setup.Connect();
            Assert.Equal(ClaudeState.Connected, await setup.State());
            var settings = (await wsl.Sh(distro, "cat \"$HOME/.claude/settings.json\""))!.Out;
            var shown = await wsl.Sh(distro, (string)JsonNode.Parse(settings)!["statusLine"]!["command"]!, Input);
            Assert.Equal(("5 小时剩 22%  每周剩 61%", ""), (shown!.Out.Trim(), shown.Err));
            Assert.Equal([78.4, 39.0], new ClaudeCollector(_home).Poll().Select(r => r.UsedPercent!.Value));
            await setup.Disconnect();
            Assert.DoesNotContain("statusLine", (await wsl.Sh(distro, "cat \"$HOME/.claude/settings.json\""))!.Out);

            Assert.Equal(distro, (await wsl.Find("codex"))?.Distro);
            Assert.Null(await wsl.Find("no-such-command"));
            var answer = await new CodexCollector(wsl, Path.Combine(_root, ".codex")).Ask();
            Assert.Null(answer.Problem);
            Assert.Equal(12, answer.Readings.Single().UsedPercent);
        }
        finally { Commands.Kill(awake); }
    }

    [Fact]
    public void CodexTakesNewestRecordAcrossSessions()
    {
        void Log(string day, string name, params string[] lines)
        {
            var dir = Directory.CreateDirectory(Path.Combine(_root, ".codex", "sessions", "2026", "12", day)).FullName;
            File.WriteAllText(Path.Combine(dir, name), string.Join('\n', lines) + "\n");
        }
        static string Record(string at, double used) =>
            "{\"timestamp\":\"" + at + "\",\"type\":\"event_msg\",\"payload\":{\"type\":\"token_count\",\"rate_limits\":{\"limit_id\":\"codex\",\"primary\":{\"used_percent\":" + used + ",\"window_minutes\":300,\"resets_at\":1799999999},\"secondary\":null}}}";
        Log("30", "rollout-a.jsonl", Record("2026-12-30T10:00:00Z", 10));
        Log("31", "rollout-b.jsonl", Record("2026-12-31T10:00:00Z", 20), Record("2026-12-31T11:00:00Z", 30), """{"type":"other"}""");
        Log("31", "rollout-c.jsonl", """{"type":"no limits here"}""");
        var collector = new CodexCollector(new Wsl(), Path.Combine(_root, ".codex"));
        // Codex 自己还开着这个文件时也要读得到
        using (new FileStream(Path.Combine(_root, ".codex", "sessions", "2026", "12", "31", "rollout-b.jsonl"), FileMode.Open, FileAccess.Write, FileShare.Read))
        {
            var got = collector.PollLogs().Single();
            Assert.Equal((Provider.Codex, 30.0), (got.Provider, got.UsedPercent));
        }
        Assert.Empty(collector.PollLogs());
    }

    [Fact]
    public void SecretsAreNotStoredAsPlainText()
    {
        var secrets = new Secrets(_home);
        secrets.Set(SecretName.DeepSeek, " sk-abc ");
        Assert.Equal("sk-abc", new Secrets(_home).Get(SecretName.DeepSeek));
        Assert.DoesNotContain("sk-abc", File.ReadAllText(_home.File("deepseek-key.dpapi")));
        Assert.Throws<ArgumentException>(() => secrets.Set(SecretName.DeepSeek, "a\" b"));
        secrets.Set(SecretName.DeepSeek, "");
        Assert.Null(new Secrets(_home).Get(SecretName.DeepSeek));
    }

    [Fact]
    public void ReadsConfigWrittenByTheOtherDesktopApp()
    {
        _home.Write("config.json", """{ "codex": false, "kiro": true, "server": "https://q.example.com", "alerts": true, "look": "DARK", "later": 1 }""");
        Assert.Equal(new Config { Codex = false, Server = "https://q.example.com", Look = Look.Dark }, _home.LoadConfig());
        _home.Write("config.json", "broken");
        Assert.Equal(new Config(), _home.LoadConfig());
    }

    /// <summary>npm 装的命令在 Windows 上是 .cmd，在别处是可执行脚本，这里照样做一个假的。</summary>
    private string FakeCommand(string name, string js)
    {
        var bin = Directory.CreateDirectory(Path.Combine(_root, "bin")).FullName;
        File.WriteAllText(Path.Combine(bin, name + ".js"), js);
        if (OperatingSystem.IsWindows()) File.WriteAllText(Path.Combine(bin, name + ".cmd"), $"@node \"%~dp0{name}.js\" %*\r\n");
        else
        {
            File.WriteAllText(Path.Combine(bin, name), $"#!/bin/sh\nexec node \"$(dirname \"$0\")/{name}.js\" \"$@\"\n");
            File.SetUnixFileMode(Path.Combine(bin, name), UnixFileMode.UserRead | UnixFileMode.UserWrite | UnixFileMode.UserExecute);
        }
        return bin;
    }

    private sealed class FakeServer : HttpMessageHandler
    {
        public readonly List<Reading> Stored = [];
        public readonly List<string> Seen = [];

        protected override async Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken stop)
        {
            lock (Seen) Seen.Add($"{request.RequestUri!.Host} {request.Headers.Authorization?.Parameter}");
            static HttpResponseMessage Ok(string json) => new(HttpStatusCode.OK) { Content = new StringContent(json, Encoding.UTF8, "application/json") };
            if (request.RequestUri!.Host == "openrouter.ai") return Ok("""{"data":{"limit_remaining":12.4}}""");
            if (request.Headers.Authorization?.Parameter != "yl_good") return new(HttpStatusCode.Unauthorized);
            if (request.Method == HttpMethod.Get)
            {
                lock (Stored) return Ok("""[{"provider":"SOMETHING_NEW","window":"WEEK","observedAt":"2027-01-01T00:00:00Z","source":"SAMPLE"}]""");
            }
            var pushed = JsonSerializer.Deserialize<PushRequest>(await request.Content!.ReadAsStringAsync(stop), Parse.Json.Wire)!;
            lock (Stored) Stored.AddRange(pushed.Readings);
            return Ok($$"""{"accepted":{{pushed.Readings.Count}}}""");
        }
    }

    private static async Task Until(Func<bool> done, string what)
    {
        var clock = Stopwatch.StartNew();
        while (!done())
        {
            Assert.True(clock.Elapsed < TimeSpan.FromSeconds(40), $"等不到：{what}");
            await Task.Delay(100);
        }
    }

    /// <summary>从四个来源采集，一路到预测、提醒和推送。</summary>
    [Fact]
    public async Task EngineCollectsForecastsAlertsAndSyncs()
    {
        var reset = DateTimeOffset.UtcNow.AddHours(2).ToUnixTimeSeconds();
        var bin = FakeCommand("codex", """
            require('readline').createInterface({input: process.stdin}).on('line', l => {
              const m = JSON.parse(l);
              if (m.id === 1) console.log(JSON.stringify({id: 1, result: {}}));
              if (m.id === 2) console.log(JSON.stringify({method: 'noise', params: {}}) + '\n' + JSON.stringify({id: 2, result: {rateLimits: {primary: {usedPercent: 12, windowDurationMins: 300, resetsAt: RESET}, secondary: {usedPercent: 36, windowDurationMins: 10080, resetsAt: RESET + 300000}}}}));
            });
            """.Replace("RESET", reset.ToString()));
        FakeCommand("claude", FakeClaude.Replace("LOGIN", "'none'").Replace("VERSION", "2.1.358").Replace("REPORT", ""));
        FakeCommand("kiro-cli", """
            if (process.argv.slice(2).join(' ') !== 'chat --no-interactive /usage --v2') process.exit(3);
            process.stderr.write('\u001b[1m┃ (590.00 of 1,000 covered in plan) ┃\u001b[0m\n');
            """);
        var path = Environment.GetEnvironmentVariable("PATH");
        Environment.SetEnvironmentVariable("PATH", bin + Path.PathSeparator + path);
        var server = new FakeServer();
        var notes = new List<string>();
        using var engine = new Engine(_home, Http.Create(server), (title, text) => { lock (notes) notes.Add($"{title}|{text}"); }, new Wsl(), _setup, new(new Wsl(), Path.Combine(_root, ".codex")));
        try
        {
            Assert.Null(engine.SaveKey(SecretName.OpenRouter, "or-key"));
            engine.Start();
            await Until(() => engine.State.Claude == ClaudeState.Ready, "找到 Claude Code");
            Assert.Null(await engine.ConnectClaude(true));
            Assert.Equal(ClaudeState.Connected, engine.State.Claude);
            // 提醒里要说得出换哪个，所以先等 Codex 的读数到了
            await Until(() => engine.State.Readings.Any(r => r.Provider == Provider.Codex), "Codex 的读数");
            await StatusLine(Shells().Last(), input: """{"rate_limits":{"five_hour":{"used_percentage":96,"resets_at":RESET}}}""".Replace("RESET", reset.ToString()));
            await Until(() => engine.State.Readings.Select(r => r.Provider).Distinct().Count() == 4, "四个来源都有读数，现在是 " + string.Join("、", engine.State.Links));
            Assert.Equal("公网地址要用 https，不然令牌会明文传输", await engine.SaveServer("http://q.example.com", "x"));
            Assert.Equal("令牌不对，或者已经被吊销", await engine.SaveServer("https://q.example.com/", "yl_bad"));
            Assert.Equal("", engine.State.Config.Server);
            Assert.Null(await engine.SaveServer("https://q.example.com/", "yl_good"));
            await Until(() => { lock (server.Stored) return server.Stored.Select(r => r.Provider).Distinct().Count() == 4; }, "推到后端");
            await Until(() => engine.State.Links.GetValueOrDefault(Engine.Server)?.OkAt is not null, "同步成功");
        }
        finally { Environment.SetEnvironmentVariable("PATH", path); }

        lock (notes) Assert.Single(notes, n => n.StartsWith("Claude Code 的 5 小时额度只剩 4%|") && n.Contains("可以先换 Codex。"));
        Assert.DoesNotContain(server.Seen, s => s == "openrouter.ai yl_good" || s == "q.example.com or-key");
        Assert.Equal(engine.State.Readings.Count, new Engine(_home, Http.Create(server), (_, _) => { }).State.Readings.Count);
        Assert.Equal("https://q.example.com", _home.LoadConfig().Server);
    }
}
