using System.Text.Json;
using Yuanque.Model;
using Yuanque.Parse;

namespace Yuanque.Host;

/// <summary>某个额度用完过一次。读数只留 9 天，这个留着，用量页看 30 天时才数得清。</summary>
/// <param name="Provider">2.0 存的只有它，没有账户的编号。</param>
public sealed record RanOut(Provider Provider, WindowKind Window, DateTimeOffset At, DateTimeOffset? ResetsAt = null)
{
    public const string File = "ran-out.jsonl";

    public string? Account { get; init; }

    public static IEnumerable<RanOut> Load(Home home) => (home.Read(File) ?? "").Split('\n').Select(Parse).OfType<RanOut>();

    private static RanOut? Parse(string line)
    {
        try { return line.Length > 1 ? JsonSerializer.Deserialize<RanOut>(line, Json.Wire) : null; }
        catch (JsonException) { return null; }
    }

    /// <summary>从读数里找：已用比例第一次到 100% 的那几条。</summary>
    public static IEnumerable<RanOut> In(IEnumerable<Reading> readings) =>
        readings.Where(r => r.UsedShare >= 100).Select(r => new RanOut(r.Provider, r.Window, r.ObservedAt, r.ResetsAt) { Account = r.Account });

    /// <summary>同一个账户、同一个窗口里的合成一次。</summary>
    public static List<RanOut> Join(IEnumerable<RanOut> items)
    {
        var once = new List<RanOut>();
        foreach (var item in items.OrderBy(i => i.At))
            if (!once.Any(o => o.Account == item.Account && o.Provider == item.Provider && o.Window == item.Window && Same(o, item))) once.Add(item);
        return once;
    }

    private static bool Same(RanOut a, RanOut b) => a.ResetsAt is { } x ? b.At <= x || (b.ResetsAt - x)?.Duration() < TimeSpan.FromMinutes(10) : b.At - a.At < TimeSpan.FromHours(1);
}
