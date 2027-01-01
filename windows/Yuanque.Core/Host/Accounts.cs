using Yuanque.Forecasts;
using Yuanque.Model;

namespace Yuanque.Host;

/// <summary>从别的电脑同步来的一个账户。</summary>
/// <param name="From">哪台电脑。</param>
public sealed record Distant(string Id, Who Who, string From, string? Plan = null, Trouble? Trouble = null);

/// <summary>一个账户现在的样子：额度或余额，问不到时为什么、差哪一步。</summary>
/// <param name="Here">这台电脑上跟踪的那个。只在别的电脑上有时是 null。</param>
/// <param name="Unreadable">有以前的读数，但现在问不到，数字要标明是什么时候的。</param>
public sealed record Account(Who Who, Tracked? Here, ToolState? Tool, IReadOnlyList<BalanceState> Balances, Link? Link, bool Unreadable, IReadOnlyList<Distant> Elsewhere)
{
    public Provider Provider => Who.Provider;

    public bool HasData => Tool is not null || Balances.Count > 0;

    /// <summary>为什么还没有额度。有数字时是空的。</summary>
    public string Note => HasData || Link?.Problem is not { } problem ? "" : Words.Clauses(problem);

    public Fix? Fix => Link?.Fix;
}

public static class Accounts
{
    /// <summary>导航里列的账户：添加了，而且查到过或者只差一步。没装的工具不占地方，在“添加账户”里能找到。</summary>
    public static List<Account> Of(AppState state, DateTimeOffset now)
    {
        var everything = state.Everything(now);
        return state.Everyone.Select(who => Of(state, who, everything)).Where(a => a.HasData || a.Link is { Problem: not null, Missing: false }).ToList();
    }

    private static Account Of(AppState state, Who who, Overview everything)
    {
        var here = state.Config.Accounts.FirstOrDefault(a => a.Who == who);
        var others = state.Distant.Where(d => d.Who == who).ToList();
        var link = here is null ? null : state.Links.GetValueOrDefault(here.Id);
        // 这台电脑上没有，或者说不出什么，就看别的电脑怎么说
        if (link is null or { Missing: true } && others.Count > 0)
        {
            // 读得到的优先，套餐名跟着最近有读数的那台走
            var latest = state.Readings.Where(r => r.Account is not null).ToLookup(r => r.Account!, r => r.ObservedAt);
            var best = others.OrderBy(d => d.Trouble is not null).ThenByDescending(d => latest[d.Id].DefaultIfEmpty().Max()).First();
            link = new(best.Trouble is { } why ? Say(why, who, best.From) : null, Why: best.Trouble, Plan: best.Plan);
        }
        return new(who, here, everything.Tools.FirstOrDefault(t => t.Who == who), everything.Balances.Where(b => b.Who == who).ToList(), link, everything.Unreadable.Contains(who), others);
    }

    /// <summary>别的电脑上读不到时怎么说。取值和说法见 docs/同步.md。</summary>
    public static string Say(Trouble why, Who who, string computer) => why switch
    {
        Trouble.OtherProvider => Words.Say("trouble.there.OTHER_PROVIDER", ("provider", who.Provider.Name()), ("computer", computer)),
        Trouble.SignedOut => Words.Say("trouble.there.SIGNED_OUT", ("name", who.Full), ("computer", computer)),
        Trouble.NotInstalled => Words.Say("trouble.there.NOT_INSTALLED", ("provider", who.Provider.Name()), ("computer", computer)),
        Trouble.TooOld => Words.Say("trouble.there.TOO_OLD", ("provider", who.Provider.Name()), ("computer", computer)),
        Trouble.BadKey => Words.Say("trouble.there.BAD_KEY", ("name", who.Full), ("computer", computer)),
        Trouble.NoPlan => Words.Say("trouble.there.NO_PLAN"),
        _ => Words.Say("trouble.there.FAILED", ("name", who.Full), ("computer", computer)),
    };

    /// <summary>
    /// 读数旧了而且问不到，才算“读不到”。用别的供应商时一问就知道，不用等它变旧。
    /// Codex 没有命令、只能看日志时，平时不用它就不会有新读数，那不算出错。几台电脑都在看的，有一台读得到就行。
    /// </summary>
    public static bool IsUnreadable(AppState state, Who who, DateTimeOffset? seen, DateTimeOffset now)
    {
        var stale = seen is { } at && now - at > Reading.StaleAfter;
        bool Lost(Trouble? why) => why is not null && (why == Trouble.OtherProvider || stale);
        var all = state.Config.Accounts.Where(a => a.Who == who).Select(a => state.Links.GetValueOrDefault(a.Id) is { Problem: not null, Partial: false } link ? Lost(link.Why ?? Trouble.Failed) : false)
            .Concat(state.Distant.Where(d => d.Who == who).Select(d => Lost(d.Trouble))).ToList();
        return all.Count > 0 && all.All(lost => lost);
    }
}
