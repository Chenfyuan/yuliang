using System.Net;
using System.Net.Http.Headers;
using System.Net.Http.Json;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using Yuanque.Host;
using Yuanque.Model;
using Yuanque.Net;
using Yuanque.Parse;

namespace Yuanque.Tests;

/// <summary>电脑自己当端：手机扫码、来拿数据、断开。</summary>
public sealed class PhoneTests : IDisposable
{
    private readonly string _root = Directory.CreateTempSubdirectory("yuanque-phone").FullName;
    private readonly Home _home;
    private readonly HttpClient _phone = new();

    public PhoneTests() => _home = new(_root);

    public void Dispose()
    {
        _phone.Dispose();
        Directory.Delete(_root, recursive: true);
    }

    private static Tracked Codex { get; } = new("codex00001", Provider.Codex);

    /// <summary>一台只跟踪 Codex 的电脑，没有真的程序。</summary>
    private Engine Computer(HttpMessageHandler? web = null)
    {
        if (!System.IO.File.Exists(_home.File("history.jsonl")))
        {
            _home.SaveConfig(new() { Accounts = [Codex], Offered = [.. Kinds.Programs], Port = FreePort() });
            var at = DateTimeOffset.UtcNow.AddMinutes(-20);
            _home.Write("history.jsonl", string.Concat(new[] { 30, 36 }.Select((used, i) => JsonSerializer.Serialize(
                new Reading(Provider.Codex, WindowKind.Week, at.AddMinutes(i * 10), Source.CodexAppServer, UsedPercent: used, ResetsAt: at.AddDays(3)) { Account = Codex.Id }, Json.Wire) + "\n")));
        }
        return new(_home, Http.Create(web), (_, _) => { }, usage: new(Path.Combine(_root, "none"), Path.Combine(_root, "none")));
    }

    private static int FreePort()
    {
        using var probe = new TcpListener(IPAddress.Loopback, 0);
        probe.Start();
        return ((IPEndPoint)probe.LocalEndpoint).Port;
    }

    private async Task<(HttpStatusCode Status, string Body)> Call(Engine engine, HttpMethod method, string path, string? token = null, object? body = null)
    {
        using var request = new HttpRequestMessage(method, $"http://127.0.0.1:{engine.State.Config.Port}{path}");
        if (token is not null) request.Headers.Authorization = new AuthenticationHeaderValue("Bearer", token);
        if (body is not null) request.Content = JsonContent.Create(body);
        using var response = await _phone.SendAsync(request);
        return (response.StatusCode, await response.Content.ReadAsStringAsync());
    }

    private async Task<string> Pair(Engine engine, string name)
    {
        Assert.Null(await engine.Invite());
        var (status, body) = await Call(engine, HttpMethod.Post, "/v2/pair/claim", body: new { code = engine.Inviting!.Pair.Code, name, os = "android" });
        Assert.Equal(HttpStatusCode.OK, status);
        Assert.Equal("phone", (string?)JsonDocument.Parse(body).RootElement.GetProperty("for").GetString());
        return JsonDocument.Parse(body).RootElement.GetProperty("token").GetString()!;
    }

    [Fact]
    public async Task PhoneScansReadsAndIsDisconnected()
    {
        string token;
        using (var engine = Computer())
        {
            // 默认是关的：不听，也要不到码
            Assert.Null(await engine.Invite());
            Assert.Null(engine.Inviting);
            await Assert.ThrowsAsync<HttpRequestException>(() => Call(engine, HttpMethod.Get, "/healthz"));

            engine.SharePhones(true);
            Assert.Equal((HttpStatusCode.OK, "ok"), await Call(engine, HttpMethod.Get, "/healthz"));
            Assert.Equal(HttpStatusCode.Unauthorized, (await Call(engine, HttpMethod.Get, "/v2/state")).Status);
            Assert.Equal(HttpStatusCode.Unauthorized, (await Call(engine, HttpMethod.Get, "/v2/state", "yq_guess")).Status);

            Assert.Null(await engine.Invite());
            var link = engine.Inviting!.Link;
            Assert.StartsWith($"yuanque://pair?v=2&code={engine.Inviting.Pair.Code}&name=", link);
            Assert.All(engine.Inviting.Addresses, a => Assert.Null(YuanqueApi.ProblemWith(a)));

            token = await Pair(engine, "  我的\n手机 ");
            Assert.Null(engine.Inviting);
            var phone = Assert.Single(engine.Phones.All);
            Assert.Equal(("我的手机", "android"), (phone.Name, phone.Os));
            Assert.DoesNotContain(token, System.IO.File.ReadAllText(_home.File(Phones.File)));

            var all = Wire.Read((await Call(engine, HttpMethod.Get, "/v2/state", token)).Body)!;
            Assert.Equal(Engine.Computer.Name, all.Name);
            Assert.Equal((Codex.Id, Engine.Computer.Name), (Assert.Single(all.Accounts).Id, all.Accounts[0].From));
            Assert.Equal([30.0, 36.0], all.Readings.Select(r => r.UsedPercent!.Value));
            var later = Wire.Read((await Call(engine, HttpMethod.Get, "/v2/state?after=" + Uri.EscapeDataString(all.Cursor), token)).Body)!;
            Assert.Empty(later.Readings);
            Assert.Single(later.Accounts);

            // 手机只能看
            Assert.Equal(HttpStatusCode.Forbidden, (await Call(engine, HttpMethod.Post, "/v2/push", token, new { })).Status);
            Assert.Equal(HttpStatusCode.Forbidden, (await Call(engine, HttpMethod.Post, "/v2/pair", token)).Status);
            Assert.Equal(HttpStatusCode.NotFound, (await Call(engine, HttpMethod.Get, "/v2/other", token)).Status);
        }

        // 重新打开后端口不变，手机不用再扫；旧游标认不出，给全部
        using (var engine = Computer())
        {
            engine.SharePhones(true);
            Assert.Equal(2, Wire.Read((await Call(engine, HttpMethod.Get, "/v2/state?after=zzz%3A4", token)).Body)!.Readings.Count);
            engine.Phones.Remove(engine.Phones.All[0].Hash);
            Assert.Equal(HttpStatusCode.Unauthorized, (await Call(engine, HttpMethod.Get, "/v2/state", token)).Status);
            engine.SharePhones(false);
            await Assert.ThrowsAsync<HttpRequestException>(() => Call(engine, HttpMethod.Get, "/healthz"));
        }
    }

    private sealed class OwnServer : HttpMessageHandler
    {
        protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken stop) => Task.FromResult(new HttpResponseMessage
        {
            Content = new StringContent(request.RequestUri!.AbsolutePath switch
            {
                "/v2/pair/claim" => """{"token":"t","for":"computer"}""",
                "/v2/pair" => $$"""{"code":"K7QMR2XW9D","expiresAt":"{{DateTimeOffset.UtcNow.AddMinutes(10):O}}"}""",
                _ => """{"name":"q","os":"server","cursor":"c","accounts":[],"readings":[]}""",
            }),
        });
    }

    /// <summary>有自己的后端时，手机直接连后端，这台电脑不再听。</summary>
    [Fact]
    public async Task PhonesGoToYourOwnServerWhenThereIsOne()
    {
        using var engine = Computer(new OwnServer());
        engine.SharePhones(true);
        Assert.Null(await engine.Invite());
        Assert.Null(await engine.SaveServer("https://q.example.com", "ABCDEFGHJK"));
        Assert.Null(engine.Inviting);
        await Assert.ThrowsAsync<HttpRequestException>(() => Call(engine, HttpMethod.Get, "/healthz"));
        Assert.Null(await engine.Invite());
        Assert.Equal(("K7QMR2XW9D", "https://q.example.com"), (engine.Inviting!.Pair.Code, Assert.Single(engine.Inviting.Addresses)));
        Assert.EndsWith("&at=https%3A%2F%2Fq.example.com", engine.Inviting.Link);

        // 不用后端了，又由这台电脑自己来
        Assert.Null(await engine.SaveServer("", ""));
        Assert.Null(engine.Inviting);
        Assert.Equal(HttpStatusCode.OK, (await Call(engine, HttpMethod.Get, "/healthz")).Status);
    }

    [Fact]
    public void CodesExpireAndGiveUpAfterFiveGuesses()
    {
        var now = DateTimeOffset.UtcNow;
        var phones = new Phones(_home, () => now);
        Assert.Null(phones.Claim("K7QMR2XW9D", "a", "ios"));
        var code = phones.NewCode().Code;
        Assert.Matches("^[A-HJ-NP-Z2-9]{10}$", code);
        now = now.AddMinutes(11);
        Assert.Null(phones.Claim(code, "a", "ios"));

        code = phones.NewCode().Code;
        for (var i = 0; i < 4; i++) Assert.Null(phones.Claim("AAAAAAAAAA", "a", "ios"));
        Assert.NotNull(phones.Claim($" {code[..5].ToLowerInvariant()}-{code[5..]}", "a", "ios"));
        Assert.Null(phones.Claim(code, "b", "ios"));

        code = phones.NewCode().Code;
        for (var i = 0; i < 5; i++) Assert.Null(phones.Claim("AAAAAAAAAA", "a", "ios"));
        Assert.Null(phones.Claim(code, "a", "ios"));
        Assert.Single(new Phones(_home).All);
    }

    [Fact]
    public void ShareGivesOnlyWhatChanged()
    {
        var (share, now) = (new Share(), DateTimeOffset.UtcNow);
        var hour = new DateTimeOffset(now.Year, now.Month, now.Day, now.Hour, 0, 0, TimeSpan.Zero);
        Distant[] accounts = [new(Codex.Id, Codex.Who, "pc")];
        var old = new Reading(Provider.Codex, WindowKind.Week, now.AddHours(-1), Source.CodexLog, UsedPercent: 1) { Account = Codex.Id };
        Pulled Ask(string? after) => share.State(after, Engine.Computer, accounts, [old], []);
        share.Use([new(Codex.Id, hour, 500)]);
        var first = Ask(null);
        Assert.Equal((1, 1), (first.Readings.Count, first.Usage.Count));
        share.Use([new(Codex.Id, hour, 500)]);
        Assert.Empty(Ask(first.Cursor).Usage);
        share.Use([new(Codex.Id, hour, 700)]);
        share.Add([old with { ObservedAt = now, UsedPercent = 2 }]);
        var second = Ask(first.Cursor);
        Assert.Equal((2.0, 700L), (Assert.Single(second.Readings).UsedPercent!.Value, Assert.Single(second.Usage).Tokens));
        var third = Ask(second.Cursor);
        Assert.Empty(third.Readings);
        Assert.Empty(third.Usage);
    }

    [Theory]
    [InlineData("192.168.1.5", true)]
    [InlineData("10.0.0.2", true)]
    [InlineData("172.20.10.3", true)]
    [InlineData("100.101.2.3", true)]
    [InlineData("127.0.0.1", true)]
    [InlineData("8.8.8.8", false)]
    [InlineData("172.32.0.1", false)]
    [InlineData("100.128.0.1", false)]
    public void OnlyAnswersNearbyDevices(string from, bool near) => Assert.Equal(near, Endpoint.IsNear(IPAddress.Parse(from)));

    /// <summary>乱来的请求不能让它停下。</summary>
    [Fact]
    public async Task SurvivesBrokenRequests()
    {
        using var endpoint = new Endpoint(_ => new(200, "ok"));
        endpoint.Start(0, IPAddress.Loopback);
        foreach (var junk in new[] { "", "hello\r\n\r\n", "GET / HTTP/1.1\r\nContent-Length: 99999999\r\n\r\n", "GET / HTTP/1.1\r\nContent-Length: -1\r\n\r\n", "POST / HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\nzz\r\n\r\n", new string('x', 20_000) })
        {
            using var client = new TcpClient();
            await client.ConnectAsync(IPAddress.Loopback, endpoint.Port);
            var stream = client.GetStream();
            try
            {
                await stream.WriteAsync(Encoding.ASCII.GetBytes(junk));
                client.Client.Shutdown(SocketShutdown.Send);
                Assert.DoesNotContain("200", await new StreamReader(stream).ReadToEndAsync());
            }
            catch (IOException) { /* 没读完就断了也行 */ }
            catch (SocketException) { }
        }
        Assert.Equal("ok", await _phone.GetStringAsync($"http://127.0.0.1:{endpoint.Port}/"));

        // 端口被占了就换一个
        using var other = new Endpoint(_ => new(200, "other"));
        other.Start(endpoint.Port, IPAddress.Loopback);
        Assert.NotEqual(endpoint.Port, other.Port);
        Assert.Equal("other", await _phone.GetStringAsync($"http://127.0.0.1:{other.Port}/"));
    }

    /// <summary>1 到 25 号、8 种花样都拿 OpenCV 扫过，内容对得上。这里记下那时画的，改坏了会发现。</summary>
    [Fact]
    public void DrawsQrCodes()
    {
        var drawn = new StringBuilder();
        foreach (var length in new[] { 1, 14, 15, 26, 42, 62, 84, 106, 122, 152, 180, 213, 251, 287, 331, 362, 412, 450, 504, 560, 624, 666, 711, 779, 857, 911, 997 })
            for (var mask = -1; mask < 8; mask++)
            {
                var said = string.Concat(Enumerable.Range(0, length).Select(i => (char)('!' + (i * 7 + length) % 90)));
                var qr = Qr.Of(said, mask < 0 ? null : mask);
                var rows = string.Join("\n", Enumerable.Range(0, qr.Size).Select(y => string.Concat(Enumerable.Range(0, qr.Size).Select(x => qr[x, y] ? '1' : '0'))));
                drawn.Append(rows).Append('\n');
                if (Environment.GetEnvironmentVariable("YUANQUE_QR") is { } folder) System.IO.File.WriteAllText(Path.Combine(folder, $"{length}-{mask}.txt"), said + "\n" + rows);
            }
        Assert.Equal("07821bdc844d0d96a455101ff5ce51a8931714bcaabf309761e384fa831d563b", Convert.ToHexStringLower(SHA256.HashData(Encoding.ASCII.GetBytes(drawn.ToString()))));
        Assert.Equal(25, Qr.Of(new string('a', 997)).Version);
        Assert.Throws<ArgumentException>(() => Qr.Of(new string('a', 998)));
    }
}
