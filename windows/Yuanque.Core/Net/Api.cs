using System.Globalization;
using System.Net;
using System.Net.Http.Headers;
using System.Text.Json;
using Yuanque.Host;
using Yuanque.Model;
using Yuanque.Parse;

namespace Yuanque.Net;

public sealed class ApiException(int status, string message) : Exception(message)
{
    public int Status { get; } = status;
}

public static class Http
{
    public static HttpClient Create(HttpMessageHandler? handler = null) =>
        new(handler ?? new SocketsHttpHandler { AllowAutoRedirect = false, ConnectTimeout = TimeSpan.FromSeconds(10), PooledConnectionLifetime = TimeSpan.FromMinutes(10) }) { Timeout = TimeSpan.FromSeconds(20) };

    internal static HttpRequestMessage Request(HttpMethod method, string url, string token) =>
        new(method, url) { Headers = { Authorization = new AuthenticationHeaderValue("Bearer", token) } };

    /// <summary>把网络错误说成人话。</summary>
    public static string Explain(Exception e) => e switch
    {
        ApiException => e.Message,
        HttpRequestException { HttpRequestError: HttpRequestError.NameResolutionError } => Words.Say("net.noHost"),
        HttpRequestException { HttpRequestError: HttpRequestError.ConnectionError } => Words.Say("net.noConnection"),
        HttpRequestException { HttpRequestError: HttpRequestError.SecureConnectionError } => Words.Say("net.badCertificate"),
        TaskCanceledException or TimeoutException => Words.Say("net.timeout"),
        JsonException => Words.Say("net.unreadable"),
        _ => Words.Say("net.failed"),
    };
}

/// <summary>自己的后端。</summary>
public sealed class YuanqueApi(HttpClient http, string address, string token)
{
    private readonly string _base = address.Trim().TrimEnd('/');

    public async Task Push(Push push)
    {
        using var request = Http.Request(HttpMethod.Post, $"{_base}/v2/push", token);
        request.Content = new StringContent(Wire.Write(push), System.Text.Encoding.UTF8, "application/json");
        using var response = await http.SendAsync(request);
        Check(response);
    }

    /// <param name="after">上次拿到的游标，第一次是空的。</param>
    public async Task<Pulled> State(string? after = null)
    {
        using var request = Http.Request(HttpMethod.Get, $"{_base}/v2/state{(after is null ? "" : "?after=" + Uri.EscapeDataString(after))}", token);
        using var response = await http.SendAsync(request);
        Check(response);
        return Wire.Read(await response.Content.ReadAsStringAsync()) ?? throw new JsonException(Words.Say("net.unreadable"));
    }

    /// <summary>用配对码换这台电脑自己的令牌。</summary>
    public static async Task<string> Claim(HttpClient http, string address, string code, Device device)
    {
        var body = JsonSerializer.Serialize(new { code = string.Concat(code.Where(char.IsAsciiLetterOrDigit)).ToUpperInvariant(), name = device.Name, os = device.Os }, Json.Wire);
        using var content = new StringContent(body, System.Text.Encoding.UTF8, "application/json");
        using var response = await http.PostAsync($"{address.Trim().TrimEnd('/')}/v2/pair/claim", content);
        if (response.StatusCode is HttpStatusCode.Gone or HttpStatusCode.BadRequest) throw new ApiException((int)response.StatusCode, Words.Say("server.code.wrong"));
        Check(response);
        return Json.Object(await response.Content.ReadAsStringAsync()).Str("token") ?? throw new JsonException(Words.Say("net.unreadable"));
    }

    /// <summary>给手机连后端用的配对码。</summary>
    public async Task<PairCode> Pair()
    {
        using var request = Http.Request(HttpMethod.Post, $"{_base}/v2/pair", token);
        using var response = await http.SendAsync(request);
        Check(response);
        var said = Json.Object(await response.Content.ReadAsStringAsync());
        if (said.Str("code") is not { } code) throw new JsonException(Words.Say("net.unreadable"));
        return new(code, DateTimeOffset.TryParse(said.Str("expiresAt"), CultureInfo.InvariantCulture, DateTimeStyles.AssumeUniversal, out var until) ? until : DateTimeOffset.UtcNow.AddMinutes(10));
    }

    private static void Check(HttpResponseMessage response)
    {
        if (response.IsSuccessStatusCode) return;
        throw new ApiException((int)response.StatusCode, response.StatusCode switch
        {
            HttpStatusCode.Unauthorized or HttpStatusCode.Forbidden => Words.Say("server.error.disconnected"),
            HttpStatusCode.NotFound => Words.Say("server.error.notFound"),
            _ => Words.Say("server.error.status", ("status", (int)response.StatusCode)),
        });
    }

    /// <summary>令牌不能明文走公网：公网地址必须是 https，局域网和 Tailscale 可以用 http。返回 null 表示可用。</summary>
    public static string? ProblemWith(string address)
    {
        if (!Uri.TryCreate(address.Trim(), UriKind.Absolute, out var url) || url.Scheme is not ("http" or "https") || url.Host == "") return Words.Say("server.address.invalid");
        return url.Scheme == "https" || IsPrivate(url.Host) ? null : Words.Say("server.address.public");
    }

    internal static bool IsPrivate(string host)
    {
        if (host == "localhost" || host.EndsWith(".ts.net", StringComparison.OrdinalIgnoreCase) || host.EndsWith(".local", StringComparison.OrdinalIgnoreCase)) return true;
        if (!IPAddress.TryParse(host, out var ip) || ip.AddressFamily != System.Net.Sockets.AddressFamily.InterNetwork) return false;
        var p = ip.GetAddressBytes();
        return p[0] is 10 or 127 || (p[0] == 192 && p[1] == 168) || (p[0] == 172 && p[1] is >= 16 and <= 31) || (p[0] == 100 && p[1] is >= 64 and <= 127);
    }
}

/// <summary>填 Key 查的服务。Key 只发给它自己的服务商。</summary>
public sealed class KeyedApi(HttpClient http)
{
    public async Task<Answer> Ask(Tracked account, string key)
    {
        try
        {
            using var request = Http.Request(HttpMethod.Get, KeyedServices.Address(account.Provider, account.Global), key);
            using var response = await http.SendAsync(request);
            if (response.StatusCode == HttpStatusCode.Unauthorized) return Answer.Fail(Words.Say("key.bad"), Trouble.BadKey);
            if (!response.IsSuccessStatusCode) return Answer.Fail(Words.Say("net.status", ("status", (int)response.StatusCode)));
            var reply = await response.Content.ReadAsStringAsync();
            var readings = KeyedServices.Parse(account.Provider, reply, account.Global, DateTimeOffset.UtcNow);
            if (readings.Count > 0) return new(readings);
            if (KeyedServices.IsBadKey(account.Provider, reply)) return Answer.Fail(account.Provider == Provider.MiniMax ? Words.Say("key.badMiniMax") : Words.Say("key.bad"), Trouble.BadKey);
            return account.Provider == Provider.OpenRouter ? Answer.Fail(Words.Say("key.noLimit"), Trouble.NoPlan) : Answer.Fail(Words.Say("net.noQuota"));
        }
        catch (Exception e) when (e is HttpRequestException or TaskCanceledException or TimeoutException or IOException) { return Answer.Fail(Http.Explain(e)); }
    }
}
