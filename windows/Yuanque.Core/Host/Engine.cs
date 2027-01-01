using System.Collections.Immutable;
using System.Text.Json;
using System.Threading.Channels;
using Yuanque.Forecasts;
using Yuanque.Model;
using Yuanque.Net;
using Yuanque.Parse;

namespace Yuanque.Host;

/// <summary>一个数据来源的状态。Problem 为空就是正常，Missing 是这台电脑上没装。</summary>
public sealed record Link(string? Problem = null, DateTimeOffset? OkAt = null, bool Missing = false, Fix? Fix = null, bool Switched = false, bool Partial = false, string? Plan = null);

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

    /// <summary>概览和托盘面板看的：添加了、也没藏起来的账户。</summary>
    public Overview Overview(DateTimeOffset now) => Of(Config.Shows, now);

    /// <summary>所有添加了的账户。</summary>
    public Overview Everything(DateTimeOffset now) => Of(Config.Tracks, now);

    private Overview Of(Func<Provider, bool> which, DateTimeOffset now) => Forecasts.Overview.From(Readings.Where(r => which(r.Provider)).ToList(), now, p => Accounts.IsUnreadable(this, p, now));

    public DateTimeOffset? LastSeen(Provider provider) => Readings.Where(r => r.Provider == provider).Select(r => (DateTimeOffset?)r.ObservedAt).Max();
}

/// <summary>定时采集、存盘、同步和提醒。界面只看 <see cref="State"/>，变了会发 <see cref="Changed"/>。</summary>
public sealed class Engine : IDisposable
{
    public const string Claude = "claude", Codex = "codex", Kiro = "kiro", OpenRouter = "openrouter", DeepSeek = "deepseek", Server = "server";

    private readonly Home _home;
    private readonly HttpClient _http;
    private readonly Action<string, string> _notify;
    private readonly Wsl _wsl;
    private readonly LocalClaudeSetup _claudeSetup;
    private readonly ClaudeCollector _claude;
    private readonly ClaudeCli _cli;
    private readonly CodexCollector _codex;
    private readonly KiroCollector _kiro;
    private readonly History _history;
    private readonly List<Reading> _outbox = [];
    private readonly CancellationTokenSource _stop = new();
    private readonly Dictionary<string, Channel<bool>> _wakes = [];
    private readonly Lock _gate = new();
    private readonly HashSet<string> _renewed = [];
    private readonly UsageLog _usage;
    private readonly List<RanOut> _ranOut;
    private AlertMemory _alerts;
    private AppState _state;
    private DateTimeOffset? _lastPull;
    private DateTimeOffset _expectUntil;

    public Engine(Home home, HttpClient http, Action<string, string> notify, Wsl? wsl = null, LocalClaudeSetup? claudeSetup = null, CodexCollector? codex = null, UsageLog? usage = null)
    {
        (_home, _http, _notify, _wsl) = (home, http, notify, wsl ?? new Wsl());
        Secrets = new(home);
        _claudeSetup = claudeSetup ?? new(home);
        _claude = new(home);
        _cli = new(_wsl, home);
        _codex = codex ?? new(_wsl);
        _kiro = new(_wsl);
        _history = new((home.Read("history.jsonl") ?? "").Split('\n').Where(l => l.Length > 1).Select(Json.ReadingOf).OfType<Reading>());
        _alerts = LoadAlerts();
        _usage = usage ?? new();
        _ranOut = RanOut.Join([.. RanOut.Load(home), .. RanOut.In(_history.All)]);
        _state = new(home.LoadConfig()) { Readings = _history.All, RanOut = [.. _ranOut] };
    }

    public static string LinkOf(Provider provider) => provider switch
    {
        Provider.ClaudeCode => Claude,
        Provider.Codex => Codex,
        Provider.Kiro => Kiro,
        Provider.OpenRouter => OpenRouter,
        _ => DeepSeek,
    };

    /// <summary>从会话日志里数最近 31 天的用量。第一次要几秒。</summary>
    public Task<List<Spend>> Usage(CancellationToken stop = default) => _usage.Read(DateTimeOffset.UtcNow, stop);

    public Secrets Secrets { get; }

    public AppState State => Volatile.Read(ref _state);

    /// <summary>在后台线程上触发。</summary>
    public event Action? Changed;

    public void Start()
    {
        Every(TimeSpan.FromSeconds(3), () => Do(() =>
        {
            Accept(_claude.Poll());
            var heard = _claude.Heard;
            if (heard != State.StatusLine) Update(s => s with { StatusLine = heard });
        }));
        Every(TimeSpan.FromSeconds(15), () => Do(() => { if (State.Config.Codex) Accept(_codex.PollLogs()); }));
        Every(TimeSpan.FromSeconds(30), () => Do(CheckAlerts));
        Every(TimeSpan.FromMinutes(1), LookForClaude, "status-line");
        Every(NextClaude, async () => { if (State.Config.Claude) Take(Claude, await _cli.Ask()); }, Claude);
        Every(NextCodex, async () => { if (State.Config.Codex) Take(Codex, await _codex.Ask()); }, Codex);
        // kiro-cli 每问一次会留下一条空会话，所以一小时才问一次
        Every(TimeSpan.FromHours(1), async () => { if (State.Config.Kiro) Take(Kiro, await _kiro.Ask()); }, Kiro);
        Every(TimeSpan.FromMinutes(10), FetchBalances, "balance");
        Every(TimeSpan.FromMinutes(1), async () =>
        {
            await Sync();
            // Claude Code 干活时每几秒就有新读数，攒一攒再推
            await Task.Delay(TimeSpan.FromSeconds(10), _stop.Token);
        }, Server);
        Every(TimeSpan.FromHours(6), () => Do(() =>
        {
            lock (_gate)
            {
                _history.Prune(DateTimeOffset.UtcNow);
                _home.Write("history.jsonl", Lines(_history.All));
            }
        }));
    }

    // 差一步就能用的时候问得勤一点，装好、登录完很快就能看到
    private TimeSpan NextClaude() => Hurry(Claude) ?? TimeSpan.FromMinutes(5);

    private TimeSpan NextCodex() => Hurry(Codex) ?? TimeSpan.FromMinutes(10);

    private TimeSpan? Hurry(string name) => State.Links.GetValueOrDefault(name) is not { Fix: not null, Switched: false } ? null
        : DateTimeOffset.UtcNow < _expectUntil ? TimeSpan.FromSeconds(10) : TimeSpan.FromMinutes(1);

    /// <summary>用户正在另一个窗口里安装或登录，接下来几分钟盯紧一点。</summary>
    public void Expect()
    {
        _expectUntil = DateTimeOffset.UtcNow.AddMinutes(10);
        Wake(Claude);
        Wake(Codex);
    }

    public void Dispose() => _stop.Cancel();

    /// <summary>马上全部再查一次。</summary>
    public void Refresh()
    {
        foreach (var name in _wakes.Keys) Wake(name);
    }

    public void Configure(Func<Config, Config> change)
    {
        var before = State.Config;
        Update(s => s with { Config = change(s.Config) });
        var after = State.Config;
        _home.SaveConfig(after);
        if (after.Claude && !before.Claude) Wake(Claude);
        if (after.Codex && !before.Codex) Wake(Codex);
        if (after.Kiro && !before.Kiro) Wake(Kiro);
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

    /// <summary>存 Key 并立刻查一次。空文字表示删除。</summary>
    public string? SaveKey(SecretName name, string value)
    {
        try { Secrets.Set(name, value); }
        catch (Exception e) when (e is ArgumentException or IOException or UnauthorizedAccessException) { return e.Message; }
        var provider = name == SecretName.OpenRouter ? Provider.OpenRouter : Provider.DeepSeek;
        // 删掉 Key 就是不要这个账户了，以前查到的余额也不再显示
        Configure(c => c.Track(provider, value.Trim() != ""));
        Update(s => s with { Links = s.Links.Remove(LinkOf(provider)) });
        Wake("balance");
        return null;
    }

    /// <summary>先试通再保存，返回错误说明，null 表示成功。</summary>
    public async Task<string?> SaveServer(string address, string token)
    {
        if (string.IsNullOrWhiteSpace(address))
        {
            Secrets.Set(SecretName.Server, "");
            Configure(c => c with { Server = "" });
            Update(s => s with { Links = s.Links.Remove(Server) });
            return null;
        }
        if (YuanqueApi.ProblemWith(address) is { } problem) return problem;
        var secret = token.Trim() is { Length: > 0 } t ? t : Secrets.Get(SecretName.Server);
        if (secret is null) return "还没填令牌";
        try
        {
            await new YuanqueApi(_http, address, secret).Readings(DateTimeOffset.UtcNow);
            Secrets.Set(SecretName.Server, secret);
        }
        catch (ArgumentException e) { return e.Message; }
        catch (Exception e) when (IsNetwork(e)) { return Http.Explain(e); }
        Configure(c => c with { Server = address.Trim().TrimEnd('/') });
        lock (_gate)
        {
            _outbox.Clear();
            _outbox.AddRange(_history.All.OrderBy(r => r.ObservedAt));
            _lastPull = null;
        }
        Wake(Server);
        return null;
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

    private async Task FetchBalances()
    {
        var api = new BalanceApi(_http);
        foreach (var (secret, name, fetch) in new (SecretName, string, Func<string, Task<List<Reading>>>)[] { (SecretName.OpenRouter, OpenRouter, api.OpenRouter), (SecretName.DeepSeek, DeepSeek, api.DeepSeek) })
        {
            if (Secrets.Get(secret) is not { } key)
            {
                if (State.Links.ContainsKey(name)) Update(s => s with { Links = s.Links.Remove(name) });
                continue;
            }
            try
            {
                var readings = await fetch(key);
                Take(name, readings.Count > 0 ? new(readings) : Answer.Fail("这个 Key 没设额度上限，查不到余额"));
            }
            catch (Exception e) when (IsNetwork(e)) { Mark(name, Http.Explain(e)); }
        }
    }

    private async Task Sync()
    {
        if (State.Config.Server is not { Length: > 0 } address) return;
        if (Secrets.Get(SecretName.Server) is not { } token)
        {
            Mark(Server, "令牌丢了，重新填一次");
            return;
        }
        var api = new YuanqueApi(_http, address, token);
        try
        {
            while (true)
            {
                List<Reading> batch;
                lock (_gate) batch = _outbox.Take(500).ToList();
                if (batch.Count == 0) break;
                await api.Push(batch);
                lock (_gate) _outbox.RemoveRange(0, Math.Min(batch.Count, _outbox.Count));
            }
            var started = DateTimeOffset.UtcNow;
            // 往回多取一点，免得别的电脑晚到的读数漏掉
            Accept(await api.Readings(_lastPull - TimeSpan.FromMinutes(30)), fromServer: true);
            _lastPull = started;
            Mark(Server, null);
        }
        catch (Exception e) when (IsNetwork(e)) { Mark(Server, Http.Explain(e)); }
    }

    private void Take(string name, Answer answer)
    {
        Accept(answer.Readings);
        Update(s => s with
        {
            Links = s.Links.SetItem(name, new(answer.Problem, answer.Problem is null ? DateTimeOffset.UtcNow : s.Links.GetValueOrDefault(name)?.OkAt, answer.Missing, answer.Fix, answer.Switched, answer.Partial, answer.Plan ?? s.Links.GetValueOrDefault(name)?.Plan)),
        });
    }

    private void Mark(string name, string? problem) =>
        Update(s => s with { Links = s.Links.SetItem(name, new(problem, problem is null ? DateTimeOffset.UtcNow : s.Links.GetValueOrDefault(name)?.OkAt)) });

    private void Accept(List<Reading> readings, bool fromServer = false)
    {
        if (readings.Count == 0) return;
        lock (_gate)
        {
            var fresh = readings.Where(_history.Add).ToList();
            if (fresh.Count == 0) return;
            _home.Append("history.jsonl", Lines(fresh));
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
            foreach (var gone in fired.Where(a => a.Level == AlertEngine.Gone)) Remember(new(gone.Provider, gone.Window, now, gone.ResetsAt));
        }
        foreach (var alert in fired.Where(a => !State.Config.Muted.Contains(a.Provider) && (a.Level == AlertEngine.Back ? State.Config.Back : State.Config.Alerts)))
        {
            var (title, text) = AlertEngine.Describe(alert, everything, now);
            _notify(title, text);
        }
    }

    private void Remember(RanOut item)
    {
        if (RanOut.Join([.. _ranOut, item]).Count == _ranOut.Count) return;
        _ranOut.Add(item);
        _home.Append(RanOut.File, JsonSerializer.Serialize(item, Json.Wire) + "\n");
        Update(s => s with { RanOut = [.. _ranOut] });
    }

    private AlertMemory LoadAlerts()
    {
        try { return _home.Read("alerts.json") is { } text && JsonSerializer.Deserialize<AlertMemory>(text, Json.Wire) is { Entries: not null } memory ? memory : AlertMemory.None; }
        catch (JsonException) { return AlertMemory.None; }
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
