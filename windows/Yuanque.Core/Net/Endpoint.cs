using System.Globalization;
using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Text;

namespace Yuanque.Net;

public sealed record Asked(string Method, string Path, string? After, string? Token, string Body);

public sealed record Said(int Status, string Body = "");

/// <summary>
/// 电脑自己当端：手机在局域网里直接来拿。只听、只答 docs/同步.md 里那几个接口，每次答完就断开。
/// 系统自带的 HttpListener 要管理员权限才能让别的设备连，所以自己读 HTTP。
/// </summary>
public sealed class Endpoint(Func<Asked, Said> answer) : IDisposable
{
    public const int UsualPort = 8787;
    private const int MaxHead = 16 * 1024, MaxBody = 64 * 1024;
    private static readonly TimeSpan Patience = TimeSpan.FromSeconds(10);

    private TcpListener? _listener;
    private CancellationTokenSource _stop = new();
    private readonly SemaphoreSlim _room = new(16);

    /// <summary>正在听的端口，没开时是 0。</summary>
    public int Port { get; private set; }

    /// <summary>先用上次的端口，被占了就换一个空着的。</summary>
    public void Start(int port, IPAddress? on = null)
    {
        Stop();
        foreach (var wanted in new[] { port == 0 ? UsualPort : port, 0 })
        {
            var listener = new TcpListener(on ?? IPAddress.Any, wanted);
            try { listener.Start(); }
            catch (SocketException) when (wanted != 0) { continue; }
            (_listener, _stop, Port) = (listener, new(), ((IPEndPoint)listener.LocalEndpoint).Port);
            _ = Listen(listener, _stop.Token);
            return;
        }
    }

    public void Stop()
    {
        _stop.Cancel();
        _listener?.Dispose();
        (_listener, Port) = (null, 0);
    }

    public void Dispose() => Stop();

    private async Task Listen(TcpListener listener, CancellationToken stop)
    {
        while (!stop.IsCancellationRequested)
        {
            TcpClient client;
            try { client = await listener.AcceptTcpClientAsync(stop); }
            catch (Exception e) when (e is OperationCanceledException or ObjectDisposedException) { return; }
            catch (SocketException) { continue; }
            if (!IsNear(client) || !_room.Wait(0, CancellationToken.None)) { client.Dispose(); continue; }
            _ = Task.Run(async () =>
            {
                try { await Serve(client, stop); }
                catch (Exception e) when (e is IOException or SocketException or OperationCanceledException or ObjectDisposedException) { /* 手机走开了 */ }
                finally { client.Dispose(); _room.Release(); }
            }, CancellationToken.None);
        }
    }

    /// <summary>有的电脑直接有公网地址。这里传的没有加密，只理局域网和 Tailscale 来的。</summary>
    private static bool IsNear(TcpClient client)
    {
        try { return client.Client.RemoteEndPoint is IPEndPoint { Address: var from } && IsNear(from); }
        catch (SocketException) { return false; }
    }

    public static bool IsNear(IPAddress from) => YuanqueApi.IsPrivate(from.ToString());

    private async Task Serve(TcpClient client, CancellationToken stop)
    {
        using var limit = CancellationTokenSource.CreateLinkedTokenSource(stop);
        limit.CancelAfter(Patience);
        var stream = client.GetStream();
        var said = await Read(stream, limit.Token) is { } asked ? Answer(asked) : new Said(400);
        var body = Encoding.UTF8.GetBytes(said.Body);
        var type = said.Body.StartsWith('{') ? "application/json" : "text/plain; charset=utf-8";
        await stream.WriteAsync(Encoding.ASCII.GetBytes($"HTTP/1.1 {said.Status} {(HttpStatusCode)said.Status}\r\nContent-Type: {type}\r\nContent-Length: {body.Length}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n"), limit.Token);
        await stream.WriteAsync(body, limit.Token);
        await stream.FlushAsync(limit.Token);
    }

    private Said Answer(Asked asked)
    {
        try { return answer(asked); }
        catch (Exception e) when (e is IOException or InvalidOperationException or UnauthorizedAccessException) { return new(500); }
    }

    private static async Task<Asked?> Read(NetworkStream stream, CancellationToken stop)
    {
        var buffer = new byte[MaxHead + MaxBody];
        int got = 0, head = -1;
        while (head < 0)
        {
            if (got >= MaxHead) return null;
            var n = await stream.ReadAsync(buffer.AsMemory(got, MaxHead - got), stop);
            if (n == 0) return null;
            got += n;
            head = buffer.AsSpan(0, got).IndexOf("\r\n\r\n"u8);
        }
        var lines = Encoding.Latin1.GetString(buffer, 0, head).Split("\r\n");
        if (lines[0].Split(' ') is not [var method, var target, _]) return null;
        string? token = null;
        var length = 0;
        var chunked = false;
        foreach (var line in lines.Skip(1))
        {
            var colon = line.IndexOf(':');
            if (colon < 0) return null;
            var value = line[(colon + 1)..].Trim();
            switch (line[..colon].ToLowerInvariant())
            {
                case "authorization" when value.StartsWith("Bearer ", StringComparison.OrdinalIgnoreCase): token = value[7..].Trim(); break;
                case "content-length" when !int.TryParse(value, out length) || length is < 0 or > MaxBody: return null;
                case "transfer-encoding" when value.Equals("chunked", StringComparison.OrdinalIgnoreCase): chunked = true; break;
                case "transfer-encoding": return null;
            }
        }
        var start = head + 4;
        byte[]? body;
        while (true)
        {
            // 说好了多长就等够那么长，没说的一段一段地收
            if (chunked) { if (!Chunks(buffer.AsSpan(start, got - start), out body)) return null; }
            else body = got >= start + length ? buffer[start..(start + length)] : null;
            if (body is not null) break;
            if (got == buffer.Length) return null;
            var n = await stream.ReadAsync(buffer.AsMemory(got), stop);
            if (n == 0) return null;
            got += n;
        }
        var query = target.Split('?', 2);
        var after = query.Length < 2 ? null : query[1].Split('&').FirstOrDefault(p => p.StartsWith("after=", StringComparison.Ordinal)) is { } p ? Uri.UnescapeDataString(p[6..]) : null;
        return new(method, query[0], after, token, Encoding.UTF8.GetString(body));
    }

    /// <summary>分段发来的内容拼起来，没收完时 whole 是 null。格式不对返回 false。</summary>
    private static bool Chunks(ReadOnlySpan<byte> sent, out byte[]? whole)
    {
        whole = null;
        var parts = new List<byte>();
        while (true)
        {
            var line = sent.IndexOf("\r\n"u8);
            if (line < 0) return true;
            var size = Encoding.ASCII.GetString(sent[..line]).Split(';')[0].Trim();
            if (!int.TryParse(size, NumberStyles.AllowHexSpecifier, null, out var length) || length is < 0 or > MaxBody) return false;
            if (length == 0) { whole = [.. parts]; return true; }
            if (sent.Length < line + 2 + length + 2) return true;
            parts.AddRange(sent.Slice(line + 2, length));
            sent = sent[(line + 2 + length + 2)..];
        }
    }

    /// <summary>手机可以试的地址，最可能通的在前：有网关的网卡、别的局域网地址、Tailscale，最后是电脑名。</summary>
    public static List<string> Addresses(int port, string computer)
    {
        var found = new List<(int Rank, string Host)>();
        foreach (var card in NetworkInterface.GetAllNetworkInterfaces().Where(c => c.OperationalStatus == OperationalStatus.Up && c.NetworkInterfaceType != NetworkInterfaceType.Loopback))
        {
            var about = card.GetIPProperties();
            var routed = about.GatewayAddresses.Any(g => g.Address.AddressFamily == AddressFamily.InterNetwork && !g.Address.Equals(IPAddress.Any));
            foreach (var ip in about.UnicastAddresses.Select(a => a.Address).Where(a => a.AddressFamily == AddressFamily.InterNetwork))
            {
                var p = ip.GetAddressBytes();
                var tail = p[0] == 100 && p[1] is >= 64 and <= 127;
                // 没有网关的多半是虚拟机和 WSL 自己的网，手机到不了
                if (!YuanqueApi.IsPrivate(ip.ToString()) || (!routed && !tail)) continue;
                found.Add((tail ? 1 : 0, ip.ToString()));
            }
        }
        var hosts = found.OrderBy(f => f.Rank).Select(f => f.Host).Distinct().ToList();
        if (computer.All(c => char.IsAsciiLetterOrDigit(c) || c == '-')) hosts.Add(computer.ToLowerInvariant() + ".local");
        return [.. hosts.Select(h => $"http://{h}:{port}")];
    }

    /// <summary>二维码里的内容。</summary>
    public static string PairLink(string code, string name, IEnumerable<string> addresses) =>
        $"yuanque://pair?v=2&code={Uri.EscapeDataString(code)}&name={Uri.EscapeDataString(name)}" + string.Concat(addresses.Select(a => "&at=" + Uri.EscapeDataString(a)));
}
