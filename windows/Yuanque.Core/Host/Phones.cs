using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using Yuanque.Model;
using Yuanque.Net;
using Yuanque.Parse;

namespace Yuanque.Host;

/// <summary>连着这台电脑的一部手机。只存令牌的哈希。</summary>
public sealed record Phone(string Name, string Os, string Hash, DateTimeOffset PairedAt, DateTimeOffset? SeenAt = null);

/// <summary>正等着用的配对码。</summary>
public sealed record PairCode(string Code, DateTimeOffset Until);

/// <summary>给手机扫的那一份：配对码，和手机可以试的地址。</summary>
public sealed record Invite(PairCode Pair, IReadOnlyList<string> Addresses)
{
    public string Link => Endpoint.PairLink(Pair.Code, Engine.Computer.Name, Addresses);
}

/// <summary>哪些手机能来拿数据，和它们怎么配对。规则见 docs/同步.md。</summary>
public sealed class Phones
{
    public const string File = "phones.json";
    private const string Letters = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static readonly TimeSpan CodeLife = TimeSpan.FromMinutes(10);

    private readonly Lock _gate = new();
    private readonly Home _home;
    private readonly Func<DateTimeOffset> _now;
    private List<Phone> _all;
    private PairCode? _code;
    private int _misses;

    public Phones(Home home, Func<DateTimeOffset>? now = null)
    {
        (_home, _now) = (home, now ?? (() => DateTimeOffset.UtcNow));
        try { _all = home.Read(File) is { } text ? JsonSerializer.Deserialize<List<Phone>>(text, Json.Wire) ?? [] : []; }
        catch (JsonException) { _all = []; }
    }

    public IReadOnlyList<Phone> All { get { lock (_gate) return [.. _all]; } }

    /// <summary>有手机连上、断开，或者来拿过数据。</summary>
    public event Action? Changed;

    /// <summary>要一个新的配对码，以前没用掉的作废。</summary>
    public PairCode NewCode()
    {
        lock (_gate)
        {
            _misses = 0;
            return _code = new(RandomNumberGenerator.GetString(Letters, 10), _now() + CodeLife);
        }
    }

    public void ForgetCode() { lock (_gate) _code = null; }

    /// <summary>这个码还没人用、也没过期。</summary>
    public bool IsWaiting(PairCode code) { lock (_gate) return _code == code && code.Until > _now(); }

    /// <summary>用配对码换令牌。不对、过期、用过了返回 null；猜错 5 次，这个码也作废。</summary>
    public string? Claim(string code, string name, string os)
    {
        string token;
        lock (_gate)
        {
            if (_code is not { } waiting || waiting.Until < _now()) return null;
            var said = string.Concat(code.Where(char.IsAsciiLetterOrDigit)).ToUpperInvariant();
            if (!CryptographicOperations.FixedTimeEquals(Encoding.ASCII.GetBytes(said), Encoding.ASCII.GetBytes(waiting.Code)))
            {
                if (++_misses >= 5) _code = null;
                return null;
            }
            _code = null;
            token = "yq_" + Convert.ToBase64String(RandomNumberGenerator.GetBytes(32)).TrimEnd('=').Replace('+', '-').Replace('/', '_');
            _all.Add(new(name, os, HashOf(token), _now(), _now()));
            Save();
        }
        Changed?.Invoke();
        return token;
    }

    /// <summary>令牌对不对，顺便记下它刚来过。</summary>
    public bool Knows(string? token)
    {
        if (token is null) return false;
        var hash = HashOf(token);
        lock (_gate)
        {
            var i = _all.FindIndex(p => p.Hash == hash);
            if (i < 0) return false;
            // 手机开着时每分钟来一次，不用每次都写盘
            if (_now() - _all[i].SeenAt < TimeSpan.FromMinutes(5)) return true;
            _all[i] = _all[i] with { SeenAt = _now() };
            Save();
        }
        Changed?.Invoke();
        return true;
    }

    public void Remove(string hash)
    {
        lock (_gate)
        {
            if (_all.RemoveAll(p => p.Hash == hash) == 0) return;
            Save();
        }
        Changed?.Invoke();
    }

    private void Save() => _home.Write(File, JsonSerializer.Serialize(_all, Json.Wire));

    private static string HashOf(string token) => Convert.ToHexStringLower(SHA256.HashData(Encoding.UTF8.GetBytes(token)));
}

/// <summary>这台电脑上的数据按先后记个号，手机下次只拿新的。重新打开后从头记，手机会再拿一次全部。</summary>
public sealed class Share
{
    private const int Most = 5000;
    private readonly Lock _gate = new();
    private readonly string _boot = RandomNumberGenerator.GetString("abcdefghijklmnopqrstuvwxyz0123456789", 6);
    private readonly Queue<(long Seq, Reading Reading)> _fresh = new();
    private readonly Dictionary<(string Account, DateTimeOffset Hour), (long Tokens, long Seq)> _usage = [];
    private long _seq = 1, _dropped;

    public void Add(IEnumerable<Reading> readings)
    {
        lock (_gate)
        {
            _seq++;
            foreach (var r in readings) _fresh.Enqueue((_seq, r));
            while (_fresh.Count > Most) _dropped = _fresh.Dequeue().Seq;
        }
    }

    public void Use(IEnumerable<HourUse> hours)
    {
        lock (_gate)
        {
            _seq++;
            foreach (var u in hours)
                if (!_usage.TryGetValue((u.Account, u.Hour), out var known) || known.Tokens != u.Tokens) _usage[(u.Account, u.Hour)] = (u.Tokens, _seq);
        }
    }

    public Pulled State(string? after, Device computer, IReadOnlyList<Distant> accounts, IEnumerable<Reading> history, IEnumerable<RanOut> ranOut)
    {
        var ids = accounts.Select(a => a.Id).ToHashSet();
        lock (_gate)
        {
            // 认不出的游标，或者落下太多，都给全部
            var since = after?.Split(':') is [var boot, var n] && boot == _boot && long.TryParse(n, out var seq) && seq >= _dropped ? seq : 0;
            return new(computer.Name, computer.Os, $"{_boot}:{_seq}", [computer with { SeenAt = DateTimeOffset.UtcNow }], accounts,
                [.. (since == 0 ? history : _fresh.Where(f => f.Seq > since).Select(f => f.Reading)).Where(r => ids.Contains(r.Account!))],
                [.. _usage.Where(u => u.Value.Seq > since && ids.Contains(u.Key.Account)).OrderBy(u => u.Key.Hour).Select(u => new HourUse(u.Key.Account, u.Key.Hour, u.Value.Tokens))],
                // 一个月也没几条，每次都给全
                [.. ranOut.Where(r => ids.Contains(r.Account!))]);
        }
    }
}
