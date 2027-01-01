using System.Collections.ObjectModel;
using System.ComponentModel;
using System.Runtime.CompilerServices;
using Yuliang.Forecasts;
using Yuliang.Host;
using Yuliang.Model;

namespace Yuliang.Shell;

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

public enum Level { Normal, Caution, Critical }

/// <summary>一个额度窗口在界面上的样子。</summary>
public sealed partial class QuotaView(WindowKind kind) : Observable
{
    public WindowKind Kind { get; } = kind;
    public string Label { get; } = kind.Label();
    public double Left { get; private set => Set(ref field, value); }
    public string LeftText { get; private set => Set(ref field, value); } = "";
    public string Hint { get; private set => Set(ref field, value); } = "";
    public string Spoken { get; private set => Set(ref field, value); } = "";
    public Level Level { get; private set => Set(ref field, value); }

    internal void Update(WindowState w, DateTimeOffset now)
    {
        var left = w.LeftPercent ?? 0;
        Left = left;
        LeftText = w.LeftPercent is null ? "未知" : $"{Format.Percent(left)}%";
        Level = w.Forecast.Outlook == Outlook.Exhausted || left <= 5 ? Level.Critical : w.Forecast.Outlook == Outlook.RunsOut || left <= 20 ? Level.Caution : Level.Normal;
        var reset = w.ResetsAt is { } r ? $"{Format.Clock(r, now)} 重置" : null;
        var fate = w.Forecast.Outlook switch
        {
            Outlook.Exhausted => "用完了",
            Outlook.RunsOut => $"{Format.Clock(w.Forecast.RunsOutAt!.Value, now)} 用完",
            _ => w.Used is { } used && w.Limit is { } limit ? $"剩 {limit - used:#,0}，共 {limit:#,0}" : null,
        };
        Hint = (fate, reset) switch
        {
            (null, null) => "刚重置，还没开始用",
            (null, _) => reset,
            (_, null) => fate,
            _ => $"{fate}，{reset}",
        };
        Spoken = $"{Label}额度剩 {LeftText}，{Hint}";
    }
}

public sealed partial class ToolView(Provider provider) : Observable
{
    public Provider Provider { get; } = provider;
    public string Name { get; } = provider.Name();
    public string Updated { get; private set => Set(ref field, value); } = "";
    public ObservableCollection<QuotaView> Windows { get; } = [];

    internal void Update(ToolState tool, DateTimeOffset now)
    {
        Updated = Format.Ago(tool.ObservedAt, now);
        Lists.Sync(Windows, tool.Windows, v => v.Kind, w => w.Kind, w => new(w.Kind), (v, w) => v.Update(w, now));
    }
}

public sealed partial class BalanceView(Provider provider, string unit) : Observable
{
    public (Provider, string) Key { get; } = (provider, unit);
    public string Name { get; } = provider.Name();
    public string Amount { get; private set => Set(ref field, value); } = "";
    public string Updated { get; private set => Set(ref field, value); } = "";

    internal void Update(BalanceState balance, DateTimeOffset now)
    {
        Amount = Format.Money(balance.Amount, balance.Unit);
        Updated = Format.Ago(balance.ObservedAt, now);
    }
}

/// <summary>主窗口和托盘面板看的是同一份。就地更新，界面不会闪。</summary>
public sealed partial class Dashboard : Observable
{
    public string Label { get; private set => Set(ref field, value); } = "";
    public string Number { get; private set => Set(ref field, value); } = "";
    public string Unit { get; private set => Set(ref field, value); } = "";
    public string SecondNumber { get; private set => Set(ref field, value); } = "";
    public string SecondUnit { get; private set => Set(ref field, value); } = "";
    public string Detail { get; private set => Set(ref field, value); } = "";
    public bool HasFigure { get; private set => Set(ref field, value); }
    public bool HasData { get; private set => Set(ref field, value); }
    public bool HasTools { get; private set => Set(ref field, value); }
    public bool HasBalances { get; private set => Set(ref field, value); }
    public string Tooltip { get; private set => Set(ref field, value); } = "余量";
    public ObservableCollection<ToolView> Tools { get; } = [];
    public ObservableCollection<BalanceView> Balances { get; } = [];

    /// <summary>首屏说的那个工具还剩多少，托盘图标画的就是它。没有数据是 null。</summary>
    public double? TightestLeft { get; private set; }

    public void Update(AppState state, DateTimeOffset now)
    {
        var overview = state.Overview(now);
        var headline = Headline.Of(overview, now);
        Label = headline.Label;
        Detail = headline.Detail;
        var figures = headline.Figures;
        Number = figures.ElementAtOrDefault(0)?.Number ?? "";
        Unit = Pad(figures.ElementAtOrDefault(0)?.Unit);
        SecondNumber = figures.ElementAtOrDefault(1) is { } second ? " " + second.Number : "";
        SecondUnit = Pad(figures.ElementAtOrDefault(1)?.Unit);
        HasFigure = figures.Count > 0;
        HasTools = overview.Tools.Count > 0;
        HasBalances = overview.Balances.Count > 0;
        HasData = HasTools || HasBalances;
        Tooltip = HasTools ? $"{headline.Line}\n{headline.Detail}" : "余量：还没有额度数据";
        TightestLeft = overview.Tools.FirstOrDefault(t => t.Provider == headline.Tool)?.Tightest?.LeftPercent;
        Lists.Sync(Tools, overview.Tools, v => v.Provider, t => t.Provider, t => new(t.Provider), (v, t) => v.Update(t, now));
        Lists.Sync(Balances, overview.Balances, v => v.Key, b => (b.Provider, b.Unit), b => new(b.Provider, b.Unit), (v, b) => v.Update(b, now));
    }

    private static string Pad(string? unit) => unit is null ? "" : unit == "%" ? "%" : " " + unit;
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
}
