using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Navigation;
using Yuanque.Controls;
using Yuanque.Forecasts;
using Yuanque.Host;
using Yuanque.Model;

namespace Yuanque.Pages;

/// <summary>用了多少，什么时候用的。</summary>
public sealed partial class UsagePage : Page
{
    private static UsageRange _range = UsageRange.Week;
    private List<Spend>? _spends;
    private DateTimeOffset _read;
    private bool _reading, _gone;

    public UsagePage() => InitializeComponent();

    protected override void OnNavigatedTo(NavigationEventArgs e)
    {
        RangeBar.SelectedItem = RangeBar.Items[(int)_range];
        App.Current.Refreshed += Show;
        Show();
    }

    protected override void OnNavigatedFrom(NavigationEventArgs e)
    {
        _gone = true;
        App.Current.Refreshed -= Show;
    }

    private void OnRange(SelectorBar sender, SelectorBarSelectionChangedEventArgs args)
    {
        if (sender.SelectedItem is null) return;
        _range = (UsageRange)sender.Items.IndexOf(sender.SelectedItem);
        Show();
    }

    private async void Show()
    {
        var now = DateTimeOffset.UtcNow;
        ShowTrend(now);
        ShowGone(now);
        if (App.Current.IsSample) _spends = Sample.Usage(now);
        else if (!_reading && now - _read > TimeSpan.FromMinutes(1))
        {
            (_reading, _read) = (true, now);
            Busy.IsActive = _spends is null;
            try { _spends = await Task.Run(() => App.Current.Engine.Usage()); }
            finally { _reading = false; }
            if (_gone) return;
            Busy.IsActive = false;
        }
        if (_spends is { } spends) ShowBars(UsageReport.Of(spends, _range, now));
    }

    private void ShowBars(UsageReport report)
    {
        var today = _range == UsageRange.Today;
        TotalLabel.Text = today ? "今天" : _range == UsageRange.Week ? "这 7 天" : "这 30 天";
        TotalText.Text = $"{Format.Tokens(report.Total)} token";
        TotalNote.Text = today ? "到现在为止" : $"平均每天 {Format.Tokens(report.DailyAverage)}";
        BusyText.Text = report.Busiest is { } busy ? $"{busy.From:00}:00 到 {(busy.From + 3) % 24:00}:00" : "还看不出来";
        BusyNote.Text = report.Busiest is { } b ? $"{(today ? "今天" : "一天里")}{UsageReport.Tenths(b.Share)}的用量" : "用起来以后就有了";

        BarsTitle.Text = today ? "每小时用了多少" : "每天用了多少";
        Legend.Children.Clear();
        foreach (var who in report.Accounts)
        {
            var item = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8 };
            item.Children.Add(new Border { Width = 10, Height = 10, CornerRadius = new(2), VerticalAlignment = VerticalAlignment.Center, Style = (Style)Application.Current.Resources[BarChart.SlotOf(who) + "BarStyle"] });
            item.Children.Add(new TextBlock { Text = who.Full, Style = (Style)Application.Current.Resources["SecondaryCaptionStyle"] });
            Legend.Children.Add(item);
        }
        Bars.Report = report;
        Bars.Opacity = report.Total > 0 ? 1 : 0;
        Nothing.Visibility = report.Total > 0 ? Visibility.Collapsed : Visibility.Visible;
        Nothing.Text = today ? "今天还没用" : "这段时间没有用量";
    }

    private void ShowGone(DateTimeOffset now)
    {
        var state = App.Current.Shown;
        var midnight = new DateTimeOffset(now.ToLocalTime().Date);
        var from = midnight.AddDays(_range switch { UsageRange.Today => 0, UsageRange.Week => -6, _ => -29 });
        var times = state.RanOut.Where(r => r.At >= from).ToList();
        GoneText.Text = $"{times.Count} 次";
        var kinds = times.GroupBy(t => (Who: state.WhoIs(t.Account) ?? t.Provider, t.Window)).Select(g => (g.Key, Count: g.Count())).OrderByDescending(g => g.Count).ToList();
        // 装上之前的不知道，要说清楚从哪天数起
        var since = state.Readings.Select(r => r.ObservedAt).Concat(state.RanOut.Select(r => r.At)).DefaultIfEmpty(now).Min();
        GoneNote.Text = kinds.Count switch
        {
            0 when since > from.AddDays(1) => $"从{Format.Past(since, now).Split(' ', 2) switch { ["今天", ..] => "今天", ["昨天", ..] => "昨天", _ => $" {since.ToLocalTime():M 月 d 日}" }}数起",
            0 => "一直够用",
            1 => $"都是 {kinds[0].Key.Who.Full} 的{(kinds[0].Key.Window == WindowKind.FiveHour ? " " : "")}{Headline.Of(kinds[0].Key.Window)}",
            _ => string.Join("，", times.GroupBy(t => state.WhoIs(t.Account) ?? t.Provider).Select(g => $"{g.Key.Full} {g.Count()} 次")),
        };
    }

    private void ShowTrend(DateTimeOffset now)
    {
        var from = now.AddHours(-12);
        var lines = new List<TrendLine>();
        foreach (var who in App.Current.Shown.Everyone.Where(w => w.Provider is Provider.ClaudeCode or Provider.Codex))
        {
            var points = Trend.Of(App.Current.Shown.Of(who).Where(r => r.Window == WindowKind.FiveHour), from, now);
            if (points.Count > 0) lines.Add(new(points, BarChart.SlotOf(who), $"{who.Full} {Format.Percent(points[^1].Left)}%"));
        }
        TrendCard.Visibility = lines.Count > 0 ? Visibility.Visible : Visibility.Collapsed;
        if (lines.Count > 0) Chart.Show(lines, Trend.Ticks(from, now), $"5 小时额度过去 12 小时的走势，现在剩 {string.Join("，", lines.Select(l => l.Label))}");
    }
}
