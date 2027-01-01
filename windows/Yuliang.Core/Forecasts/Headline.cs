using Yuliang.Model;

namespace Yuliang.Forecasts;

public sealed record Figure(string Number, string Unit);

/// <summary>首屏和托盘共用的一句话结论。Figures 是大号数字和它的单位。</summary>
public sealed record Headline(string Label, IReadOnlyList<Figure> Figures, string Detail, Provider? Tool)
{
    /// <summary>合成一行，给托盘提示用。</summary>
    public string Line => (Label + " " + string.Join(" ", Figures.Select(f => f.Unit == "%" ? f.Number + "%" : $"{f.Number} {f.Unit}"))).Trim();

    public static Headline Of(Overview overview, DateTimeOffset now, TimeZoneInfo? zone = null)
    {
        var a = overview.Advice;
        var name = a.Tool?.Name() ?? "";
        var back = a.BackAt > now ? a.BackAt : null;
        var reset = back is { } b ? $"{Format.Clock(b, now, zone)} 重置。" : "";
        var alone = overview.Tools.Count < 2;
        if (a.Kind == AdviceKind.Empty) return new("还没有额度数据", [], "接入一个工具后，这里会显示还能用多久。", null);
        if (a.Kind == AdviceKind.Fine)
        {
            var tight = overview.Tools.FirstOrDefault(t => t.Provider == a.Tool)?.Tightest;
            var trouble = overview.Tools.Any(t => t.Tightest?.Forecast.Outlook is Outlook.Exhausted or Outlook.RunsOut);
            return new(
                $"{name} 还剩",
                tight?.LeftPercent is { } left ? [new(Format.Percent(left).ToString(), "%")] : [],
                tight?.Forecast.Outlook == Outlook.Unknown ? "再用一会儿，就能估出几点用完。" : alone || trouble ? "按现在的速度，撑得到重置。" : "按现在的速度，都撑得到重置。",
                a.Tool);
        }
        var exhausted = a.RunsOutAt is null || a.RunsOutAt <= now;
        var next = a.SwitchTo is { } to ? (exhausted ? $"现在先用 {to.ShortName()}。" : $"中间先换 {to.ShortName()}。") : alone ? "" : "其他工具也不够用。";
        if (exhausted) return new(back is null ? $"{name} 用完了" : $"{name} 用完了，还要等", back is { } at ? FiguresOf(at - now) : [], reset + next, a.Tool);
        var gone = $"{Format.Clock(a.RunsOutAt!.Value, now, zone)} 用完";
        return new($"{name} 还能用", FiguresOf(a.RunsOutAt.Value - now), (reset == "" ? $"{gone}。" : $"{gone}，{reset}") + next, a.Tool);
    }

    private static IReadOnlyList<Figure> FiguresOf(TimeSpan d)
    {
        var minutes = Math.Max(1, Format.Minutes(d));
        if (minutes < 60) return [new($"{minutes}", "分钟")];
        if (minutes >= 24 * 60) return [new($"{minutes / (24 * 60)}", "天")];
        return minutes % 60 == 0 ? [new($"{minutes / 60}", "小时")] : [new($"{minutes / 60}", "小时"), new($"{minutes % 60}", "分")];
    }
}
