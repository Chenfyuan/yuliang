using System.Text.Json;
using System.Text.Json.Nodes;
using System.Text.Json.Serialization;
using Yuanque.Host;
using Yuanque.Model;
using Yuanque.Parse;

namespace Yuanque.Net;

/// <summary>同步用的格式，一个字都不能和 docs/同步.md 不一样。只有数字、时间、随机编号和用户自己起的名字。</summary>
public sealed record Device(string Name, string Os, DateTimeOffset? SeenAt = null);

/// <summary>某台电脑上的某个账户在某个钟头的用量。</summary>
public sealed record HourUse(string Account, DateTimeOffset Hour, long Tokens);

/// <summary>电脑推给端的一份。</summary>
public sealed record Push(Device Device, IReadOnlyList<Distant> Accounts, IReadOnlyList<Reading> Readings, IReadOnlyList<HourUse> Usage, IReadOnlyList<RanOut> RanOut);

/// <summary>从端拿到的一份。Accounts 和 Devices 每次都是全的，其余是上次之后变过的。</summary>
public sealed record Pulled(string Name, string Os, string Cursor, IReadOnlyList<Device> Devices, IReadOnlyList<Distant> Accounts, IReadOnlyList<Reading> Readings, IReadOnlyList<HourUse> Usage, IReadOnlyList<RanOut> RanOut);

public static class Wire
{
    private sealed record AccountLine(string Id, Provider Provider, string? Name = null, string? Plan = null, [property: JsonConverter(typeof(AnyTrouble))] Trouble? Trouble = null, string? From = null);

    /// <summary>认不出的原因当成“读不到”。</summary>
    private sealed class AnyTrouble : JsonConverter<Trouble?>
    {
        public override Trouble? Read(ref Utf8JsonReader reader, Type type, JsonSerializerOptions options)
        {
            var text = reader.GetString();
            try { return JsonSerializer.Deserialize<Trouble>($"\"{text}\""); }
            catch (JsonException) { return Model.Trouble.Failed; }
        }

        public override void Write(Utf8JsonWriter writer, Trouble? value, JsonSerializerOptions options) => JsonSerializer.Serialize(writer, value!.Value, options);
    }

    public static string Write(Push push) => new JsonObject
    {
        ["device"] = Node(push.Device),
        ["accounts"] = Accounts(push.Accounts, false),
        ["readings"] = Lines(push.Readings),
        ["usage"] = Lines(push.Usage),
        ["ranOut"] = Lines(push.RanOut),
    }.ToJsonString(Json.Wire);

    public static string Write(Pulled state) => new JsonObject
    {
        ["name"] = state.Name,
        ["os"] = state.Os,
        ["cursor"] = state.Cursor,
        ["devices"] = new JsonArray([.. state.Devices.Select(Node)]),
        ["accounts"] = Accounts(state.Accounts, true),
        ["readings"] = Lines(state.Readings),
        ["usage"] = Lines(state.Usage),
        ["ranOut"] = Lines(state.RanOut),
    }.ToJsonString(Json.Wire);

    private static JsonNode? Node<T>(T item) => JsonSerializer.SerializeToNode(item, Json.Wire);

    private static JsonArray Accounts(IEnumerable<Distant> accounts, bool from) =>
        new([.. accounts.Select(a => Node(new AccountLine(a.Id, a.Who.Provider, a.Who.Name == "" ? null : a.Who.Name, a.Plan, a.Trouble, from ? a.From : null)))]);

    /// <summary>属于哪个工具看账户就知道，不再写一遍。</summary>
    private static JsonArray Lines<T>(IEnumerable<T> items) => new([.. items.Select(i =>
    {
        var line = Node(i);
        (line as JsonObject)?.Remove("provider");
        return line;
    })]);

    /// <summary>端可能比这台电脑新：认不出的只跳过那一条。整份都不是这个格式时返回 null。</summary>
    public static Pulled? Read(string json)
    {
        if (Json.Object(json) is not { } root || root.Str("cursor") is not { } cursor) return null;
        var accounts = Items<AccountLine>(root, "accounts").Where(a => a.Id is { Length: > 0 }).ToList();
        var tools = new Dictionary<string, Provider>();
        foreach (var a in accounts) tools[a.Id] = a.Provider;
        return new(root.Str("name") ?? "", root.Str("os") ?? "", cursor, Items<Device>(root, "devices").ToList(),
            accounts.Select(a => new Distant(a.Id, new(a.Provider, a.Name ?? ""), a.From ?? "", a.Plan, a.Trouble)).ToList(),
            Items<Reading>(root, "readings").Where(r => r.Account is { } id && tools.ContainsKey(id)).Select(r => r with { Provider = tools[r.Account!] }).ToList(),
            Items<HourUse>(root, "usage").Where(u => u.Account is { } id && tools.ContainsKey(id)).ToList(),
            Items<RanOut>(root, "ranOut").Where(r => r.Account is { } id && tools.ContainsKey(id)).Select(r => r with { Provider = tools[r.Account!] }).ToList());
    }

    private static IEnumerable<T> Items<T>(JsonObject root, string name) where T : class
    {
        foreach (var node in root[name] as JsonArray ?? [])
        {
            T? item = null;
            try { item = node.Deserialize<T>(Json.Wire); }
            catch (JsonException) { /* 认不出 */ }
            if (item is not null) yield return item;
        }
    }
}
