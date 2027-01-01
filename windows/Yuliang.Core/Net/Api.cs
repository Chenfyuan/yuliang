using System.Net;
using System.Net.Http.Headers;
using System.Net.Http.Json;
using System.Text.Json;
using Yuliang.Model;
using Yuliang.Parse;

namespace Yuliang.Net;

public sealed class ApiException(int status, string message) : Exception(message)
{
    public int Status { get; } = status;
}

/// <summary>电脑推给后端的内容：只有数字，没有登录令牌、会话内容或文件路径。</summary>
public sealed record PushRequest(IReadOnlyList<Reading> Readings);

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
public sealed class YuliangApi(HttpClient http, string address, string token)
{
    private readonly string _base = address.Trim().TrimEnd('/');

    public async Task Push(IReadOnlyList<Reading> readings)
    {
        using var request = Http.Request(HttpMethod.Post, $"{_base}/v1/readings", token);
        request.Content = JsonContent.Create(new PushRequest(readings), options: Json.Wire);
        using var response = await http.SendAsync(request);
        Check(response);
    }

    public async Task<List<Reading>> Readings(DateTimeOffset? since = null)
    {
        var query = since is { } s ? "?since=" + Uri.EscapeDataString(s.UtcDateTime.ToString("yyyy-MM-dd'T'HH:mm:ss.fff'Z'")) : "";
        using var request = Http.Request(HttpMethod.Get, $"{_base}/v1/readings{query}", token);
        using var response = await http.SendAsync(request);
        Check(response);
        // 手机或后端可能比这台电脑新，认不出的读数跳过，不影响其他的
        var items = await response.Content.ReadFromJsonAsync<List<JsonElement>>(Json.Wire) ?? [];
        return items.Select(i => Json.ReadingOf(i.GetRawText())).OfType<Reading>().ToList();
    }

    private static void Check(HttpResponseMessage response)
    {
        if (response.IsSuccessStatusCode) return;
        throw new ApiException((int)response.StatusCode, response.StatusCode switch
        {
            HttpStatusCode.Unauthorized or HttpStatusCode.Forbidden => "令牌不对，或者已经被吊销",
            HttpStatusCode.NotFound => "这个地址上没有余量后端",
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

/// <summary>两家按量付费服务的官方余额接口。Key 只发给它自己的服务商。</summary>
public sealed class BalanceApi(HttpClient http)
{
    public async Task<List<Reading>> OpenRouter(string key) => Balances.ParseOpenRouter(await Fetch("https://openrouter.ai/api/v1/key", key), DateTimeOffset.UtcNow);

    public async Task<List<Reading>> DeepSeek(string key) => Balances.ParseDeepSeek(await Fetch("https://api.deepseek.com/user/balance", key), DateTimeOffset.UtcNow);

    private async Task<string> Fetch(string url, string key)
    {
        using var request = Http.Request(HttpMethod.Get, url, key);
        using var response = await http.SendAsync(request);
        if (!response.IsSuccessStatusCode) throw new ApiException((int)response.StatusCode, response.StatusCode == HttpStatusCode.Unauthorized ? "Key 不对" : $"返回 {(int)response.StatusCode}");
        return await response.Content.ReadAsStringAsync();
    }
}
