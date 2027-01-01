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
        HttpRequestException { HttpRequestError: HttpRequestError.NameResolutionError } => "找不到这个地址",
        HttpRequestException { HttpRequestError: HttpRequestError.ConnectionError } => "连不上",
        HttpRequestException { HttpRequestError: HttpRequestError.SecureConnectionError } => "证书有问题，没有连接",
        TaskCanceledException or TimeoutException => "连接超时",
        JsonException => "返回的内容认不出来",
        _ => "连接失败",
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
        return Wire.Read(await response.Content.ReadAsStringAsync()) ?? throw new JsonException("返回的内容认不出来");
    }

    /// <summary>给手机连后端用的配对码。</summary>
    public async Task<string> Pair()
    {
        using var request = Http.Request(HttpMethod.Post, $"{_base}/v2/pair", token);
        using var response = await http.SendAsync(request);
        Check(response);
        return Json.Object(await response.Content.ReadAsStringAsync()).Str("code") ?? throw new JsonException("返回的内容认不出来");
    }

    private static void Check(HttpResponseMessage response)
    {
        if (response.IsSuccessStatusCode) return;
        throw new ApiException((int)response.StatusCode, response.StatusCode switch
        {
            HttpStatusCode.Unauthorized or HttpStatusCode.Forbidden => "令牌不对，或者已经被吊销",
            HttpStatusCode.NotFound => "这个地址上没有圆缺后端，或者后端太旧，要更新",
            _ => $"后端返回 {(int)response.StatusCode}",
        });
    }

    /// <summary>令牌不能明文走公网：公网地址必须是 https，局域网和 Tailscale 可以用 http。返回 null 表示可用。</summary>
    public static string? ProblemWith(string address)
    {
        if (!Uri.TryCreate(address.Trim(), UriKind.Absolute, out var url) || url.Scheme is not ("http" or "https") || url.Host == "") return "地址要以 https:// 开头";
        return url.Scheme == "https" || IsPrivate(url.Host) ? null : "公网地址要用 https，不然令牌会明文传输";
    }

    private static bool IsPrivate(string host)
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
            if (response.StatusCode == HttpStatusCode.Unauthorized) return Answer.Fail("Key 不对", Trouble.BadKey);
            if (!response.IsSuccessStatusCode) return Answer.Fail($"返回 {(int)response.StatusCode}");
            var reply = await response.Content.ReadAsStringAsync();
            var readings = KeyedServices.Parse(account.Provider, reply, account.Global, DateTimeOffset.UtcNow);
            if (readings.Count > 0) return new(readings);
            if (KeyedServices.IsBadKey(account.Provider, reply)) return Answer.Fail(account.Provider == Provider.MiniMax ? "Key 不对，要填套餐的订阅 Key" : "Key 不对", Trouble.BadKey);
            return account.Provider == Provider.OpenRouter ? Answer.Fail("这个 Key 没设额度上限，查不到余额", Trouble.NoPlan) : Answer.Fail("返回的内容里没有额度");
        }
        catch (Exception e) when (e is HttpRequestException or TaskCanceledException or TimeoutException or IOException) { return Answer.Fail(Http.Explain(e)); }
    }
}
