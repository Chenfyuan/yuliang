using System.Text.Json;
using Yuanque.Host;
using Yuanque.Model;
using Yuanque.Net;
using Yuanque.Parse;
namespace Yuanque.Tests;
public sealed class TmpHost
{
    [Fact]
    public async Task Hold()
    {
        const string T = "/tmp/inter/";
        var root = Directory.CreateTempSubdirectory("yuanque-inter").FullName;
        var home = new Home(root);
        var codex = new Tracked("codex00001", Provider.Codex);
        home.SaveConfig(new() { Accounts = [codex], Offered = [.. Kinds.Programs], Port = 18991 });
        var at = DateTimeOffset.UtcNow.AddMinutes(-20);
        home.Write("history.jsonl", string.Concat(new[] { 30, 36 }.Select((used, i) => JsonSerializer.Serialize(
            new Reading(Provider.Codex, WindowKind.Week, at.AddMinutes(i * 10), Source.CodexAppServer, UsedPercent: used, ResetsAt: at.AddDays(3)) { Account = codex.Id }, Json.Wire) + "\n")));
        using var engine = new Engine(home, Http.Create(null), (_, _) => { }, usage: new(Path.Combine(root, "none"), Path.Combine(root, "none")));
        engine.SharePhones(true);
        Assert.Null(await engine.Invite());
        System.IO.File.WriteAllText(T + "link", engine.Inviting!.Link + "&at=http%3A%2F%2F127.0.0.1%3A" + engine.State.Config.Port);
        async Task Wait(string what) { for (var i = 0; i < 900 && !System.IO.File.Exists(T + what); i++) await Task.Delay(100); }
        await Wait("cut");
        System.IO.File.WriteAllText(T + "phone", string.Join(",", engine.Phones.All.Select(p => $"{p.Name}|{p.Os}|{p.SeenAt is not null}")));
        foreach (var p in engine.Phones.All) engine.Phones.Remove(p.Hash);
        System.IO.File.WriteAllText(T + "gone", "");
        await Wait("end");
        Directory.Delete(root, true);
    }
}
