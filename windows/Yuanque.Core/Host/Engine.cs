using System.Collections.Immutable;
using System.Text.Json;
using System.Threading.Channels;
using Yuanque.Forecasts;
using Yuanque.Model;
using Yuanque.Net;
using Yuanque.Parse;

namespace Yuanque.Host;

/// <summary>一个账户（或后端）问得怎么样。Problem 为空就是正常。</summary>
/// <param name="AskedAt">上次问是什么时候。</param>
/// <param name="Misses">连着几次没问到，越多问得越稀。</param>
public sealed record Link(string? Problem = null, DateTimeOffset? OkAt = null, Trouble? Why = null, Fix? Fix = null, bool Partial = false, string? Plan = null, DateTimeOffset? AskedAt = null, int Misses = 0)
{
    /// <summary>这台电脑上没装，不算出错。</summary>
    public bool Missing => Why == Trouble.NotInstalled;

    /// <summary>被切到了别的供应商，问不到订阅的额度。</summary>
    public bool Switched => Why == Trouble.OtherProvider;
}

/// <summary>正在登录的另一个账户。登录成了才算添加。</summary>
public sealed record Joining(Tracked Account, Fix Fix, DateTimeOffset Until);

public sealed record AppState(Config Config)
{
    public IReadOnlyList<Reading> Readings { get; init; } = [];
    /// <summary>还没找过时是 null。</summary>
    public ClaudeState? Claude { get; init; }
    public StatusLine StatusLine { get; init; }
    /// <summary>WSL 发行版里的 Claude Code，只列找得到的。</summary>
    public ImmutableSortedDictionary<string, ClaudeState> WslClaude { get; init; } = ImmutableSortedDictionary<string, ClaudeState>.Empty;
    /// <summary>装了但没在运行的发行版，没法去看里面有什么。</summary>
    public IReadOnlyList<string> SleepingWsl { get; init; } = [];
    public ImmutableDictionary<string, Link> Links { get; init; } = ImmutableDictionary<string, Link>.Empty;
    /// <summary>Claude Code 的设置里填了别家的地址或 Key。额度照样问得到，但要说清楚现在用的不是它。</summary>
    public bool ElsewhereClaude { get; init; }
    public IReadOnlyList<RanOut> RanOut { get; init; } = [];
    /// <summary>从后端同步来的、别的电脑上的账户。</summary>
    public IReadOnlyList<Distant> Distant { get; init; } = [];
    public Joining? Joining { get; init; }

    /// <summary>所有账户：这台电脑上的，加上别的电脑上的。几台电脑上同名的是同一个。</summary>
    public IReadOnlyList<Who> Everyone => [.. Config.Accounts.Select(a => a.Who).Concat(Distant.Select(d => d.Who)).Distinct().OrderBy(w => w.Provider)];

    /// <summary>概览和托盘面板看的，藏起来的不在里面。</summary>
    public Overview Overview(DateTimeOffset now) => Forecasts.Overview.From(Parties(Everyone.Where(Config.Shows), now), now);

    public Overview Everything(DateTimeOffset now) => Forecasts.Overview.From(Parties(Everyone, now), now);

    private IEnumerable<Party> Parties(IEnumerable<Who> everyone, DateTimeOffset now)
    {
        var byId = Readings.ToLookup(r => r.Account);
        return everyone.Select(who =>
        {
            var readings = Merge([.. IdsOf(who).Select(id => byId[id])]);
            return new Party(who, readings, Accounts.IsUnreadable(this, who, readings.Count == 0 ? null : readings.Max(r => r.ObservedAt), now));
        });
    }

    private IEnumerable<string> IdsOf(Who who) => Config.Accounts.Where(a => a.Who == who).Select(a => a.Id).Concat(Distant.Where(d => d.Who == who).Select(d => d.Id)).Distinct();

    /// <summary>某个账户的全部读数，几台电脑上的合在一起。</summary>
    public IReadOnlyList<Reading> Of(Who who) => Merge([.. IdsOf(who).Select(id => Readings.Where(r => r.Account == id))]);

    private static IReadOnlyList<Reading> Merge(IReadOnlyList<IEnumerable<Reading>> parts) =>
        parts.Count == 1 ? [.. parts[0]] : new History(parts.SelectMany(p => p).Select(r => r with { Account = null })).All;

    /// <summary>账户的编号对应哪个账户，已经移除的是 null。</summary>
    public Who? WhoIs(string? id) => Config.Accounts.FirstOrDefault(a => a.Id == id)?.Who ?? Distant.FirstOrDefault(d => d.Id == id)?.Who;
}

/// <summary>定时采集、存盘、同步和提醒。界面只看 <see cref="State"/>，变了会发 <see cref="Changed"/>。</summary>
public sealed class Engine : IDisposable
{
    public const string Server = "server";
    private const string Claude = "claude", Codex = "codex", Others = "others", Keys = "keys", Nearby = "nearby", SyncFile = "sync.json";

    private readonly Home _home;
    private readonly HttpClient _http;
    private readonly Action<string, string> _notify;
    private readonly Wsl _wsl;
    private readonly LocalClaudeSetup _claudeSetup;
    private readonly ClaudeCollector _claude;
    private readonly ClaudeCli _cli;
    private readonly CodexCollector _codex;
    private readonly Dictionary<string, CodexCollector> _codexRooms = [];
    private readonly KiroCollector _kiro;
    private readonly GrokCollector _grok;
    private readonly CopilotCollector _copilot;
    private readonly KeyedApi _keyed;
    private readonly Rooms _rooms;
    private readonly History _history;
    private readonly List<Reading> _outbox = [];
    private readonly CancellationTokenSource _stop = new();
    private readonly Dictionary<string, Channel<bool>> _wakes = [];
    private readonly Lock _gate = new();
    private readonly HashSet<string> _renewed = [];
    private readonly HashSet<string> _forced = [];
    private readonly UsageLog _usage;
    private readonly List<RanOut> _ranOut;
    private readonly Dictionary<(string Account, DateTimeOffset Hour), long> _sentUsage = [];
    private readonly Endpoint _endpoint;
    private Share _share = new();
    private Invite? _invite;
    private AlertMemory _alerts;
    private AppState _state;
    private Synced _synced;
    private string _sentAccounts = "";
    private DateTimeOffset _expectUntil, _usageAt;

    /// <summary>上次同步到哪里，和从别的电脑拿来的那些。它们的读数和自己的存在一起。</summary>
    private sealed record Synced(string? Cursor = null, IReadOnlyList<Distant>? Accounts = null, IReadOnlyList<HourUse>? Usage = null);

    public Engine(Home home, HttpClient http, Action<string, string> notify, Wsl? wsl = null, LocalClaudeSetup? claudeSetup = null, CodexCollector? codex = null, UsageLog? usage = null)
    {
        (_home, _http, _notify, _wsl) = (home, http, notify, wsl ?? new Wsl());
        Secrets = new(home);
        Phones = new(home);
        Phones.Changed += () => Changed?.Invoke();
        _endpoint = new(Serve);
        _claudeSetup = claudeSetup ?? new(home);
        _claude = new(home);
        _cli = new(_wsl, home);
        _codex = codex ?? new(_wsl);
        _kiro = new(_wsl);
        _grok = new(_wsl);
        _copilot = new(_wsl);
        _keyed = new(http);
        _rooms = new(home, _wsl);

        var saved = home.LoadConfig();
        var config = saved.Settled(Secrets.OldKeys(home));
        foreach (var account in config.Accounts.Where(a => a.Provider is Provider.OpenRouter or Provider.DeepSeek)) Secrets.MoveOldKey(home, account);
        if (!config.Accounts.SequenceEqual(saved.Accounts) || !config.Offered.SequenceEqual(saved.Offered)) home.SaveConfig(config);
        _synced = Load<Synced>(SyncFile) ?? new();

        // 2.0 存下的没有账户编号，都算平时用的那个。已经不跟踪的丢掉
        string? IdOf(string? id, Provider provider) => id ?? config.First(provider)?.Id;
        var known = config.Accounts.Select(a => a.Id).Concat((_synced.Accounts ?? []).Select(d => d.Id)).ToHashSet();
        _history = new((home.Read("history.jsonl") ?? "").Split('\n').Where(l => l.Length > 1).Select(Json.ReadingOf).OfType<Reading>()
            .Select(r => r with { Account = IdOf(r.Account, r.Provider) }).Where(r => r.Account is { } id && known.Contains(id)));
        _alerts = Load<AlertMemory>("alerts.json") is { Entries: not null } memory ? memory : AlertMemory.None;
        _usage = usage ?? new();
        _ranOut = Host.RanOut.Join([.. Host.RanOut.Load(home).Select(r => r with { Account = IdOf(r.Account, r.Provider) }).Where(r => r.Account is { } id && known.Contains(id)), .. Host.RanOut.In(_history.All)]);
        _state = new(config) { Readings = _history.All, RanOut = [.. _ranOut], Distant = _synced.Accounts ?? [] };
    }

    /// <summary>从会话日志里数最近 31 天的用量。第一次要几秒。</summary>
    public async Task<List<Spend>> Usage(CancellationToken stop = default)
    {
        var here = await _usage.Read(DateTimeOffset.UtcNow, State.Config.Accounts, stop);
        // 别的电脑上的加进来，同一个账户在几台电脑上用的要合计
        var there = (_synced.Usage ?? []).Select(u => State.WhoIs(u.Account) is { } who ? new Spend(who, u.Hour, u.Tokens) : default).Where(s => s.Tokens > 0);
        return [.. here, .. there];
    }

    public Secrets Secrets { get; }

    public Phones Phones { get; }

    public AppState State => Volatile.Read(ref _state);

    /// <summary>在后台线程上触发。</summary>
    public event Action? Changed;

    public void Start()
    {
        Every(TimeSpan.FromSeconds(3), () => Do(() =>
        {
            if (State.Config.First(Provider.ClaudeCode) is { } account) Accept(account.Id, _claude.Poll());
            var heard = _claude.Heard;
            if (heard != State.StatusLine) Update(s => s with { StatusLine = heard });
        }));
        Every(TimeSpan.FromSeconds(15), () => Do(() =>
        {
            foreach (var account in Tracking(Provider.Codex)) Accept(account.Id, CodexOf(account).PollLogs());
        }));
        Every(TimeSpan.FromSeconds(30), () => Do(CheckAlerts));
        Every(TimeSpan.FromMinutes(1), LookForClaude, "status-line");
        Asking(Claude, TimeSpan.FromMinutes(5), _cli.Ask, Provider.ClaudeCode);
        Asking(Codex, TimeSpan.FromMinutes(10), a => CodexOf(a).Ask(a), Provider.Codex);
        // kiro-cli 每问一次会留下一条空会话，所以一小时才问一次
        Asking("kiro", TimeSpan.FromHours(1), _ => _kiro.Ask(), Provider.Kiro);
        Asking(Others, TimeSpan.FromMinutes(10), a => a.Provider == Provider.Grok ? _grok.Ask() : _copilot.Ask(), Provider.Grok, Provider.Copilot);
        Asking(Keys, TimeSpan.FromMinutes(5), AskWithKey, Kinds.Keyed);
        Every(TimeSpan.FromSeconds(3), Join);
        Every(TimeSpan.FromMinutes(1), async () =>
        {
            await Sync();
            // Claude Code 干活时每几秒就有新读数，攒一攒再推
            await Task.Delay(TimeSpan.FromSeconds(10), _stop.Token);
        }, Server);
        Listen();
        Every(TimeSpan.FromMinutes(10), async () =>
        {
            if (_endpoint.Port != 0) _share.Use(await Hours());
        }, Nearby);
        Every(TimeSpan.FromHours(6), () => Do(() =>
        {
            lock (_gate)
            {
                _history.Prune(DateTimeOffset.UtcNow);
                _home.Write("history.jsonl", Lines(_history.All));
            }
        }));
    }

    private IEnumerable<Tracked> Tracking(params Provider[] providers) => State.Config.Accounts.Where(a => providers.Contains(a.Provider));

    private CodexCollector CodexOf(Tracked account)
    {
        if (account.Dir is null) return _codex;
        lock (_gate) return _codexRooms.TryGetValue(account.Id, out var known) ? known : _codexRooms[account.Id] = new(_wsl, account.Dir);
    }

    /// <summary>轮流问同一类账户，一个问完再问下一个，不同时开几个程序。</summary>
    private void Asking(string name, TimeSpan usual, Func<Tracked, Task<Answer>> ask, params Provider[] providers) => Every(TimeSpan.FromSeconds(10), async () =>
    {
        bool all;
        lock (_gate) all = _forced.Remove(name);
        foreach (var account in Tracking(providers).ToList())
        {
            if (!all && !IsDue(State.Links.GetValueOrDefault(account.Id), usual)) continue;
            var answer = await ask(account);
            if (State.Config.Find(account.Id) is not null) Take(account.Id, answer);
        }
    }, name);

    /// <summary>差一步就能用的时候问得勤一点，装好、登录完很快就能看到。一直问不到就越问越稀。</summary>
    private bool IsDue(Link? link, TimeSpan usual)
    {
        if (link?.AskedAt is not { } at) return true;
        var gap = link.Problem is null ? usual
            : link.Fix is not null && !link.Switched ? DateTimeOffset.UtcNow < _expectUntil ? TimeSpan.FromSeconds(10) : TimeSpan.FromMinutes(1)
            : TimeSpan.FromTicks(Math.Min(Math.Max(usual.Ticks, TimeSpan.FromMinutes(30).Ticks), usual.Ticks << Math.Clamp(link.Misses - 1, 0, 4)));
        return DateTimeOffset.UtcNow - at >= gap - TimeSpan.FromSeconds(1);
    }

    private async Task<Answer> AskWithKey(Tracked account) =>
        Secrets.Get(Secrets.KeyOf(account.Id)) is { } key ? await _keyed.Ask(account, key) : Answer.Fail(Words.Say("key.lost"), Trouble.BadKey);

    /// <summary>用户正在另一个窗口里安装或登录，接下来几分钟盯紧一点。</summary>
    public void Expect()
    {
        _expectUntil = DateTimeOffset.UtcNow.AddMinutes(10);
        foreach (var name in new[] { Claude, Codex, Others }) Wake(name);
    }

    public void Dispose()
    {
        _stop.Cancel();
        _endpoint.Dispose();
    }

    /// <summary>马上全部再查一次。</summary>
    public void Refresh()
    {
        lock (_gate) _forced.UnionWith(_wakes.Keys);
        foreach (var name in _wakes.Keys) Wake(name);
    }

    public void Configure(Func<Config, Config> change)
    {
        var before = State.Config;
        Update(s => s with { Config = change(s.Config) });
        _home.SaveConfig(State.Config);
        if (State.Config.Accounts.Any(a => before.Find(a.Id) is null)) foreach (var name in new[] { Claude, Codex, "kiro", Others, Keys }) Wake(name);
        if (!State.Config.Accounts.SequenceEqual(before.Accounts)) Wake(Server);
    }

    /// <summary>重新跟踪一个移除过的工具，用它平时的登录。</summary>
    public void Track(Provider provider)
    {
        if (State.Config.First(provider) is null) Configure(c => c with { Accounts = [Tracked.New(provider), .. c.Accounts] });
    }

    /// <summary>
    /// 开始登录另一个账号：给它一个自己的目录，登录由官方程序完成。登录成了才真的添加。
    /// 返回错误说明，null 表示可以打开登录窗口了，要运行的命令在 <see cref="AppState.Joining"/> 里。
    /// </summary>
    public async Task<string?> StartJoining(Provider provider, string name)
    {
        name = name.Trim();
        if (State.Config.ProblemWith(name, provider) is { } problem) return problem;
        if (await ProgramOf(provider) is not { } program) return Words.Say("program.installFirst", ("program", provider == Provider.ClaudeCode ? Words.Say("program.claudeTerminal") : provider.Name()));
        await StopJoining();
        var account = Tracked.New(provider, name);
        account = account with { Dir = _rooms.PathOf(account) };
        await _rooms.Open(account, program);
        Update(s => s with { Joining = new(account, Fix.Login(provider, program.For(account), name), DateTimeOffset.UtcNow.AddMinutes(10)) });
        return null;
    }

    /// <summary>不登录了，把刚建的目录收走，不留空账户。</summary>
    public async Task StopJoining()
    {
        if (State.Joining is not { } joining) return;
        Update(s => s with { Joining = null });
        await _rooms.Close(joining.Account, await ProgramOf(joining.Account.Provider));
    }

    private async Task Join()
    {
        if (State.Joining is not { } joining) return;
        if (DateTimeOffset.UtcNow > joining.Until) { await StopJoining(); return; }
        var account = joining.Account;
        if (await ProgramOf(account.Provider) is not { } program) return;
        var signedIn = account.Provider == Provider.ClaudeCode ? await _cli.IsSignedIn(program.For(account)) : (await Commands.Run(program.For(account).With("login", "status"), TimeSpan.FromSeconds(30)))?.Code == 0;
        if (!signedIn || State.Joining != joining) return;
        Update(s => s with { Joining = null });
        Configure(c => c with { Accounts = [.. c.Accounts, account] });
    }

    private async Task<Launch?> ProgramOf(Provider provider) => provider == Provider.ClaudeCode ? await _cli.Find() : await CodexCollector.Find(_wsl);

    /// <summary>返回错误说明，null 表示改好了。历史跟着编号走，不受影响。</summary>
    public string? Rename(string id, string name)
    {
        name = name.Trim();
        if (State.Config.Find(id) is not { } account) return Words.Say("account.gone");
        if (State.Config.ProblemWith(name, account.Provider, id) is { } problem) return problem;
        Configure(c => c.Rename(id, name));
        lock (_gate)
        {
            _alerts = new([.. _alerts.Entries.Select(e => e.Who == account.Who ? e with { Who = new(account.Provider, name) } : e)]);
            _home.Write("alerts.json", JsonSerializer.Serialize(_alerts, Json.Wire));
        }
        return null;
    }

    /// <summary>移除一个账户：另外登录的会退出登录，存的 Key 和历史也删掉。</summary>
    public async Task Remove(string id)
    {
        if (State.Config.Find(id) is not { } account) return;
        Configure(c => c with { Accounts = [.. c.Accounts.Where(a => a.Id != id)], Hidden = [.. c.Hidden.Where(w => w != account.Who)], Muted = [.. c.Muted.Where(w => w != account.Who)] });
        if (account.Provider.IsKeyed()) Secrets.Set(Secrets.KeyOf(id), "");
        Forget([id]);
        Update(s => s with { Links = s.Links.Remove(id) });
        if (account.Dir is null || await ProgramOf(account.Provider) is not { } program) return;
        await Commands.Run(program.For(account).With(account.Provider == Provider.ClaudeCode ? ["auth", "logout"] : ["logout"]), TimeSpan.FromSeconds(30));
        await _rooms.Close(account, program);
    }

    private void Forget(IReadOnlyCollection<string> ids)
    {
        lock (_gate)
        {
            bool Gone(string? id) => id is not null && ids.Contains(id);
            _history.Forget(r => Gone(r.Account));
            _ranOut.RemoveAll(r => Gone(r.Account));
            _outbox.RemoveAll(r => Gone(r.Account));
            _home.Write("history.jsonl", Lines(_history.All));
            _home.Write(Host.RanOut.File, string.Concat(_ranOut.Select(r => JsonSerializer.Serialize(r, Json.Wire) + "\n")));
            Update(s => s with { Readings = _history.All, RanOut = [.. _ranOut] });
        }
    }

    /// <summary>distro 为空是 Windows 本机。返回错误说明，null 表示成功。</summary>
    public async Task<string?> ConnectClaude(bool on, string? distro = null)
    {
        ClaudeSetup setup = distro is null ? _claudeSetup : new WslClaudeSetup(_home, _wsl, distro);
        string? error = null;
        try { await (on ? setup.Connect() : setup.Disconnect()); }
        catch (Exception e) when (e is InvalidOperationException or IOException or UnauthorizedAccessException) { error = e.Message; }
        var state = await setup.State();
        Update(s => distro is null ? s with { Claude = state } : s with { WslClaude = s.WslClaude.SetItem(distro, state) });
        return error;
    }

    /// <summary>添加一个填 Key 的账户，或者给已有的换 Key。返回错误说明，null 表示存好了。</summary>
    /// <param name="id">换 Key 时是哪个账户，新加时是空的。</param>
    public string? SaveKey(Provider provider, string key, bool global, string name = "", string? id = null)
    {
        if (key.Trim() == "") return Words.Say("key.missing");
        name = name.Trim();
        // 第一个可以不起名字，再加的要起
        if (id is null && (name != "" || State.Config.First(provider) is not null) && State.Config.ProblemWith(name, provider) is { } problem) return problem;
        var account = (id is null ? Tracked.New(provider, name) : State.Config.Find(id)) ?? Tracked.New(provider, name);
        try { Secrets.Set(Secrets.KeyOf(account.Id), key); }
        catch (Exception e) when (e is ArgumentException or IOException or UnauthorizedAccessException) { return e.Message; }
        account = account with { Global = global };
        Update(s => s with { Links = s.Links.Remove(account.Id) });
        Configure(c => c with { Accounts = c.Find(account.Id) is null ? [.. c.Accounts, account] : [.. c.Accounts.Select(a => a.Id == account.Id ? account : a)] });
        Wake(Keys);
        return null;
    }

    /// <summary>先配对、试通再保存，返回错误说明，null 表示成功。地址没变时可以不填配对码，只重试一次。</summary>
    public async Task<string?> SaveServer(string address, string code)
    {
        if (string.IsNullOrWhiteSpace(address))
        {
            Secrets.Set(Secrets.Server, "");
            Configure(c => c with { Server = "" });
            Update(s => s with { Links = s.Links.Remove(Server) });
            Adopt(new());
            Listen();
            return null;
        }
        if (YuanqueApi.ProblemWith(address) is { } problem) return problem;
        var known = address.Trim().TrimEnd('/') == State.Config.Server ? Secrets.Get(Secrets.Server) : null;
        if (code.Trim() == "" && known is null) return Words.Say("server.code.missing");
        try
        {
            var secret = code.Trim() == "" ? known! : await YuanqueApi.Claim(_http, address, code, Computer);
            await new YuanqueApi(_http, address, secret).State();
            Secrets.Set(Secrets.Server, secret);
        }
        catch (ArgumentException e) { return e.Message; }
        catch (Exception e) when (IsNetwork(e)) { return Http.Explain(e); }
        Configure(c => c with { Server = address.Trim().TrimEnd('/') });
        lock (_gate)
        {
            _outbox.Clear();
            _outbox.AddRange(_history.All.Where(r => State.Config.Find(r.Account!) is not null).OrderBy(r => r.ObservedAt));
            _sentUsage.Clear();
            _sentAccounts = "";
        }
        Adopt(new());
        Listen();
        Wake(Server);
        return null;
    }

    /// <summary>打开或关掉“同步到手机”。</summary>
    public void SharePhones(bool on)
    {
        Configure(c => c with { Phones = on });
        Listen();
    }

    /// <summary>该听的时候才听：打开了，而且没有自己的后端。关掉马上停。</summary>
    private void Listen()
    {
        var wanted = State.Config is { Phones: true, Server: "" };
        lock (_gate) _invite = null;
        Phones.ForgetCode();
        if (wanted == (_endpoint.Port != 0)) return;
        if (!wanted) { _endpoint.Stop(); return; }
        _share = new();
        _endpoint.Start(State.Config.Port);
        if (_endpoint.Port != State.Config.Port) Configure(c => c with { Port = _endpoint.Port });
        Wake(Nearby);
    }

    /// <summary>正等着手机来扫的那一份，用掉或者过期了是 null。</summary>
    public Invite? Inviting
    {
        get
        {
            lock (_gate)
            {
                // 后端给的码用没用掉这边不知道，只看时间
                if (_invite is { } invite && !(State.Config.Server != "" ? invite.Pair.Until > DateTimeOffset.UtcNow : Phones.IsWaiting(invite.Pair))) _invite = null;
                return _invite;
            }
        }
    }

    /// <summary>要一个新的码给手机扫。返回错误说明，null 表示可以扫了。</summary>
    public async Task<string?> Invite()
    {
        if (State.Config.Server is { Length: > 0 } server)
        {
            if (Secrets.Get(Secrets.Server) is not { } token) return Words.Say("server.error.disconnected");
            try
            {
                var code = await new YuanqueApi(_http, server, token).Pair();
                lock (_gate) _invite = new(code, [server]);
            }
            catch (Exception e) when (IsNetwork(e)) { return Http.Explain(e); }
        }
        else
        {
            if (_endpoint.Port == 0) return null;
            var addresses = Endpoint.Addresses(_endpoint.Port, Computer.Name);
            lock (_gate) _invite = new(Phones.NewCode(), addresses);
        }
        Changed?.Invoke();
        return null;
    }

    /// <summary>手机来问的时候怎么答，照 docs/同步.md。</summary>
    private Said Serve(Asked asked)
    {
        switch (asked.Method, asked.Path)
        {
            case ("GET", "/healthz"):
                return new(200, "ok");
            case ("POST", "/v2/pair/claim"):
                var said = Json.Object(asked.Body);
                string? Text(string name) => said.Str(name) is { } text && string.Concat(text.Where(c => !char.IsControl(c))).Trim() is { Length: > 0 } clean ? clean[..Math.Min(clean.Length, 60)] : null;
                if (Text("code") is not { } code || Text("name") is not { } phone) return new(400);
                return Phones.Claim(code, phone, Text("os") ?? "") is { } token ? new(200, JsonSerializer.Serialize(new { token, @for = "phone" }, Json.Wire)) : new(410);
        }
        if (!Phones.Knows(asked.Token)) return new(401);
        return (asked.Method, asked.Path) switch
        {
            ("GET", "/v2/state") => new(200, Wire.Write(_share.State(asked.After, Computer, Mine(), State.Readings, State.RanOut))),
            // 手机只能看
            ("POST", "/v2/push" or "/v2/pair") => new(403),
            _ => new(404),
        };
    }

    private async Task LookForClaude()
    {
        var local = await Check(_claudeSetup, "");
        var elsewhere = await _claudeSetup.UsesAnotherProvider();
        var installed = _wsl.Installed();
        var running = await _wsl.Running();
        var found = State.WslClaude.RemoveRange(State.WslClaude.Keys.Where(k => !installed.Contains(k)));
        foreach (var distro in running)
        {
            var state = await Check(new WslClaudeSetup(_home, _wsl, distro), distro);
            found = state == ClaudeState.NotFound ? found.Remove(distro) : found.SetItem(distro, state);
        }
        var sleeping = installed.Where(d => !running.Contains(d) && !found.ContainsKey(d)).ToList();
        if (State.Claude == local && State.ElsewhereClaude == elsewhere && State.WslClaude.SequenceEqual(found) && State.SleepingWsl.SequenceEqual(sleeping)) return;
        Update(s => s with { Claude = local, ElsewhereClaude = elsewhere, WslClaude = found, SleepingWsl = sleeping });
    }

    /// <summary>每次启动顺便把接入时放进去的脚本换成新版的。</summary>
    private async Task<ClaudeState> Check(ClaudeSetup setup, string name)
    {
        var state = await setup.State();
        if (state != ClaudeState.Connected || !_renewed.Add(name)) return state;
        try { await setup.Renew(); }
        catch (Exception e) when (e is InvalidOperationException or IOException or UnauthorizedAccessException) { /* 旧脚本照样能用 */ }
        return state;
    }

    /// <summary>这台电脑叫什么，手机和别的电脑上看到的就是它。</summary>
    public static Device Computer { get; } = new(Environment.MachineName, OperatingSystem.IsWindows() ? "windows" : OperatingSystem.IsMacOS() ? "mac" : "linux");

    /// <summary>这台电脑上跟踪的账户，照同步的格式。没装的工具不报。</summary>
    private List<Distant> Mine() => State.Config.Accounts.Select(a => (a, Link: State.Links.GetValueOrDefault(a.Id)))
        .Where(x => x.Link is { Missing: false } || State.Readings.Any(r => r.Account == x.a.Id))
        .Select(x => new Distant(x.a.Id, x.a.Who, Computer.Name, x.Link?.Plan, x.Link is { Problem: not null, Partial: false } link ? link.Why ?? Trouble.Failed : null)).ToList();

    private async Task Sync()
    {
        if (State.Config.Server is not { Length: > 0 } address) return;
        if (Secrets.Get(Secrets.Server) is not { } token)
        {
            Mark(Server, Words.Say("server.error.disconnected"));
            return;
        }
        var api = new YuanqueApi(_http, address, token);
        try
        {
            var usage = await FreshUsage();
            var accounts = Mine();
            var listed = JsonSerializer.Serialize(accounts, Json.Wire);
            while (true)
            {
                List<Reading> batch;
                lock (_gate) batch = _outbox.Take(2000).ToList();
                // 名单是这台电脑现在的全部账户，变了也要说一声，移除的那边才会删
                if (batch.Count == 0 && usage.Count == 0 && listed == _sentAccounts) break;
                await api.Push(new(Computer, accounts, batch, usage, State.RanOut.Where(r => State.Config.Find(r.Account!) is not null).ToList()));
                lock (_gate) _outbox.RemoveRange(0, Math.Min(batch.Count, _outbox.Count));
                foreach (var u in usage) _sentUsage[(u.Account, u.Hour)] = u.Tokens;
                (_sentAccounts, usage) = (listed, []);
            }
            var got = await api.State(_synced.Cursor);
            var others = got.Accounts.Where(a => State.Config.Find(a.Id) is null).ToList();
            var ids = others.Select(a => a.Id).ToHashSet();
            var use = (_synced.Usage ?? []).Where(u => ids.Contains(u.Account)).Concat(got.Usage.Where(u => ids.Contains(u.Account))).GroupBy(u => (u.Account, u.Hour)).Select(g => g.Last())
                .Where(u => DateTimeOffset.UtcNow - u.Hour < TimeSpan.FromDays(31)).ToList();
            Adopt(new(got.Cursor, others, use));
            foreach (var mine in got.Readings.Where(r => ids.Contains(r.Account!)).GroupBy(r => r.Account!)) Accept(mine.Key, [.. mine], fromServer: true);
            foreach (var item in got.RanOut.Where(r => ids.Contains(r.Account!))) lock (_gate) Remember(item);
            Mark(Server, null);
        }
        catch (Exception e) when (IsNetwork(e)) { Mark(Server, Http.Explain(e)); }
    }

    /// <summary>换成这一份从别的电脑同步来的账户，名单里没有了的连历史一起删。</summary>
    private void Adopt(Synced next)
    {
        var gone = (_synced.Accounts ?? []).Select(a => a.Id).Except((next.Accounts ?? []).Select(a => a.Id)).ToList();
        _synced = next;
        _home.Write(SyncFile, JsonSerializer.Serialize(next, Json.Wire));
        if (gone.Count > 0) Forget(gone);
        if (!State.Distant.SequenceEqual(next.Accounts ?? [])) Update(s => s with { Distant = next.Accounts ?? [] });
    }

    /// <summary>上次推过之后变了的钟头。日志可能很大，十分钟才数一次。</summary>
    private async Task<List<HourUse>> FreshUsage()
    {
        if (DateTimeOffset.UtcNow - _usageAt < TimeSpan.FromMinutes(10)) return [];
        _usageAt = DateTimeOffset.UtcNow;
        return (await Hours()).Where(u => _sentUsage.GetValueOrDefault((u.Account, u.Hour)) != u.Tokens).ToList();
    }

    /// <summary>这台电脑上每个账户每个钟头用了多少。</summary>
    private async Task<List<HourUse>> Hours()
    {
        var ids = State.Config.Accounts.ToLookup(a => a.Who, a => a.Id);
        return (await _usage.Read(DateTimeOffset.UtcNow, State.Config.Accounts, _stop.Token)).Where(s => ids.Contains(s.Who)).Select(s => new HourUse(ids[s.Who].First(), s.Hour, s.Tokens)).ToList();
    }

    private void Take(string id, Answer answer)
    {
        Accept(id, answer.Readings);
        var now = DateTimeOffset.UtcNow;
        Update(s =>
        {
            var before = s.Links.GetValueOrDefault(id);
            return s with
            {
                Links = s.Links.SetItem(id, new(answer.Problem, answer.Problem is null ? now : before?.OkAt, answer.Why, answer.Fix, answer.Partial, answer.Plan ?? before?.Plan, now, answer.Problem is null ? 0 : (before?.Misses ?? 0) + 1)),
            };
        });
    }

    private void Mark(string name, string? problem) =>
        Update(s => s with { Links = s.Links.SetItem(name, new(problem, problem is null ? DateTimeOffset.UtcNow : s.Links.GetValueOrDefault(name)?.OkAt)) });

    private void Accept(string id, IReadOnlyList<Reading> readings, bool fromServer = false)
    {
        if (readings.Count == 0) return;
        lock (_gate)
        {
            var fresh = readings.Select(r => r with { Account = id }).Where(_history.Add).ToList();
            if (fresh.Count == 0) return;
            _home.Append("history.jsonl", Lines(fresh));
            if (_endpoint.Port != 0) _share.Add(fresh);
            if (!fromServer && State.Config.Server != "")
            {
                _outbox.AddRange(fresh);
                if (_outbox.Count > 5000) _outbox.RemoveRange(0, _outbox.Count - 5000);
                Wake(Server);
            }
            var all = _history.All;
            Update(s => s with { Readings = all });
        }
        CheckAlerts();
    }

    private void CheckAlerts()
    {
        var now = DateTimeOffset.UtcNow;
        var everything = State.Everything(now);
        List<Alert> fired;
        lock (_gate)
        {
            (var next, fired) = AlertEngine.Evaluate(_alerts, everything.Tools, now);
            if (!next.Entries.SequenceEqual(_alerts.Entries)) _home.Write("alerts.json", JsonSerializer.Serialize(next, Json.Wire));
            _alerts = next;
            foreach (var gone in fired.Where(a => a.Level == AlertEngine.Gone && State.Config.Accounts.Any(t => t.Who == a.Who)))
                Remember(new(gone.Who.Provider, gone.Window, now, gone.ResetsAt) { Account = State.Config.Accounts.First(t => t.Who == gone.Who).Id });
        }
        foreach (var alert in fired.Where(a => !State.Config.Muted.Contains(a.Who) && (a.Level == AlertEngine.Back ? State.Config.Back : State.Config.Alerts)))
        {
            var (title, text) = AlertEngine.Describe(alert, everything, now);
            _notify(title, text);
        }
    }

    private void Remember(RanOut item)
    {
        if (Host.RanOut.Join([.. _ranOut, item]).Count == _ranOut.Count) return;
        _ranOut.Add(item);
        _home.Append(Host.RanOut.File, JsonSerializer.Serialize(item, Json.Wire) + "\n");
        Update(s => s with { RanOut = [.. _ranOut] });
    }

    private T? Load<T>(string name) where T : class
    {
        try { return _home.Read(name) is { } text ? JsonSerializer.Deserialize<T>(text, Json.Wire) : null; }
        catch (JsonException) { return null; }
    }

    private void Update(Func<AppState, AppState> change)
    {
        AppState before, after;
        do
        {
            before = State;
            after = change(before);
        }
        while (Interlocked.CompareExchange(ref _state, after, before) != before);
        Changed?.Invoke();
    }

    private void Wake(string name)
    {
        if (_wakes.TryGetValue(name, out var wake)) wake.Writer.TryWrite(true);
    }

    private void Every(TimeSpan gap, Func<Task> work, string? wake = null) => Every(() => gap, work, wake);

    private void Every(Func<TimeSpan> gap, Func<Task> work, string? wake = null)
    {
        var signal = Channel.CreateBounded<bool>(new BoundedChannelOptions(1) { FullMode = BoundedChannelFullMode.DropWrite });
        if (wake is not null) _wakes[wake] = signal;
        _ = Task.Run(async () =>
        {
            while (!_stop.IsCancellationRequested)
            {
                // 一个来源出意外不能拖垮其他的，下一轮再试
                try { await work(); }
                catch (Exception e) when (e is not OperationCanceledException) { _home.Write("last-error.txt", e.ToString()); }
                using var pause = CancellationTokenSource.CreateLinkedTokenSource(_stop.Token);
                pause.CancelAfter(gap());
                try { await signal.Reader.ReadAsync(pause.Token); }
                catch (OperationCanceledException) { /* 到点了 */ }
            }
        });
    }

    private static Task Do(Action work)
    {
        work();
        return Task.CompletedTask;
    }

    private static bool IsNetwork(Exception e) => e is ApiException or HttpRequestException or TaskCanceledException or TimeoutException or JsonException or IOException;

    private static string Lines(IEnumerable<Reading> readings) => string.Concat(readings.Select(r => JsonSerializer.Serialize(r, Json.Wire) + "\n"));
}
