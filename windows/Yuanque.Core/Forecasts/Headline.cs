using Yuanque.Model;

namespace Yuanque.Forecasts;

/// <summary>概览、托盘面板和托盘提示共用的一句话结论：还能用多久，该换哪个。</summary>
public sealed record Headline(string Title, string Detail, Who? Tool)
{
    public static Headline Of(Overview overview, DateTimeOffset now, TimeZoneInfo? zone = null)
    {
        var a = overview.Advice;
        var name = a.Tool?.Full ?? "";
        var lost = Words.Names(overview.Unreadable.Select(w => w.Full));
        if (a.Kind == AdviceKind.Empty)
            return lost != "" ? new(Words.Say("headline.unreadable.title", ("names", lost)), Words.Say("headline.unreadable.detail"), null)
                : new(Words.Say("headline.empty.title"), Words.Say("headline.empty.detail"), null);

        var tools = overview.Readable.ToList();
        if (a.Kind == AdviceKind.Fine)
        {
            var tight = tools.FirstOrDefault(t => t.Who == a.Tool)?.Tightest;
            var left = tight?.LeftPercent is { } l ? Format.Percent(l) : (int?)null;
            string Say(string key) => Words.Say(key, ("name", name), ("quota", tight!.Kind.Quota()), ("left", left ?? 0));
            // 平时在用的那个问不到，先说眼下能用哪个
            if (lost != "") return new(left is null ? Words.Say("headline.useFirst.titleShort", ("name", name)) : Say("headline.useFirst.title"), Words.Say("headline.useFirst.detail", ("names", lost)), a.Tool);
            if (tools.All(t => t.Windows.All(w => w.Idle))) return new(Words.Say("headline.full.title"), Words.Say("headline.full.detail"), a.Tool);
            if (tight?.Idle == true) return new(Words.Say("headline.fine.title"), Words.Say("headline.idle.detail", ("name", name), ("quota", tight.Kind.Quota())), a.Tool);
            if (tight?.Forecast.Outlook == Outlook.Unknown)
                return left <= 20 ? new(Say("headline.low.title"), Words.Say("headline.low.detail"), a.Tool) : new(Words.Say("headline.fine.title"), left is null ? Words.Say("headline.low.detail") : Say("headline.unknown.detail"), a.Tool);
            var trouble = tools.Any(t => t.Tightest?.Forecast.Outlook is Outlook.Exhausted or Outlook.RunsOut);
            return new(trouble ? Words.Say("headline.fine.titleOne", ("name", name)) : Words.Say("headline.fine.title"), left is null ? Words.Say("headline.fine.detailShort") : Say("headline.fine.detail"), a.Tool);
        }

        var back = a.BackAt > now ? a.BackAt : null;
        var resets = back is { } b ? Format.Resets(b, now, zone) : "";
        string Next(string key) => a.SwitchTo is { } to ? Words.Say(key, ("name", to.Full)) : tools.Count < 2 ? "" : Words.Say("headline.noneLeft");
        if (a.RunsOutAt is not { } at || at <= now)
            return new(back is null ? Words.Say("headline.out.titleNoReset", ("name", name)) : Words.Say("headline.out.title", ("name", name), ("duration", Format.Duration(back.Value - now))),
                Words.Sentences(back is null ? "" : Words.Say("headline.out.detail", ("resets", Words.Cap(resets))), Next("headline.switchNow")), a.Tool);
        var gone = Words.Cap(Format.RunsOut(at, now, zone));
        return new(Words.Say("headline.runsOut.title", ("name", name), ("duration", Format.Duration(at - now))),
            Words.Sentences(back is null ? Words.Say("headline.runsOut.detailNoReset", ("runsOut", gone)) : Words.Say("headline.runsOut.detail", ("runsOut", gone), ("resets", resets)), Next("headline.switchBetween")), a.Tool);
    }
}
