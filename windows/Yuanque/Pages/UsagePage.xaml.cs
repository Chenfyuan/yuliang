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

    public UsagePage()
    {
        InitializeComponent();
        TrendTitle.Text = Words.Say("trend.last12", ("quota", Words.Cap(WindowKind.FiveHour.Quota())));
    }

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
        var now = App.Current.Now;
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
        TotalLabel.Text = Words.Say(today ? "usage.today" : _range == UsageRange.Week ? "usage.weekTotal" : "usage.monthTotal");
        TotalText.Text = Words.Say("usage.tokens", ("n", Format.Tokens(report.Total)));
        TotalNote.Text = Words.Cap(today ? Words.Say("usage.soFar") : Words.Say("usage.average", ("tokens", Format.Tokens(report.DailyAverage))));
        BusyText.Text = report.Busiest is { } busy ? UsageReport.Hours(busy.From, (busy.From + 3) % 24) : Words.Say("usage.tooEarly");
        BusyNote.Text = report.Busiest is { } b ? Words.Cap(Words.Say(today ? "usage.busiestToday" : "usage.busiestShare", ("share", UsageReport.Tenths(b.Share)))) : Words.Say("usage.tooEarly.note");

        BarsTitle.Text = Words.Say(today ? "usage.byHour" : "usage.byDay");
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
        Nothing.Text = Words.Say(today ? "usage.noneToday" : "usage.none");
    }

    private void ShowGone(DateTimeOffset now)
    {
        var state = App.Current.Shown;
        var midnight = new DateTimeOffset(now.ToLocalTime().Date);
        var from = midnight.AddDays(_range switch { UsageRange.Today => 0, UsageRange.Week => -6, _ => -29 });
        var times = state.RanOut.Where(r => r.At >= from).ToList();
        GoneText.Text = Words.Count("usage.times", times.Count);
        var kinds = times.GroupBy(t => (Who: state.WhoIs(t.Account) ?? t.Provider, t.Window)).Select(g => (g.Key, Count: g.Count())).OrderByDescending(g => g.Count).ToList();
        // 装上之前的不知道，要说清楚从哪天数起
        var since = state.Readings.Select(r => r.ObservedAt).Concat(state.RanOut.Select(r => r.At)).DefaultIfEmpty(now).Min();
        GoneNote.Text = kinds.Count switch
        {
            0 when since > from.AddDays(1) => (midnight.Date - since.ToLocalTime().Date).Days switch
            {
                0 => Words.Say("usage.sinceToday"),
                1 => Words.Say("usage.sinceYesterday"),
                _ => Words.Say("usage.sinceDate", ("date", Format.Date(DateOnly.FromDateTime(since.ToLocalTime().DateTime)))),
            },
            0 => Words.Say("usage.neverOut"),
            1 => Words.Say("usage.allOne", ("name", kinds[0].Key.Who.Full), ("quota", kinds[0].Key.Window.Quota())),
            _ => Words.List(times.GroupBy(t => state.WhoIs(t.Account) ?? t.Provider).Select(g => Words.Say("usage.each", ("name", g.Key.Full), ("times", Words.Count("usage.times", g.Count()))))),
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
        if (lines.Count > 0) Chart.Show(lines, Trend.Ticks(from, now), Words.Say("trend.allSpoken", ("left", Words.List(lines.Select(l => l.Label)))));
    }
}
