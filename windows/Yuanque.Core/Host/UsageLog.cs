using System.Buffers;
using System.Text.Json;
using Yuanque.Model;

namespace Yuanque.Host;

/// <summary>某个账户在某个钟头里用了多少 token。</summary>
public readonly record struct Spend(Who Who, DateTimeOffset Hour, long Tokens);

/// <summary>
/// 从 Claude Code 和 Codex 自己留在这台电脑上的会话日志里数用量。只取时间和 token 数，对话内容不看也不留。
/// 反复读的缓存不算：同一段内容每问一句都会重读一遍，算进去数字会大几十倍，看不出真正做了多少事。
/// </summary>
public sealed class UsageLog(string? claudeDir = null, string? codexDir = null)
{
    private static readonly TimeSpan Keep = TimeSpan.FromDays(31);
    private readonly string _claude = claudeDir ?? Environment.GetEnvironmentVariable("CLAUDE_CONFIG_DIR") ?? Path.Combine(Home.User, ".claude");
    private readonly string _codex = codexDir ?? Environment.GetEnvironmentVariable("CODEX_HOME") ?? Path.Combine(Home.User, ".codex");
    private readonly Dictionary<string, Seen> _files = [];
    private readonly SemaphoreSlim _one = new(1);

    /// <summary>读过的一个文件。日志只会往后加，下次从上次的地方接着读。</summary>
    private sealed class Seen
    {
        public long Offset;
        /// <summary>Codex 记的是累计数，要减去上一次的。</summary>
        public long Total;
        /// <summary>同一条消息会写好几行，续接的会话还会把旧消息抄一遍，按编号只算一次。</summary>
        public readonly Dictionary<string, (long Hour, long Tokens)> Entries = [];
    }

    /// <summary>最近 31 天，每个账户每个钟头一条。第一次要把日志读一遍，之后只读新增的。</summary>
    public async Task<List<Spend>> Read(DateTimeOffset now, IEnumerable<Tracked> accounts, CancellationToken stop = default)
    {
        await _one.WaitAsync(stop);
        try { return await Task.Run(() => Scan(now, accounts.ToList(), stop), stop); }
        finally { _one.Release(); }
    }

    private List<Spend> Scan(DateTimeOffset now, List<Tracked> accounts, CancellationToken stop)
    {
        var since = now - Keep;
        var spends = new List<Spend>();
        var found = new HashSet<string>();
        foreach (var account in accounts.Where(a => a.Provider is Provider.ClaudeCode or Provider.Codex))
        {
            var isClaude = account.Provider == Provider.ClaudeCode;
            var dir = Path.Combine(account.Dir ?? (isClaude ? _claude : _codex), isClaude ? "projects" : "sessions");
            var once = new Dictionary<string, (long Hour, long Tokens)>();
            foreach (var file in Logs(dir).Where(f => f.LastWriteTimeUtc >= since.UtcDateTime))
            {
                stop.ThrowIfCancellationRequested();
                found.Add(file.FullName);
                if (!_files.TryGetValue(file.FullName, out var seen) || file.Length < seen.Offset) _files[file.FullName] = seen = new();
                if (file.Length > seen.Offset) Follow(file.FullName, seen, isClaude ? Claude : Codex, stop);
                foreach (var (id, entry) in seen.Entries)
                    if (!once.TryGetValue(id, out var known) || entry.Tokens > known.Tokens) once[id] = entry;
            }
            spends.AddRange(once.Values.GroupBy(e => e.Hour).Select(g => new Spend(account.Who, DateTimeOffset.FromUnixTimeSeconds(g.Key * 3600), g.Sum(e => e.Tokens))).Where(s => s.Hour >= since));
        }
        foreach (var gone in _files.Keys.Except(found).ToList()) _files.Remove(gone);
        return spends;
    }

    private static IEnumerable<FileInfo> Logs(string dir)
    {
        if (!Directory.Exists(dir)) return [];
        return new DirectoryInfo(dir).EnumerateFiles("*.jsonl", new EnumerationOptions { RecurseSubdirectories = true, IgnoreInaccessible = true });
    }

    private delegate void Line(ReadOnlySpan<byte> line, Seen seen);

    /// <summary>从上次的地方读到最后一个完整的行。日志可能有几百 MB，一行一行地过，不整个读进来。</summary>
    private static void Follow(string path, Seen seen, Line take, CancellationToken stop)
    {
        var buffer = ArrayPool<byte>.Shared.Rent(1 << 20);
        try
        {
            using var stream = new FileStream(path, FileMode.Open, FileAccess.Read, FileShare.ReadWrite | FileShare.Delete, 1);
            stream.Seek(seen.Offset, SeekOrigin.Begin);
            var held = 0;
            while (stream.Read(buffer, held, buffer.Length - held) is > 0 and var read)
            {
                stop.ThrowIfCancellationRequested();
                held += read;
                var done = 0;
                while (buffer.AsSpan(done, held - done).IndexOf((byte)'\n') is >= 0 and var length)
                {
                    take(buffer.AsSpan(done, length), seen);
                    done += length + 1;
                }
                seen.Offset += done;
                buffer.AsSpan(done, held - done).CopyTo(buffer);
                held -= done;
                if (held < buffer.Length) continue;
                // 一行比缓冲区还长，换个大的
                var bigger = ArrayPool<byte>.Shared.Rent(buffer.Length * 2);
                buffer.AsSpan(0, held).CopyTo(bigger);
                ArrayPool<byte>.Shared.Return(buffer);
                buffer = bigger;
            }
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException) { /* 正被占着，下次再读 */ }
        finally { ArrayPool<byte>.Shared.Return(buffer); }
    }

    /// <summary>type 是 assistant 的行里有这条消息的编号、模型和 token 数。</summary>
    private static void Claude(ReadOnlySpan<byte> line, Seen seen)
    {
        if (line.IndexOf("\"output_tokens\""u8) < 0 || Parse(line) is not { } document) return;
        using (document)
        {
            var root = document.RootElement;
            if (Text(root, "type") != "assistant" || !root.TryGetProperty("message", out var message) || message.ValueKind != JsonValueKind.Object || !message.TryGetProperty("usage", out var usage) || usage.ValueKind != JsonValueKind.Object) return;
            // 用 CC Switch 之类换成别家的模型时，用的不是 Claude 的额度
            if (Text(message, "model") is not { } model || !model.StartsWith("claude", StringComparison.OrdinalIgnoreCase)) return;
            if (At(root) is not { } at) return;
            var tokens = Number(usage, "input_tokens") + Number(usage, "cache_creation_input_tokens") + Number(usage, "output_tokens");
            Put(seen, Text(message, "id") ?? Text(root, "uuid") ?? at.Ticks.ToString(), at, tokens);
        }
    }

    /// <summary>token_count 事件里有到目前为止的累计数。</summary>
    private static void Codex(ReadOnlySpan<byte> line, Seen seen)
    {
        if (line.IndexOf("\"total_token_usage\""u8) < 0 || Parse(line) is not { } document) return;
        using (document)
        {
            var root = document.RootElement;
            if (!root.TryGetProperty("payload", out var payload) || Text(payload, "type") != "token_count" || !payload.TryGetProperty("info", out var info) || info.ValueKind != JsonValueKind.Object || !info.TryGetProperty("total_token_usage", out var usage) || At(root) is not { } at) return;
            var total = Number(usage, "input_tokens") - Number(usage, "cached_input_tokens") + Number(usage, "output_tokens");
            // 压缩过上下文后累计数可能从头来
            var spent = total >= seen.Total ? total - seen.Total : total;
            seen.Total = total;
            if (spent > 0) Put(seen, $"{at.Ticks}:{total}", at, spent);
        }
    }

    private static void Put(Seen seen, string id, DateTimeOffset at, long tokens)
    {
        if (tokens > 0 && (!seen.Entries.TryGetValue(id, out var known) || tokens > known.Tokens)) seen.Entries[id] = (at.ToUnixTimeSeconds() / 3600, tokens);
    }

    private static JsonDocument? Parse(ReadOnlySpan<byte> line)
    {
        try { return JsonDocument.Parse(line.ToArray()); }
        catch (JsonException) { return null; }
    }

    private static string? Text(JsonElement o, string name) => o.ValueKind == JsonValueKind.Object && o.TryGetProperty(name, out var v) && v.ValueKind == JsonValueKind.String ? v.GetString() : null;

    private static long Number(JsonElement o, string name) => o.ValueKind == JsonValueKind.Object && o.TryGetProperty(name, out var v) && v.ValueKind == JsonValueKind.Number && v.TryGetInt64(out var n) ? Math.Max(0, n) : 0;

    private static DateTimeOffset? At(JsonElement o) => o.TryGetProperty("timestamp", out var v) && v.ValueKind == JsonValueKind.String && v.TryGetDateTimeOffset(out var at) ? at : null;
}
