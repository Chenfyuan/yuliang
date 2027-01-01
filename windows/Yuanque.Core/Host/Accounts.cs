using Yuanque.Forecasts;
using Yuanque.Model;

namespace Yuanque.Host;

/// <summary>一个账户现在的样子：额度或余额，问不到时为什么、差哪一步。</summary>
/// <param name="Unreadable">有以前的读数，但现在问不到，数字要标明是什么时候的。</param>
public sealed record Account(Provider Provider, ToolState? Tool, IReadOnlyList<BalanceState> Balances, Link? Link, bool Unreadable)
{
    public bool HasData => Tool is not null || Balances.Count > 0;

    /// <summary>为什么还没有额度。有数字时是空的。</summary>
    public string Note => HasData || Link?.Problem is not { } problem ? "" : $"{problem}。";

    public Fix? Fix => Link?.Fix;
}

public static class Accounts
{
    /// <summary>导航里列的账户：添加了，而且查到过或者只差一步。没装的工具不占地方，在“添加账户”里能找到。</summary>
    public static List<Account> Of(AppState state, Overview everything) => Kinds.All.Where(state.Config.Tracks)
        .Select(provider => new Account(provider, everything.Tools.FirstOrDefault(t => t.Provider == provider), everything.Balances.Where(b => b.Provider == provider).ToList(),
            state.Links.GetValueOrDefault(Engine.LinkOf(provider)), everything.Unreadable.Contains(provider)))
        .Where(a => a.HasData || a.Link is { Problem: not null, Missing: false }).ToList();

    /// <summary>
    /// 读数旧了而且问不到，才算“读不到”。用别的供应商时一问就知道，不用等它变旧。
    /// Codex 没有命令、只能看日志时，平时不用它就不会有新读数，那不算出错。
    /// </summary>
    public static bool IsUnreadable(AppState state, Provider provider, DateTimeOffset now) =>
        state.Links.GetValueOrDefault(Engine.LinkOf(provider)) is { Problem: not null, Partial: false } link &&
        (link.Switched || (state.LastSeen(provider) is { } at && now - at > Reading.StaleAfter));
}
