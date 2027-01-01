using Yuanque.Model;

namespace Yuanque.Forecasts;

public enum StretchKind
{
    /// <summary>有得用。</summary>
    Free,
    /// <summary>有得用，但照现在的速度会用完。</summary>
    Tight,
    /// <summary>用完了，等重置。</summary>
    Gone,
}

/// <summary>时间线上的一段，位置是 0 到 1。</summary>
public sealed record Stretch(double From, double To, StretchKind Kind);

public sealed record Lane(Who Who, IReadOnlyList<Stretch> Stretches)
{
    /// <summary>给读屏软件念的。</summary>
    public string Spoken { get; init; } = "";
}

public sealed record Tick(double At, string Text);

/// <summary>接下来 6 小时，每个工具什么时候有得用，什么时候要等。</summary>
public sealed record Timeline(IReadOnlyList<Lane> Lanes, IReadOnlyList<Tick> Ticks)
{
    public static readonly TimeSpan Span = TimeSpan.FromHours(6);

    public static Timeline Of(Overview overview, DateTimeOffset now, TimeZoneInfo? zone = null) =>
        new(overview.Readable.Select(t => LaneOf(t, now, zone)).ToList(), TicksOf(now, zone ?? TimeZoneInfo.Local));

    private static Lane LaneOf(ToolState tool, DateTimeOffset now, TimeZoneInfo? zone)
    {
        var end = now + Span;
        var gaps = new List<(DateTimeOffset From, DateTimeOffset To)>();
        foreach (var w in tool.Windows)
        {
            DateTimeOffset? from = w.Forecast.Outlook switch { Outlook.Exhausted => now, Outlook.RunsOut => w.Forecast.RunsOutAt, _ => null };
            if (from is not { } start || start >= end) continue;
            var to = w.ResetsAt is { } reset && reset < end ? reset : end;
            if (to > start) gaps.Add((start, to));
        }
        gaps.Sort();
        // 两个额度同时用完时，等的是晚的那个
        for (var i = 1; i < gaps.Count;)
        {
            if (gaps[i].From > gaps[i - 1].To) { i++; continue; }
            gaps[i - 1] = (gaps[i - 1].From, gaps[i].To > gaps[i - 1].To ? gaps[i].To : gaps[i - 1].To);
            gaps.RemoveAt(i);
        }
        var stretches = new List<Stretch>();
        var spoken = new List<string>();
        double At(DateTimeOffset t) => Math.Clamp((t - now) / Span, 0, 1);
        var at = now;
        foreach (var (from, to) in gaps)
        {
            if (from > at)
            {
                stretches.Add(new(At(at), At(from), stretches.Count == 0 ? StretchKind.Tight : StretchKind.Free));
                spoken.Add(Format.RunsOut(from, now, zone));
            }
            stretches.Add(new(At(from), At(to), StretchKind.Gone));
            spoken.Add(to < end ? Format.UsableAgain(to, now, zone) : Words.Say("timeline.notBack"));
            at = to;
        }
        if (at < end) stretches.Add(new(At(at), 1, StretchKind.Free));
        return new(tool.Who, stretches) { Spoken = Words.Say("timeline.spoken", ("name", tool.Who.Full), ("what", spoken.Count == 0 ? Words.Say("timeline.allFree") : Words.List(spoken))) };
    }

    /// <summary>每两小时一个刻度，紧挨着“现在”的不写。</summary>
    private static List<Tick> TicksOf(DateTimeOffset now, TimeZoneInfo zone)
    {
        var local = TimeZoneInfo.ConvertTime(now, zone);
        var hour = new DateTimeOffset(local.Year, local.Month, local.Day, local.Hour, 0, 0, local.Offset);
        return Enumerable.Range(1, 6).Select(i => hour.AddHours(i)).Where(t => t.Hour % 2 == 0)
            .Select(t => new Tick((t - now) / Span, TimeZoneInfo.ConvertTime(t, zone).ToString("HH:mm", System.Globalization.CultureInfo.InvariantCulture)))
            .Where(t => t.At is > 0.1 and < 0.97).ToList();
    }
}

/// <summary>一个额度过去是怎么走的，画折线用。X 是 0 到 1，Y 是剩余百分比。</summary>
public static class Trend
{
    public static List<(double X, double Left)> Of(IEnumerable<Reading> history, DateTimeOffset from, DateTimeOffset now)
    {
        var points = new List<(double, double)>();
        void Add(DateTimeOffset at, double left)
        {
            if (at >= from && at <= now) points.Add(((at - from) / (now - from), left));
        }
        Reading? before = null;
        double Left(Reading r) => 100 - (r.UsedShare ?? 0);
        foreach (var r in history.Where(r => r.UsedShare is not null && r.ObservedAt <= now).OrderBy(r => r.ObservedAt))
        {
            if (before is not null)
            {
                // 起点之前的最后一条，挪到起点上
                if (before.ObservedAt < from && r.ObservedAt >= from) Add(from, Left(before.At(from)));
                if (before.ResetsAt is { } reset && reset > before.ObservedAt && reset <= r.ObservedAt) { Add(reset, Left(before)); Add(reset, 100); }
                // 提前重置或者换了套餐：直上直下，不画成慢慢涨回来
                else if (Left(r) > Left(before) + 0.5) Add(r.ObservedAt, Left(before));
            }
            Add(r.ObservedAt, Left(r));
            before = r;
        }
        if (before is null) return [];
        if (before.ObservedAt < from) Add(from, Left(before.At(from)));
        if (before.ResetsAt is { } last && last > before.ObservedAt && last <= now) { Add(last, Left(before)); Add(last, 100); }
        Add(now, Left(before.At(now)));
        return points;
    }

    /// <summary>横轴上的刻度：半天以内按小时，更长按天。</summary>
    public static List<Tick> Ticks(DateTimeOffset from, DateTimeOffset now, TimeZoneInfo? zone = null)
    {
        zone ??= TimeZoneInfo.Local;
        var ticks = new List<Tick>();
        var local = TimeZoneInfo.ConvertTime(from, zone);
        var day = now - from > TimeSpan.FromDays(2);
        var at = new DateTimeOffset(local.Year, local.Month, local.Day, day ? 0 : local.Hour, 0, 0, local.Offset);
        for (; at < now; at = day ? at.AddDays(1) : at.AddHours(1))
        {
            var x = (at - from) / (now - from);
            if (x is < 0 or > 0.94 || (!day && at.Hour % 3 != 0)) continue;
            ticks.Add(new(x, day ? $"{at.Month}/{at.Day}" : at.ToString("HH:mm", System.Globalization.CultureInfo.InvariantCulture)));
        }
        return ticks;
    }
}
