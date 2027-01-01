using Yuanque.Model;

namespace Yuanque.Forecasts;

/// <summary>概览、托盘面板和托盘提示共用的一句话结论：还能用多久，该换哪个。</summary>
public sealed record Headline(string Title, string Detail, Provider? Tool)
{
    public static Headline Of(Overview overview, DateTimeOffset now, TimeZoneInfo? zone = null)
    {
        var a = overview.Advice;
        var name = a.Tool?.Name() ?? "";
        var lost = overview.Unreadable.Count > 0 ? $"{string.Join("、", overview.Unreadable.Select(p => p.Name()))} 的额度暂时问不到。" : "";
        if (a.Kind == AdviceKind.Empty) return lost != "" ? new(lost.TrimEnd('。'), "下面是上次读到的数字。", null) : new("还没有额度数据", "接入一个工具后，这里会显示还能用多久。", null);

        var tools = overview.Readable.ToList();
        var back = a.BackAt > now ? a.BackAt : null;
        var reset = back is { } b ? $"{Format.Clock(b, now, zone, "重置")}。" : "";
        if (a.Kind == AdviceKind.Fine)
        {
            var tight = tools.FirstOrDefault(t => t.Provider == a.Tool)?.Tightest;
            var left = tight?.LeftPercent is { } l ? $"{Of(tight.Kind)}还剩 {Format.Percent(l)}%" : "";
            // 平时在用的那个问不到，先说眼下能用哪个
            if (lost != "") return new($"先用 {name}{(left == "" ? "" : "，" + left)}", lost, a.Tool);
            if (tools.All(t => t.Windows.All(w => w.Idle))) return new("额度是满的", "还没开始用。用起来以后，这里会告诉你几点用完。", a.Tool);
            var facts = left == "" ? "" : $"{name} 的{Gap(tight!.Kind)}{left}，";
            if (tight?.Forecast.Outlook == Outlook.Unknown)
                return new(tight.LeftPercent <= 20 ? $"{name} 还剩 {Format.Percent(tight.LeftPercent.Value)}%" : "额度够用", tight.LeftPercent <= 20 ? "再用一会儿，就能估出几点用完。" : facts + "再用一会儿就能估出几点用完。", a.Tool);
            var trouble = tools.Any(t => t.Tightest?.Forecast.Outlook is Outlook.Exhausted or Outlook.RunsOut);
            return new(trouble ? $"{name} 够用" : "额度够用", facts + (facts == "" ? "按现在的速度，撑得到重置。" : "按现在的速度撑得到重置。"), a.Tool);
        }
        var exhausted = a.RunsOutAt is null || a.RunsOutAt <= now;
        var next = a.SwitchTo is { } to ? (exhausted ? $"现在先用 {to.Name()}。" : $"中间先换 {to.Name()}。") : tools.Count < 2 ? "" : "其他工具也不够用。";
        if (exhausted) return new(back is null ? $"{name} 用完了" : $"{name} 用完了，还要等 {Format.Duration(back.Value - now)}", reset + next, a.Tool);
        var gone = Format.Clock(a.RunsOutAt!.Value, now, zone, "用完");
        return new($"{name} 还能用 {Format.Duration(a.RunsOutAt.Value - now)}", (reset == "" ? $"{gone}。" : $"{gone}，{reset}") + next, a.Tool);
    }

    /// <summary>“5 小时额度”“每周额度”“本月额度”。</summary>
    public static string Of(WindowKind kind) => kind.Label() + "额度";

    /// <summary>后面跟着数字时，汉字和数字之间空一格。</summary>
    internal static string Gap(WindowKind kind) => kind == WindowKind.FiveHour ? " " : "";
}
