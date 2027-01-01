using System.Text.Json.Serialization;
using Yuanque.Model;

namespace Yuanque.Forecasts;

/// <param name="Level">80 是快用完了（大约还能用 1 小时），95 是只剩 5%，100 是用完了，0 表示额度回来了。</param>
public sealed record Alert([property: JsonPropertyName("provider")] Who Who, WindowKind Window, int Level, DateTimeOffset? ResetsAt);

/// <summary>记住每个窗口已经提醒到哪一档，同一档只提醒一次。</summary>
public sealed record AlertMemory(IReadOnlyList<Alert> Entries)
{
    public static readonly AlertMemory None = new([]);
}

public static class AlertEngine
{
    public const int Soon = 80, Low = 95, Gone = 100, Back = 0;

    /// <summary>刚开始用时速度忽高忽低，剩得还多就先不说。</summary>
    private const double SoonBelow = 50;

    public static (AlertMemory Memory, List<Alert> Fired) Evaluate(AlertMemory memory, IEnumerable<ToolState> tools, DateTimeOffset now)
    {
        var fired = new List<Alert>();
        var entries = memory.Entries.ToDictionary(e => (e.Who, e.Window));
        foreach (var tool in tools)
            foreach (var window in tool.Windows)
            {
                if (window.LeftPercent is not { } left) continue;
                var key = (tool.Who, window.Kind);
                if (entries.TryGetValue(key, out var known) && HasReset(known, window, left, now))
                {
                    // 只有用完过才值得说一声“回来了”
                    if (known.Level >= Gone) fired.Add(new(tool.Who, window.Kind, Back, null));
                    entries.Remove(key);
                    known = null;
                }
                var level = LevelOf(window, left, now);
                if (level <= (known?.Level ?? 0)) continue;
                entries[key] = new(tool.Who, window.Kind, level, window.ResetsAt);
                fired.Add(entries[key]);
            }
        return (new(entries.Values.ToList()), fired);
    }

    private static int LevelOf(WindowState window, double left, DateTimeOffset now) =>
        left <= 0 ? Gone : left <= 5 ? Low
        : window.Forecast is { Outlook: Outlook.RunsOut, RunsOutAt: { } at } && at - now <= TimeSpan.FromHours(1) && left <= SoonBelow ? Soon : 0;

    private static bool HasReset(Alert known, WindowState window, double left, DateTimeOffset now)
    {
        if (known.ResetsAt is not { } old) return left > 20;
        return old <= now || window.ResetsAt - old > TimeSpan.FromMinutes(10) || (window.ResetsAt is null && left > 20);
    }

    /// <summary>通知的标题和正文。</summary>
    public static (string Title, string Text) Describe(Alert alert, Overview overview, DateTimeOffset now, TimeZoneInfo? zone = null)
    {
        var name = ("name", alert.Who.Full);
        var quota = alert.Window.Quota();
        var window = overview.Tools.FirstOrDefault(t => t.Who == alert.Who)?.Windows.FirstOrDefault(w => w.Kind == alert.Window);
        var back = alert.ResetsAt > now ? Format.Resets(alert.ResetsAt.Value, now, zone) : "";
        string Switch(string key) => overview.Advice.SwitchTo is { } to && to != alert.Who ? Words.Say(key, ("name", to.Full)) : "";
        switch (alert.Level)
        {
            case Back: return (Words.Say("alert.back.title", name), Words.Say("alert.back.text", ("quota", quota)));
            case Gone: return (Words.Say("alert.out.title", name), Words.Sentences(Words.Clauses(Words.Say("alert.usedUp", ("quota", quota)), back), Switch("alert.switchNow")));
        }
        // 两次读数之间可能一下跳过好几个点，通知里写真实的剩余，不写档位
        var left = Format.Percent(window?.LeftPercent ?? 100 - alert.Level);
        var fate = window?.Forecast is { Outlook: Outlook.RunsOut, RunsOutAt: { } at } ? Words.Say("alert.pace", ("runsOut", Format.RunsOut(at, now, zone))) : "";
        return (alert.Level == Low ? Words.Say("alert.low.title", name, ("left", left)) : Words.Say("alert.soon.title", name),
            Words.Sentences(Words.Clauses(Words.Say("alert.left", ("quota", quota), ("left", left)), fate, back), Switch("alert.switchBetween")));
    }
}
