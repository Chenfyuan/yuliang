using System.Runtime.CompilerServices;
using System.Text;
using System.Text.Encodings.Web;
using System.Text.Json;
using System.Text.Json.Nodes;
using Yuanque.Forecasts;
using Yuanque.Host;
using Yuanque.Parse;

namespace Yuanque.Tests;

/// <summary>
/// docs/cases 里的用例，五个平台都用同一份，算出来、写出来要一样。
/// 改了算法或者说法，带上 YUANQUE_WRITE_CASES=1 跑一遍会重写 expect，改了哪些在差异里看得到。
/// </summary>
public class CaseTests
{
    private static readonly string Folder = Path.GetFullPath(Path.Combine(Here(), "..", "..", "docs", "cases"));
    private static readonly JsonSerializerOptions Plain = new(Json.Wire) { Encoder = JavaScriptEncoder.UnsafeRelaxedJsonEscaping };

    private static string Here([CallerFilePath] string path = "") => Path.GetDirectoryName(path)!;

    [Fact]
    public void Overviews() => Run("overview.json", (c, zone) =>
    {
        var now = Time(c, "now");
        var o = Overview.From(Parties(c), now);
        var timeline = Timeline.Of(o, now, zone);
        return new JsonObject
        {
            ["accounts"] = List(o.Tools, t => new JsonObject
            {
                ["account"] = t.Who.ToString(), ["tightest"] = Code(t.Tightest!.Kind),
                ["windows"] = List(t.Windows, w => Drop(new JsonObject
                {
                    ["window"] = Code(w.Kind), ["left"] = w.LeftPercent is { } l ? Math.Round(l, 2) : null, ["outlook"] = Snake(w.Forecast.Outlook.ToString()),
                    ["runsOutAt"] = At(w.Forecast.Outlook == Outlook.RunsOut ? w.Forecast.RunsOutAt : null), ["resetsAt"] = At(w.ResetsAt), ["idle"] = w.Idle ? true : null,
                })),
            }),
            ["balances"] = List(o.Balances, b => new JsonObject { ["account"] = b.Who.ToString(), ["amount"] = b.Amount, ["unit"] = b.Unit }),
            ["advice"] = Drop(new JsonObject { ["kind"] = Snake(o.Advice.Kind.ToString()), ["account"] = o.Advice.Tool?.ToString(), ["switchTo"] = o.Advice.SwitchTo?.ToString() }),
            ["headline"] = Both(() => { var h = Headline.Of(o, now, zone); return new JsonArray(h.Title, h.Detail); }),
            ["timeline"] = List(timeline.Lanes, (lane, i) => new JsonObject
            {
                ["account"] = lane.Who.ToString(),
                ["minutes"] = List(lane.Stretches, s => new JsonArray(Code(s.Kind), (int)Math.Round(s.From * 360), (int)Math.Round(s.To * 360))),
                ["spoken"] = Both(() => Timeline.Of(o, now, zone).Lanes[i].Spoken),
            }),
        };
    });

    [Fact]
    public void Alerts() => Run("alerts.json", (c, zone) =>
    {
        var memory = AlertMemory.None;
        return List(c["steps"]!.AsArray(), step =>
        {
            var now = Time(step!, "now");
            var o = Overview.From(Parties(step!), now);
            (memory, var fired) = AlertEngine.Evaluate(memory, o.Readable, now);
            return List(fired, a => new JsonObject
            {
                ["account"] = a.Who.ToString(), ["window"] = Code(a.Window), ["level"] = a.Level switch { AlertEngine.Soon => "SOON", AlertEngine.Low => "LOW", AlertEngine.Gone => "OUT", _ => "BACK" },
                ["says"] = Both(() => { var (title, text) = AlertEngine.Describe(a, o, now, zone); return new JsonArray(title, text); }),
            });
        });
    });

    [Fact]
    public void Histories() => Run("history.json", (c, _) => List(new History(null).Also(h =>
    {
        foreach (var r in c["readings"]!.AsArray()) h.Add(Reading(r!, Provider.ClaudeCode));
    }).All, r => new JsonObject { ["observedAt"] = At(r.ObservedAt), ["usedPercent"] = r.UsedPercent }));

    [Fact]
    public void Formats() => Run("format.json", (c, zone) => Both(() =>
    {
        DateTimeOffset At(string key) => Time(c, key);
        return (string)c["do"]! switch
        {
            "duration" => Format.Duration(TimeSpan.FromMinutes((double)c["minutes"]!)),
            "resets" => Format.Resets(At("at"), At("now"), zone),
            "runsOut" => Format.RunsOut(At("at"), At("now"), zone),
            "usableAgain" => Format.UsableAgain(At("at"), At("now"), zone),
            "past" => Format.Past(At("at"), At("now"), zone),
            "updated" => Format.Ago(At("at"), At("now")),
            "tokens" => Format.Tokens((long)c["n"]!),
            "percent" => Format.Percent((double)c["left"]!) + "%",
            "money" => Format.Money((double)c["amount"]!, (string)c["unit"]!),
            "share" => UsageReport.Tenths((double)c["share"]!),
            "names" => Words.Names(c["names"]!.AsArray().Select(n => (string)n!)),
            "provider" => JsonSerializer.Deserialize<Provider>(c["provider"]!.ToJsonString()).Name(),
            var other => throw new ArgumentException(other),
        };
    }));

    // ---- 读写用例 ----

    private static void Run(string file, Func<JsonNode, TimeZoneInfo, JsonNode> compute)
    {
        var path = Path.Combine(Folder, file);
        var root = JsonNode.Parse(File.ReadAllText(path))!.AsObject();
        var write = Environment.GetEnvironmentVariable("YUANQUE_WRITE_CASES") == "1";
        foreach (var c in root["cases"]!.AsArray())
        {
            var got = compute(c!, Samples.Singapore);
            if (write) c!["expect"] = got;
            else Assert.True(Same(c!["expect"], JsonNode.Parse(got.ToJsonString(Plain))), $"{file}：{c["name"] ?? c["do"]}\n要：{c["expect"]?.ToJsonString(Plain)}\n得：{got.ToJsonString(Plain)}");
        }
        if (write) File.WriteAllText(path, Print(root, 0) + "\n");
    }

    /// <summary>时刻差 1 秒、数字差 0.1 以内算一样。</summary>
    private static bool Same(JsonNode? a, JsonNode? b) => (a, b) switch
    {
        (null, null) => true,
        (JsonObject x, JsonObject y) => x.Count == y.Count && x.All(p => y.TryGetPropertyValue(p.Key, out var v) && Same(p.Value, v)),
        (JsonArray x, JsonArray y) => x.Count == y.Count && x.Zip(y).All(p => Same(p.First, p.Second)),
        (JsonValue x, JsonValue y) when x.GetValueKind() == JsonValueKind.Number && y.GetValueKind() == JsonValueKind.Number => Math.Abs((double)x - (double)y) <= 0.1,
        (JsonValue x, JsonValue y) => x.ToJsonString() == y.ToJsonString()
            || (DateTimeOffset.TryParse((string?)x, out var s) && DateTimeOffset.TryParse((string?)y, out var t) && (s - t).Duration() <= TimeSpan.FromSeconds(1)),
        _ => false,
    };

    /// <summary>短的写在一行里，长的才分行，差异好看。</summary>
    private static string Print(JsonNode? node, int depth)
    {
        var line = node?.ToJsonString(Plain).Replace("\":", "\": ").Replace(",\"", ", \"").Replace("},{", "}, {") ?? "null";
        if (depth > 0 && (line.Length + depth <= 170 || node is JsonValue)) return line;
        var pad = new string(' ', depth + 1);
        var text = new StringBuilder();
        var parts = node is JsonObject o ? o.Select(p => $"{pad}\"{p.Key}\": {Print(p.Value, depth + 1)}") : node!.AsArray().Select(i => pad + Print(i, depth + 1));
        text.Append(node is JsonObject ? "{\n" : "[\n").AppendJoin(",\n", parts).Append('\n').Append(' ', depth).Append(node is JsonObject ? '}' : ']');
        return text.ToString();
    }

    private static IEnumerable<Party> Parties(JsonNode c) => c["accounts"]!.AsArray().Select(a =>
    {
        var provider = JsonSerializer.Deserialize<Provider>(a!["provider"]!.ToJsonString());
        return new Party(new(provider, (string?)a["name"] ?? ""), a["readings"]!.AsArray().Select(r => Reading(r!, provider)).ToList(), (bool?)a["unreadable"] == true);
    });

    private static Reading Reading(JsonNode node, Provider provider)
    {
        var o = node.DeepClone().AsObject();
        o["provider"] = Code(provider);
        o["source"] ??= "OFFICIAL_API";
        return o.Deserialize<Reading>(Json.Wire)!;
    }

    private static DateTimeOffset Time(JsonNode c, string key) => DateTimeOffset.Parse((string)c[key]!, System.Globalization.CultureInfo.InvariantCulture);

    private static JsonObject Both(Func<JsonNode> say)
    {
        Words.Speak(false);
        var zh = say();
        Words.Speak(true);
        var en = say();
        Words.Speak(false);
        return new() { ["zh"] = zh, ["en"] = en };
    }

    private static JsonObject Both(Func<string> say) => Both(() => (JsonNode)say()!);

    private static string Code<T>(T value) => JsonSerializer.Serialize(value, Json.Wire) is ['"', ..] said ? said.Trim('"') : Snake(value!.ToString()!);

    private static string Snake(string name) => string.Concat(name.Select((ch, i) => i > 0 && char.IsUpper(ch) ? "_" + ch : char.ToUpperInvariant(ch).ToString()));

    private static string? At(DateTimeOffset? at) => at?.ToUniversalTime().ToString("yyyy-MM-dd'T'HH:mm:ss.FFF'Z'", System.Globalization.CultureInfo.InvariantCulture);

    private static JsonArray List<T>(IEnumerable<T> items, Func<T, JsonNode?> say) => new([.. items.Select(say)]);

    private static JsonArray List<T>(IEnumerable<T> items, Func<T, int, JsonNode?> say) => new([.. items.Select(say)]);

    private static JsonObject Drop(JsonObject o)
    {
        foreach (var key in o.Where(p => p.Value is null).Select(p => p.Key).ToList()) o.Remove(key);
        return o;
    }
}

internal static class CaseExtensions
{
    public static T Also<T>(this T item, Action<T> act)
    {
        act(item);
        return item;
    }
}
