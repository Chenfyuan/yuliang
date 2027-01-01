using System.Diagnostics;
using System.Net;
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;
using static Yuanque.Tests.Samples;
using Yuanque.Forecasts;
using Yuanque.Host;
using Yuanque.Net;

namespace Yuanque.Tests;

public sealed class HostTests : IDisposable
{
    private const string Input = """{"session_id":"s","cwd":"/a b","rate_limits":{"five_hour":{"used_percentage":78.4,"resets_at":1799999999},"seven_day":{"used_percentage":39,"resets_at":1800000000}}}""";
    private static readonly bool Windows = OperatingSystem.IsWindows();

    private readonly string _root = Directory.CreateTempSubdirectory("yuanque test 空格").FullName;
    private readonly Home _home;
    private readonly string _claude;
    private readonly string _settings;
    private readonly LocalClaudeSetup _setup;

    public HostTests()
    {
        _home = new(Path.Combine(_root, ".yuanque"));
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

    /// <summary>没数据的账户要说明原因，没装的工具不占地方，没添加的不出现，藏起来的只在概览里不出现。</summary>
    [Fact]
    public void AccountsSayWhatIsMissing()
    {
        var config = new Config().Settled();
        var (claude, codexId) = (config.First(Provider.ClaudeCode)!.Id, config.First(Provider.Codex)!.Id);
        var codex = Of(Provider.Codex, WindowKind.FiveHour, 0, default, Hours(5)) with { Account = codexId };
        var start = new AppState(config) { Readings = [codex] };
        static List<Account> List(AppState s, TimeSpan later = default) => Accounts.Of(s, Now + later);
        static AppState With(AppState s, string id, Link value) => s with { Links = s.Links.SetItem(id, value) };
        Assert.Equal([Provider.Codex], List(start).Select(s => s.Provider));
        Assert.Equal([Provider.Codex], List(With(start, claude, new("没找到官方的终端版", Why: Trouble.NotInstalled, Fix: Fix.InstallClaude))).Select(s => s.Provider));

        var login = Fix.Login(Provider.ClaudeCode, new("C:\\x\\claude.exe"));
        Assert.Equal(("Claude Code 还没登录。", login), List(With(start, claude, new("Claude Code 还没登录", Fix: login))).Select(s => (s.Note, s.Fix)).First());
        Assert.Equal("& \"C:\\x\\claude.exe\" auth login", login.Command);

        // 有新读数时不提旧毛病，读数旧了才算读不到；只是没有命令、还有日志可看的不算
        var broken = With(start, codexId, new("codex 没有回应", Why: Trouble.Failed));
        Assert.False(List(broken).Single().Unreadable);
        Assert.True(List(broken, Hours(1)).Single().Unreadable);
        Assert.False(List(With(start, codexId, new("没找到 codex 命令，只读会话日志", Partial: true)), Hours(1)).Single().Unreadable);
        // 切到别的供应商一问就知道，不用等
        Assert.True(List(With(start, codexId, new("正在用其他供应商", Why: Trouble.OtherProvider))).Single().Unreadable);

        var hidden = start with { Config = start.Config.Show(Provider.Codex, false) };
        Assert.Equal((1, 0), (List(hidden).Count, hidden.Overview(Now).Tools.Count));
        Assert.Empty(hidden.Config.Show(Provider.Codex, true).Hidden);
        Assert.Empty(List(start with { Config = new Config { Codex = false }.Settled() }));
        Assert.All(Accounts.Of(Sample.State(Now, new()), Now), a => Assert.True(a.HasData));
    }

    /// <summary>一个工具两个账户各算各的；别的电脑上同名的合在一起，名字不同的分开列。</summary>
    [Fact]
    public void AccountsOfOneToolStayApart()
    {
        var config = new Config().Settled();
        config = config with { Accounts = [.. config.Accounts, Tracked.New(Provider.ClaudeCode, "公司")] };
        var (own, work) = (config.Accounts[0], config.Accounts[1]);
        Assert.Equal(("", "公司"), (own.Name, work.Name));
        Reading Used(string id, double used, double ago) => Of(Provider.ClaudeCode, WindowKind.FiveHour, used, Min(ago), Hours(2)) with { Account = id };
        var state = new AppState(config)
        {
            Readings = [Used(own.Id, 100, 1), Used(work.Id, 20, 30), Used("m1", 20, 2), Used("m2", 5, 3)],
            Distant = [new("m1", work.Who, "公司的 Mac", Trouble: Trouble.SignedOut), new("m2", new(Provider.ClaudeCode, "副业"), "公司的 Mac")],
        };
        var all = Accounts.Of(state, Now);
        Assert.Equal(["Claude Code", "Claude Code · 公司", "Claude Code · 副业"], all.Select(a => a.Who.Full));
        Assert.Equal([0.0, 80, 95], all.Select(a => a.Tool!.Windows.Single().LeftPercent!.Value));
        Assert.Equal((work, null), (all[1].Here, all[2].Here));
        var h = Headline.Of(state.Overview(Now), Now, Singapore);
        Assert.Equal(("Claude Code 用完了，还要等 2 小时", "16:20 重置。现在先用 Claude Code · 副业。"), (h.Title, h.Detail));

        // 这台电脑上读得到，就不提别的电脑上读不到；两边都读不到才说
        var old = state with { Readings = [Used(work.Id, 10, 60)] };
        Assert.False(Accounts.Of(old, Now).Single().Unreadable);
        var lost = Accounts.Of(old with { Links = old.Links.SetItem(work.Id, new("Claude Code · 公司 还没登录", Why: Trouble.SignedOut)) }, Now).Single();
        Assert.True(lost.Unreadable);
        Assert.Equal("Claude Code · 副业 要在“公司的 Mac”上重新登录", Accounts.Say(Trouble.SignedOut, state.Distant[1].Who, "公司的 Mac"));
    }

    [Fact]
    public void NamesMustTellAccountsApart()
    {
        var config = new Config().Settled();
        config = config with { Accounts = [.. config.Accounts, Tracked.New(Provider.ClaudeCode, "公司")] };
        var (own, work) = (config.Accounts[0], config.Accounts[1]);
        Assert.Null(config.ProblemWith("自己的", Provider.ClaudeCode));
        Assert.Null(config.ProblemWith("公司", Provider.Codex));
        Assert.Equal("已经有一个“公司”了", config.ProblemWith(" 公司 ", Provider.ClaudeCode));
        Assert.Null(config.ProblemWith("公司", Provider.ClaudeCode, work.Id));
        Assert.Equal("最多 12 个字", config.ProblemWith("一二三四五六七八九十十一二", Provider.ClaudeCode));
        // 第一个可以没有名字，别的不行
        Assert.Null(config.ProblemWith("", Provider.ClaudeCode, own.Id));
        Assert.NotNull(config.ProblemWith("", Provider.ClaudeCode, work.Id));
        Assert.NotNull(config.ProblemWith("", Provider.ClaudeCode));

        config = config.Show(work.Who, false).Mute(own.Who, true).Rename(work.Id, "工作").Rename(own.Id, "自己的");
        Assert.Equal(["CLAUDE_CODE/工作", "CLAUDE_CODE/自己的"], config.Hidden.Concat(config.Muted).Select(w => w.ToString()));
        Assert.Equal([own.Id, work.Id], config.Accounts.Take(2).Select(a => a.Id));
        _home.SaveConfig(config);
        Assert.Equal(config.Accounts, _home.LoadConfig().Accounts);
        Assert.Equal(new Who(Provider.ClaudeCode, "a/b"), Who.Parse("CLAUDE_CODE/a/b"));
        Assert.Null(Who.Parse("SOMETHING_NEW"));
    }

    /// <summary>2.0 的设置和数据要接得上：添加了哪些、藏起来的、Key、历史一样不少。</summary>
    [Fact]
    public void TakesOverFromTwoPointZero()
    {
        _home.Write("config.json", """{"claude":true,"codex":false,"kiro":true,"openRouter":true,"deepSeek":true,"hidden":["KIRO","SOMETHING_NEW"],"muted":["CLAUDE_CODE"],"server":"","alerts":true,"back":true,"look":"DARK"}""");
        new Secrets(_home).Set("deepseek-key", "sk-abc");
        _home.Append("history.jsonl", """{"provider":"CLAUDE_CODE","window":"FIVE_HOUR","observedAt":"2027-01-15T06:20:00.123Z","source":"CLAUDE_STATUS_LINE","usedPercent":41.5,"resetsAt":"2027-01-15T07:46:00Z"}""" + "\n");
        _home.Append("history.jsonl", """{"provider":"CODEX","window":"WEEK","observedAt":"2027-01-15T06:20:00Z","source":"CODEX_LOG","usedPercent":5}""" + "\n");
        _home.Append("ran-out.jsonl", """{"provider":"CLAUDE_CODE","window":"FIVE_HOUR","at":"2027-01-10T06:20:00Z"}""" + "\n");
        _home.Write("alerts.json", """{"entries":[{"provider":"CLAUDE_CODE","window":"FIVE_HOUR","level":80,"resetsAt":"2027-01-15T07:46:00Z"}]}""");
        using var engine = new Engine(_home, Http.Create(), (_, _) => { }, new Wsl(), _setup);
        var config = engine.State.Config;
        Assert.Equal([Provider.ClaudeCode, Provider.Grok, Provider.Copilot, Provider.Kiro, Provider.DeepSeek], config.Accounts.Select(a => a.Provider));
        Assert.Equal((new Who(Provider.Kiro), new Who(Provider.ClaudeCode), Look.Dark), (config.Hidden.Single(), config.Muted.Single(), config.Look));
        var id = config.First(Provider.ClaudeCode)!.Id;
        Assert.Equal([id], engine.State.Readings.Select(r => r.Account));
        Assert.Equal([id], engine.State.RanOut.Select(r => r.Account));
        Assert.Equal("sk-abc", engine.Secrets.Get(Secrets.KeyOf(config.First(Provider.DeepSeek)!.Id)));

        // 再打开一次，编号还是那些；移除过的不会自己回来
        engine.Configure(c => c with { Accounts = [.. c.Accounts.Where(a => a.Provider != Provider.Grok)] });
        using var again = new Engine(_home, Http.Create(), (_, _) => { }, new Wsl(), _setup);
        Assert.Equal(engine.State.Config.Accounts, again.State.Config.Accounts);
        Assert.DoesNotContain("\"codex\":", _home.Read("config.json"));
    }

    /// <summary>用过“余量”的人继续用原来的文件夹，没用过的用新名字。</summary>
    [Fact]
    public void KeepsTheOldDataFolder()
    {
        var user = Directory.CreateDirectory(Path.Combine(_root, "user")).FullName;
        Assert.EndsWith(".yuanque", Home.Choose(user));
        Directory.CreateDirectory(Path.Combine(user, ".yuliang"));
        Assert.EndsWith(".yuanque", Home.Choose(user));
        File.WriteAllText(Path.Combine(user, ".yuliang", "history.jsonl"), "");
        Assert.EndsWith(".yuliang", Home.Choose(user));
        Directory.CreateDirectory(Path.Combine(user, ".yuanque"));
        Assert.EndsWith(".yuanque", Home.Choose(user));
    }

    [Fact]
    public async Task NoticesAnotherProvider()
    {
        async Task<bool> With(string settings) { File.WriteAllText(_settings, settings); return await _setup.UsesAnotherProvider(); }
        Assert.False(await With("""{"env":{"FOO":"1","ANTHROPIC_BASE_URL":""}}"""));
        Assert.True(await With("""{"env":{"ANTHROPIC_BASE_URL":"https://example.com"}}"""));
        Assert.True(await With("""{"apiKeyHelper":"x"}"""));
        Assert.False(await With("broken"));
    }

    /// <summary>同一条消息写了几行、续接的会话又抄了一遍，都只算一次；别家的模型不算；日志变长后接着读。</summary>
    [Fact]
    public async Task CountsTokensFromSessionLogs()
    {
        var now = DateTimeOffset.UtcNow;
        string At(double hoursAgo) => now.AddHours(-hoursAgo).UtcDateTime.ToString("O");
        string Claude(string id, int output, double ago, string model = "claude-opus-5") =>
            $$$"""{"type":"assistant","timestamp":"{{{At(ago)}}}","message":{"id":"{{{id}}}","model":"{{{model}}}","usage":{"input_tokens":10,"cache_creation_input_tokens":100,"cache_read_input_tokens":99999,"output_tokens":{{{output}}} } } }""";
        string Codex(int input, int cached, int output, double ago) =>
            $$$"""{"timestamp":"{{{At(ago)}}}","type":"event_msg","payload":{"type":"token_count","info":{"total_token_usage":{"input_tokens":{{{input}}},"cached_input_tokens":{{{cached}}},"output_tokens":{{{output}}} } } } }""";
        var project = Directory.CreateDirectory(Path.Combine(_claude, "projects", "p", "s", "subagents")).FullName;
        var log = Path.Combine(_claude, "projects", "p", "a.jsonl");
        File.WriteAllLines(log, ["""{"type":"user","message":{"content":"output_tokens"}}""", Claude("m1", 5, 3), Claude("m1", 90, 3), Claude("m2", 40, 2, "glm-5"), "broken \"output_tokens\""]);
        File.WriteAllLines(Path.Combine(project, "b.jsonl"), [Claude("m1", 90, 3), Claude("m3", 0, 2)]);
        var codex = Directory.CreateDirectory(Path.Combine(_root, ".codex", "sessions", "2027", "01", "01")).FullName;
        File.WriteAllLines(Path.Combine(codex, "r.jsonl"), [Codex(1000, 800, 50, 2), Codex(1000, 800, 50, 1.9), Codex(3000, 2500, 80, 1)]);

        var usage = new UsageLog(_claude, Path.Combine(_root, ".codex"));
        // 另外登录的账户只数自己目录里的
        var room = Directory.CreateDirectory(Path.Combine(_root, "room", "projects", "p")).FullName;
        File.WriteAllLines(Path.Combine(room, "w.jsonl"), [Claude("w1", 7, 1)]);
        Tracked[] accounts = [Tracked.New(Provider.ClaudeCode), Tracked.New(Provider.ClaudeCode, "公司") with { Dir = Path.Combine(_root, "room") }, Tracked.New(Provider.Codex), Tracked.New(Provider.Kiro)];
        Assert.Equal(117, (await usage.Read(now, accounts)).Single(s => s.Who.Name == "公司").Tokens);
        accounts = [accounts[0], accounts[2]];
        static (long, long) Sum(List<Spend> s) => (s.Where(x => x.Who.Provider == Provider.ClaudeCode).Sum(x => x.Tokens), s.Where(x => x.Who.Provider == Provider.Codex).Sum(x => x.Tokens));
        Assert.Equal((200 + 110, 580), Sum(await usage.Read(now, accounts)));
        // 写到一半的行等写完再算
        File.AppendAllText(log, Claude("m4", 1, 1)[..40]);
        Assert.Equal((310, 580), Sum(await usage.Read(now, accounts)));
        File.AppendAllText(log, Claude("m4", 1, 1)[40..] + "\n");
        Assert.Equal((310 + 111, 580), Sum(await usage.Read(now, accounts)));
        Assert.Empty(await new UsageLog(Path.Combine(_root, "没有"), Path.Combine(_root, "也没有")).Read(now, accounts));
    }

    [Fact]
    public void UsageReportAddsUpByDayAndHour()
    {
        Spend S(Provider p, double hoursAgo, long tokens) => new(p, Now - Hours(hoursAgo), tokens);
        // Now 是新加坡 1 月 15 日（周五）14:20
        List<Spend> spends = [S(Provider.ClaudeCode, 1, 400), S(Provider.Codex, 2, 100), S(Provider.ClaudeCode, 24, 300), S(Provider.ClaudeCode, 24 * 8, 200), S(Provider.ClaudeCode, 12, 200)];
        var week = UsageReport.Of(spends, UsageRange.Week, Now, Singapore);
        Assert.Equal(["周六", "周日", "周一", "周二", "周三", "周四", "今天"], week.Bars.Select(b => b.Label));
        Assert.Equal([Provider.ClaudeCode, Provider.Codex], week.Accounts.Select(w => w.Provider));
        Assert.Equal((1000, 142), (week.Total, week.DailyAverage));
        Assert.Equal([600, 100], week.Bars[^1].Parts);
        Assert.Equal((12, "八成"), (week.Busiest!.Value.From, UsageReport.Tenths(week.Busiest.Value.Share)));
        Assert.Equal(1200, UsageReport.Of(spends, UsageRange.Month, Now, Singapore).Total);
        var today = UsageReport.Of(spends, UsageRange.Today, Now, Singapore);
        Assert.Equal((24, 700L, "13:00 到 14:00"), (today.Bars.Count, today.Total, today.Bars[13].Title));
        Assert.Null(UsageReport.Of([], UsageRange.Week, Now, Singapore).Busiest);
        Assert.Equal(7, UsageReport.Of(Sample.Usage(Now), UsageRange.Week, Now, Singapore).Bars.Count(b => b.Total > 0));
    }

    [Fact]
    public void CountsEachTimeItRanOutOnce()
    {
        var used = new[] { Of(Provider.ClaudeCode, WindowKind.FiveHour, 100, Min(30), Hours(1)), Of(Provider.ClaudeCode, WindowKind.FiveHour, 100, Min(20), Hours(1)), Of(Provider.ClaudeCode, WindowKind.FiveHour, 99, Hours(5), -Hours(4)), Of(Provider.ClaudeCode, WindowKind.FiveHour, 100, Hours(7), -Hours(4)) };
        Assert.Equal(2, RanOut.Join(RanOut.In(used)).Count);
        _home.Write(RanOut.File, "broken\n" + JsonSerializer.Serialize(RanOut.In(used).First(), Parse.Json.Wire) + "\n");
        Assert.Single(RanOut.Load(_home));
    }

    /// <summary>照官方文档里的格式回答 /usage。没登录时的回答是从真的程序里抄来的。</summary>
    private const string FakeClaude = """
        const args = process.argv.slice(2).join(' ');
        if (args === 'auth status') { console.log(JSON.stringify({loggedIn: LOGIN !== 'none', authMethod: LOGIN})); process.exit(LOGIN === 'none' ? 1 : 0); }
        if (args !== '-p /usage --output-format stream-json --verbose --safe-mode --no-session-persistence --setting-sources local') process.exit(3);
        if (process.env.ANTHROPIC_API_KEY || process.env.ANTHROPIC_BASE_URL) process.exit(4);
        console.log(JSON.stringify({type: 'system', subtype: 'init', claude_code_version: 'VERSION'}));
        console.log(JSON.stringify({type: 'assistant', message: {content: [{type: 'text', text: 'Estimated cost: $0.0000'}]}, REPORT}));
        console.log(JSON.stringify({type: 'result', subtype: 'success', num_turns: 0}));
        """;

    [Theory]
    [InlineData("claude.ai", "2.1.358", "usage_report: {rate_limits: {limits: [{kind: 'session', group: 'session', percent: 39, resets_at: '2099-01-01T10:00:00Z'}, {kind: 'weekly_all', group: 'weekly', percent: 12.5, resets_at: null}, {kind: 'weekly_scoped', group: 'weekly', percent: 90, resets_at: null}]}}", null, null)]
    [InlineData("claude.ai", "2.1.358", "usage_report: {rate_limits: null}", "Claude Code 暂时查不到套餐用量，过几分钟会再试", null)]
    [InlineData("none", "2.1.358", "", "Claude Code 还没登录", "登录")]
    [InlineData("api_key", "2.1.358", "", "Claude Code 正在用其他供应商", "登录")]
    [InlineData("claude.ai", "2.1.200", "", "Claude Code 的版本太旧", "更新")]
    public async Task AsksClaudeCodeForPlanUsage(string login, string version, string report, string? problem, string? button)
    {
        var bin = FakeCommand("claude", FakeClaude.Replace("LOGIN", $"'{login}'").Replace("VERSION", version).Replace("REPORT", report));
        var path = Environment.GetEnvironmentVariable("PATH");
        Environment.SetEnvironmentVariable("PATH", bin + Path.PathSeparator + path);
        // CC Switch 之类设的别家地址，问订阅额度时不带上
        Environment.SetEnvironmentVariable("ANTHROPIC_BASE_URL", "https://example.com");
        try
        {
            var got = await new ClaudeCli(new Wsl(), _home).Ask(Tracked.New(Provider.ClaudeCode));
            Assert.Equal(login == "api_key", got.Why == Trouble.OtherProvider);
            Assert.Equal((problem, button), (got.Problem, got.Fix?.Button));
            if (problem is null) Assert.Equal([(WindowKind.FiveHour, 39.0, true), (WindowKind.Week, 12.5, false)], got.Readings.Select(r => (r.Window, r.UsedPercent!.Value, r.ResetsAt is not null)));
        }
        finally { Environment.SetEnvironmentVariable("PATH", path); Environment.SetEnvironmentVariable("ANTHROPIC_BASE_URL", null); }
    }

    /// <summary>隔开用户设置问不出来时，照平时的样子再问一次。</summary>
    [Fact]
    public async Task AsksAgainWithTheUsersSettings()
    {
        const string report = "usage_report: {rate_limits: {limits: [{kind: 'session', group: 'session', percent: 39, resets_at: '2099-01-01T10:00:00Z'}]}}";
        var bin = FakeCommand("claude", "if (process.argv.includes('--setting-sources')) process.exit(1);\n" + FakeClaude.Replace(" --setting-sources local", "").Replace("LOGIN", "'claude.ai'").Replace("VERSION", "2.1.358").Replace("REPORT", report));
        var path = Environment.GetEnvironmentVariable("PATH");
        Environment.SetEnvironmentVariable("PATH", bin + Path.PathSeparator + path);
        try { Assert.Equal(39, Assert.Single((await new ClaudeCli(new Wsl(), _home).Ask(Tracked.New(Provider.ClaudeCode))).Readings).UsedPercent); }
        finally { Environment.SetEnvironmentVariable("PATH", path); }
    }

    /// <summary>拿真的官方程序试：没登录时要认得出来。只在设了环境变量时跑，用单独的空目录，不碰谁的登录。</summary>
    [Fact]
    public async Task WorksWithTheRealClaudeCode()
    {
        if (Environment.GetEnvironmentVariable("YUANQUE_TEST_CLAUDE") is null) return;
        var got = await new ClaudeCli(new Wsl(), _home).Ask(Tracked.New(Provider.ClaudeCode));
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
            var info = new Launch("/bin/sh", "-c", "wslpath() { printf %s \"$2\"; }; " + script, "yuanque").With(args);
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

    /// <summary>在真的 WSL 里走一遍。要先装好一个发行版，把名字放进 YUANQUE_TEST_WSL。</summary>
    [Fact]
    public async Task WorksWithRealWsl()
    {
        if (Environment.GetEnvironmentVariable("YUANQUE_TEST_WSL") is not { Length: > 0 } distro) return;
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
            var answer = await new CodexCollector(wsl, Path.Combine(_root, ".codex")).Ask(Tracked.New(Provider.Codex));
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
        secrets.Set("key-a", " sk-abc ");
        Assert.Equal("sk-abc", new Secrets(_home).Get("key-a"));
        Assert.DoesNotContain("sk-abc", File.ReadAllText(_home.File("key-a.dpapi")));
        Assert.Throws<ArgumentException>(() => secrets.Set("key-a", "a\" b"));
        secrets.Set("key-a", "");
        Assert.Null(new Secrets(_home).Get("key-a"));
    }

    [Fact]
    public void ReadsConfigWrittenByTheOtherDesktopApp()
    {
        _home.Write("config.json", """{ "codex": false, "kiro": true, "server": "https://q.example.com", "alerts": true, "look": "DARK", "later": 1 }""");
        var config = _home.LoadConfig();
        Assert.Equal((false, true, "https://q.example.com", Look.Dark), (config.Codex, config.Kiro, config.Server, config.Look));
        _home.Write("config.json", "broken");
        Assert.Empty(_home.LoadConfig().Accounts);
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

    /// <summary>假的后端：记下推来的，回一份别的电脑上的。</summary>
    private sealed class FakeServer : HttpMessageHandler
    {
        public readonly Dictionary<string, Distant> Accounts = [];
        public readonly List<Reading> Stored = [];
        public readonly List<string> Seen = [];
        public string Others = "\"accounts\":[],\"readings\":[]";

        protected override async Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken stop)
        {
            lock (Seen) Seen.Add($"{request.RequestUri!.Host} {request.Headers.Authorization?.Parameter}");
            static HttpResponseMessage Ok(string json) => new(HttpStatusCode.OK) { Content = new StringContent(json, Encoding.UTF8, "application/json") };
            if (request.RequestUri!.Host == "openrouter.ai") return Ok("""{"data":{"limit_remaining":12.4}}""");
            if (request.RequestUri.Host == "api.moonshot.ai") return new(HttpStatusCode.Unauthorized);
            if (request.RequestUri.AbsolutePath == "/v2/pair/claim")
                return (await request.Content!.ReadAsStringAsync(stop)).Contains("\"code\":\"K7QMR2XW9D\"") ? Ok("""{"token":"yl_good","for":"computer"}""") : new(HttpStatusCode.Gone);
            if (request.Headers.Authorization?.Parameter != "yl_good") return new(HttpStatusCode.Unauthorized);
            if (request.Method == HttpMethod.Get) return Ok("{\"name\":\"q\",\"os\":\"server\",\"cursor\":\"c1\"," + Others + "}");
            var text = await request.Content!.ReadAsStringAsync(stop);
            Assert.DoesNotContain("or-key", text);
            Assert.DoesNotContain(text.Split("\"readings\"")[1], "provider");
            // 推来的格式和拿回去的一样，少了游标
            var pushed = Wire.Read("{\"cursor\":\"\"," + text[1..])!;
            lock (Stored)
            {
                Accounts.Clear();
                foreach (var a in pushed.Accounts) Accounts[a.Id] = a;
                Stored.AddRange(pushed.Readings);
            }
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
            Assert.Null(engine.SaveKey(Provider.OpenRouter, "or-key", true));
            engine.Start();
            await Until(() => engine.State.Claude == ClaudeState.Ready, "找到 Claude Code");
            Assert.Null(await engine.ConnectClaude(true));
            Assert.Equal(ClaudeState.Connected, engine.State.Claude);
            // 提醒里要说得出换哪个，所以先等 Codex 的读数到了
            await Until(() => engine.State.Readings.Any(r => r.Provider == Provider.Codex), "Codex 的读数");
            await StatusLine(Shells().Last(), input: """{"rate_limits":{"five_hour":{"used_percentage":96,"resets_at":RESET}}}""".Replace("RESET", reset.ToString()));
            await Until(() => engine.State.Readings.Select(r => r.Provider).Distinct().Count() == 4, "四个来源都有读数，现在是 " + string.Join("、", engine.State.Links));
            Assert.StartsWith("外网的地址要用 https", await engine.SaveServer("http://q.example.com", "x"));
            Assert.Equal("还没填配对码", await engine.SaveServer("https://q.example.com/", " "));
            Assert.StartsWith("配对码不对", await engine.SaveServer("https://q.example.com/", "WRONG"));
            Assert.Equal("", engine.State.Config.Server);
            Assert.Null(await engine.SaveServer("https://q.example.com/", "k7qmr-2xw9d"));
            await Until(() => { lock (server.Stored) return server.Stored.Select(r => r.Provider).Distinct().Count() == 4; }, "推到后端");
            await Until(() => engine.State.Links.GetValueOrDefault(Engine.Server)?.OkAt is not null, "同步成功");
        }
        finally { Environment.SetEnvironmentVariable("PATH", path); }

        lock (notes) Assert.Single(notes, n => n.StartsWith("Claude Code 只剩 4% 了|") && n.Contains("可以先换 Codex。"));
        Assert.DoesNotContain(server.Seen, s => s == "openrouter.ai yl_good" || s == "q.example.com or-key");
        Assert.Equal(engine.State.Readings.Count, new Engine(_home, Http.Create(server), (_, _) => { }).State.Readings.Count);
        Assert.Equal("https://q.example.com", _home.LoadConfig().Server);
    }
}
