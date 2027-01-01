using System.Collections.ObjectModel;
using System.ComponentModel;
using System.Runtime.CompilerServices;
using Yuanque.Forecasts;
using Yuanque.Host;
using Yuanque.Model;

namespace Yuanque.Shell;

public abstract partial class Observable : INotifyPropertyChanged
{
    public event PropertyChangedEventHandler? PropertyChanged;

    protected void Set<T>(ref T field, T value, [CallerMemberName] string? name = null)
    {
        if (EqualityComparer<T>.Default.Equals(field, value)) return;
        field = value;
        PropertyChanged?.Invoke(this, new(name));
    }
}

/// <summary>Old 是上次读到的数字，现在问不到，只用灰色。</summary>
public enum Level { Normal, Caution, Critical, Old }

/// <summary>一个额度窗口在界面上的样子。</summary>
public sealed partial class QuotaView(WindowKind kind) : Observable
{
    public WindowKind Kind { get; } = kind;
    public string Label { get; } = Words.Cap(kind.Label());
    public string Name { get; } = Words.Cap(kind.Quota());
    public double Left { get; private set => Set(ref field, value); }
    public string LeftText { get; private set => Set(ref field, value); } = "";
    /// <summary>卡片上的一句：快用完时说几点用完，不然说几点重置。</summary>
    public string Hint { get; private set => Set(ref field, value); } = "";
    /// <summary>详情页上说全：几点用完，几点重置。</summary>
    public string Detail { get; private set => Set(ref field, value); } = "";
    public string Spoken { get; private set => Set(ref field, value); } = "";
    /// <summary>几个额度挨着写时用的：每周剩 63%。</summary>
    internal string Brief { get; private set; } = "";
    public Level Level { get; private set => Set(ref field, value); }

    internal void Update(WindowState w, bool old, DateTimeOffset now)
    {
        var left = w.LeftPercent ?? 0;
        Left = left;
        LeftText = w.LeftPercent is null ? Words.Say("quota.unknown") : $"{Format.Percent(left)}%";
        Brief = w.LeftPercent is null ? Words.List(Kind.Label(), LeftText) : Words.Say("quota.windowLeft", ("window", Kind.Label()), ("left", Format.Percent(left)));
        Level = old ? Level.Old : w.Forecast.Outlook == Outlook.Exhausted || left <= 5 ? Level.Critical : w.Forecast.Outlook == Outlook.RunsOut || left <= 20 ? Level.Caution : Level.Normal;
        var reset = w.ResetsAt is { } r ? Format.Resets(r, now) : "";
        var fate = old ? "" : w.Forecast.Outlook switch
        {
            Outlook.Exhausted => Words.Say("quota.out"),
            Outlook.RunsOut => Format.RunsOut(w.Forecast.RunsOutAt!.Value, now),
            _ => "",
        };
        var amount = AmountOf(w);
        Hint = Words.Cap(w.Idle ? Words.Say("quota.idle") : w.Forecast.Outlook == Outlook.RunsOut && !old ? fate : reset != "" ? reset : fate != "" ? fate : amount);
        Detail = w.Idle ? Words.Say("quota.idleLong") : Words.Cap(Words.List(fate != "" ? fate : amount, reset));
        Spoken = Words.Say("quota.spoken", ("quota", Name), ("left", LeftText), ("detail", Detail));
    }

    /// <summary>剩 410，共 1,000。官方没报数量时是空的。</summary>
    internal static string AmountOf(WindowState? w) => w is { Used: { } used, Limit: { } limit } ? Words.Say("quota.leftOf", ("left", $"{limit - used:#,0}"), ("total", $"{limit:#,0}")) : "";
}

/// <summary>一个账户：概览上的卡片、托盘面板上的一行、导航里的一项和详情页，看的都是它。</summary>
public sealed partial class AccountView(Who who) : Observable
{
    public Who Who { get; } = who;
    public Provider Provider => Who.Provider;
    public string Name { get; } = who.Full;
    public string ShortName { get; } = who.Short;
    public string Glyph { get; } = GlyphOf(who.Provider);
    public bool IsPrepaid { get; } = who.Provider.IsPrepaid();
    /// <summary>这台电脑上跟踪的那个。只在别的电脑上有时是 null。</summary>
    public Tracked? Here { get; private set; }
    /// <summary>还有哪些电脑在报它。</summary>
    public IReadOnlyList<string> Computers { get; private set; } = [];
    /// <summary>套餐名，不知道就是空的。</summary>
    public string Plan { get; private set => Set(ref field, value); } = "";
    public string Updated { get; private set => Set(ref field, value); } = "";
    public ObservableCollection<QuotaView> Quotas { get; } = [];
    /// <summary>最先卡住你的那个额度，卡片上放大的就是它。</summary>
    public QuotaView? Main { get; private set => Set(ref field, value); }
    /// <summary>其余的额度，放在卡片最下面。</summary>
    public ObservableCollection<QuotaView> Others { get; } = [];
    /// <summary>只有一个额度时，最下面写剩多少、共多少。</summary>
    public string Amount { get; private set => Set(ref field, value); } = "";
    public string Money { get; private set => Set(ref field, value); } = "";
    public string SmallPrint { get; private set => Set(ref field, value); } = "";
    public bool HasQuota { get; private set => Set(ref field, value); }
    public string Note { get; private set => Set(ref field, value); } = "";
    public Fix? Fix { get; private set; }
    public string FixText { get; private set => Set(ref field, value); } = "";
    public bool Unreadable { get; private set => Set(ref field, value); }
    public Level Level { get; private set => Set(ref field, value); }
    /// <summary>导航和托盘里最右边的字：22% 或 $12.40。</summary>
    public string Short { get; private set => Set(ref field, value); } = "";

    /// <summary>Segoe Fluent Icons 里的图形。不用各家的标志，那要先拿到授权。</summary>
    public static string GlyphOf(Provider provider) => provider switch
    {
        Provider.ClaudeCode => "\uE756",
        Provider.Codex => "\uE943",
        Provider.Grok => "\uE945",
        Provider.Copilot => "\uE99A",
        Provider.Kiro => "\uE9D5",
        Provider.MiniMax => "\uE9D9",
        Provider.Moonshot => "\uE708",
        Provider.SiliconFlow => "\uE950",
        Provider.OpenRouter => "\uE8AB",
        _ => "\uE8C7",
    };

    internal void Update(Account account, DateTimeOffset now)
    {
        (Here, Computers) = (account.Here, [.. account.Elsewhere.Select(d => d.From).Where(f => f != "").Distinct()]);
        Plan = account.Link?.Plan ?? "";
        Unreadable = account.Unreadable;
        var seen = account.Tool?.ObservedAt ?? account.Balances.Select(b => (DateTimeOffset?)b.ObservedAt).Max();
        Updated = seen is not { } at ? "" : Words.Cap(Unreadable ? Words.Say("updated.last", ("past", Format.Past(at, now))) : Format.Ago(at, now));
        Lists.Sync(Quotas, account.Tool?.Windows ?? [], v => v.Kind, w => w.Kind, w => new(w.Kind), (v, w) => v.Update(w, Unreadable, now));
        var main = account.Tool?.Tightest?.Kind;
        Main = Quotas.FirstOrDefault(q => q.Kind == main);
        var others = Quotas.Where(q => q != Main).ToList();
        if (!Others.SequenceEqual(others))
        {
            Others.Clear();
            foreach (var q in others) Others.Add(q);
        }
        Amount = others.Count == 0 ? QuotaView.AmountOf(account.Tool?.Tightest) : "";
        Money = string.Join("  ", account.Balances.Select(b => Format.Money(b.Amount, b.Unit)));
        SmallPrint = Money != "" ? Words.Cap(Words.List(Words.Say("quota.balance"), Lower(Updated))) : Updated;
        HasQuota = Main is not null;
        About = Plan == "" ? Updated : Words.List(Words.Say("quota.plan", ("plan", Plan)), Lower(Updated));
        Note = account.Note;
        Fix = account.Fix;
        FixText = Fix?.Button ?? "";
        Level = Main?.Level ?? (Unreadable ? Level.Old : Level.Normal);
        Short = Main?.LeftText ?? Money;
        Line = Main is null ? SmallPrint : Others.Count > 0 ? Words.Cap(Words.List(Others.Select(o => o.Brief))) : Amount != "" ? Amount : Main.Name;
    }

    /// <summary>接在别的话后面时，英文开头不大写。</summary>
    private static string Lower(string text) => Words.English && text != "" ? char.ToLowerInvariant(text[0]) + text[1..] : text;

    /// <summary>详情页标题下面的那行。</summary>
    public string About { get; private set => Set(ref field, value); } = "";
    /// <summary>上面还有别的余额，中间要画一条线。</summary>
    public bool HasAbove { get; internal set => Set(ref field, value); }
    /// <summary>托盘面板里名字下面的那行。</summary>
    public string Line { get; private set => Set(ref field, value); } = "";
}

/// <summary>概览顶上的提示：哪个账户问不到，为什么，怎么办。</summary>
public sealed partial class TroubleView(Who who) : Observable
{
    public Who Who { get; } = who;
    public string Title { get; private set => Set(ref field, value); } = "";
    public string Text { get; private set => Set(ref field, value); } = "";
    public string Button { get; private set => Set(ref field, value); } = "";
    public Fix? Fix { get; private set; }

    internal void Update(Account account, DateTimeOffset now)
    {
        var switched = account.Link?.Switched == true;
        Title = switched && account.Here is not null ? Words.Say("trouble.here.OTHER_PROVIDER", ("provider", Who.Full)) : account.Link?.Problem ?? "";
        Text = switched ? Words.Say("trouble.switched.detail") : Words.Say(account.Here is null ? "trouble.stale.there" : "trouble.stale.here", ("past", Format.Past(account.Tool?.ObservedAt ?? account.Balances[0].ObservedAt, now)));
        Fix = switched ? null : account.Fix;
        Button = Fix?.Button ?? Words.Say("trouble.askAgain");
    }
}

/// <summary>主窗口和托盘面板看的是同一份。就地更新，界面不会闪。</summary>
public sealed partial class Dashboard : Observable
{
    public string Title { get; private set => Set(ref field, value); } = "";
    public string Detail { get; private set => Set(ref field, value); } = "";
    public string Tooltip { get; private set => Set(ref field, value); } = Words.Say("app.name");
    public Timeline Timeline { get; private set => Set(ref field, value); } = new([], []);
    public bool HasTimeline { get; private set => Set(ref field, value); }
    /// <summary>所有账户，导航里列的。</summary>
    public ObservableCollection<AccountView> Accounts { get; } = [];
    /// <summary>概览和托盘面板里有额度的账户，藏起来的不在里面。</summary>
    public ObservableCollection<AccountView> Tools { get; } = [];
    /// <summary>概览和托盘面板里只有余额的账户。</summary>
    public ObservableCollection<AccountView> Balances { get; } = [];
    /// <summary>概览里的卡片：每个工具一张，余额合成一张。</summary>
    public ObservableCollection<object> Tiles { get; } = [];
    public ObservableCollection<TroubleView> Troubles { get; } = [];
    public bool HasBalances { get; private set => Set(ref field, value); }
    public bool HasNothing { get; private set => Set(ref field, value); }
    public bool IsSample { get; private set => Set(ref field, value); }

    /// <summary>首屏说的那个工具还剩多少，托盘图标画的就是它。没有数据是 null。</summary>
    public double? TightestLeft { get; private set; }

    public void Update(AppState state, bool sample, DateTimeOffset now)
    {
        IsSample = sample;
        var overview = state.Overview(now);
        var headline = Headline.Of(overview, now);
        (Title, Detail) = (headline.Title, headline.Detail);
        Tooltip = overview.Tools.Count > 0 ? $"{headline.Title}\n{headline.Detail}" : Words.Say("tray.empty");
        TightestLeft = (overview.Tools.FirstOrDefault(t => t.Who == headline.Tool) ?? overview.Tools.FirstOrDefault())?.Tightest?.LeftPercent;
        Timeline = Timeline.Of(overview, now);
        HasTimeline = Timeline.Lanes.Count > 0;

        var accounts = Host.Accounts.Of(state, now);
        Lists.Sync(Accounts, accounts, v => v.Who, a => a.Who, a => new(a.Who), (v, a) => v.Update(a, now));
        var shown = Accounts.Where(v => state.Config.Shows(v.Who)).ToList();
        Lists.Match(Tools, shown.Where(v => !v.IsPrepaid).ToList());
        Lists.Match(Balances, shown.Where(v => v.IsPrepaid).ToList());
        HasBalances = Balances.Count > 0;
        for (var i = 0; i < Balances.Count; i++) Balances[i].HasAbove = i > 0;
        Lists.Match(Tiles, (HasBalances ? Tools.Append<object>(this) : Tools).ToList());
        Lists.Sync(Troubles, accounts.Where(a => a.Unreadable && state.Config.Shows(a.Who)).ToList(), v => v.Who, a => a.Who, a => new(a.Who), (v, a) => v.Update(a, now));
        HasNothing = shown.Count == 0;
    }
}

internal static class Lists
{
    /// <summary>按键对齐两个列表：多的删掉，少的补上，顺序照新的来。</summary>
    public static void Sync<TView, TItem, TKey>(ObservableCollection<TView> views, IReadOnlyList<TItem> items, Func<TView, TKey> viewKey, Func<TItem, TKey> itemKey, Func<TItem, TView> create, Action<TView, TItem> update)
    {
        var same = EqualityComparer<TKey>.Default;
        for (var i = 0; i < items.Count; i++)
        {
            var key = itemKey(items[i]);
            var at = i;
            while (at < views.Count && !same.Equals(viewKey(views[at]), key)) at++;
            if (at == views.Count)
            {
                var view = create(items[i]);
                update(view, items[i]);
                views.Insert(i, view);
                continue;
            }
            if (at != i) views.Move(at, i);
            update(views[i], items[i]);
        }
        while (views.Count > items.Count) views.RemoveAt(views.Count - 1);
    }

    /// <summary>让列表里正好是这些东西，没变的不动。</summary>
    public static void Match<T>(ObservableCollection<T> views, IReadOnlyList<T> items) where T : class =>
        Sync(views, items, v => v, i => i, i => i, (_, _) => { });
}
