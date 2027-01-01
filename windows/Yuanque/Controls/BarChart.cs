using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Shapes;
using Yuanque.Forecasts;
using Yuanque.Model;

namespace Yuanque.Controls;

/// <summary>每天（或每个钟头）用了多少，几个工具叠在一根上。鼠标停在柱子上看明细。</summary>
public sealed partial class BarChart : UserControl
{
    public static readonly DependencyProperty ReportProperty = DependencyProperty.Register(nameof(Report), typeof(UsageReport), typeof(BarChart), new(null, (d, _) => ((BarChart)d).Build()));

    private const double PlotHeight = 150;

    public BarChart() => IsTabStop = false;

    public UsageReport? Report { get => (UsageReport?)GetValue(ReportProperty); set => SetValue(ReportProperty, value); }

    private static readonly string[] Slots = ["First", "Second", "Third", "Fourth"];

    /// <summary>颜色跟着账户走，不跟着名次走：少了一个账户，剩下的颜色不变。平时用的 Claude 和 Codex 固定是头两个。</summary>
    public static string SlotOf(Who who)
    {
        var accounts = App.Current.Shown.Config.Accounts.Where(a => a.Provider is Provider.ClaudeCode or Provider.Codex).ToList();
        if (accounts.FirstOrDefault(a => a.Who == who) is not { Dir: not null } other) return who.Provider == Provider.ClaudeCode ? Slots[0] : Slots[1];
        return Slots[Math.Min(Slots.Length - 1, 2 + accounts.Where(a => a.Dir is not null).ToList().IndexOf(other))];
    }

    private void Build()
    {
        if (Report is not { } report) return;
        var (top, step) = Steps(report.Bars.Max(b => b.Total));
        var root = new Grid { ColumnSpacing = 12, RowSpacing = 6 };
        root.ColumnDefinitions.Add(new() { Width = GridLength.Auto });
        root.ColumnDefinitions.Add(new() { Width = new(1, GridUnitType.Star) });
        root.RowDefinitions.Add(new() { Height = new(PlotHeight) });
        root.RowDefinitions.Add(new() { Height = GridLength.Auto });

        var scale = new Grid { Margin = new(0, -8, 0, -8) };
        var lines = new Grid();
        for (var v = top; v >= 0; v -= step)
        {
            var line = new Rectangle { Height = 1, VerticalAlignment = v == 0 ? VerticalAlignment.Bottom : VerticalAlignment.Top, Style = Axis.Style("GridLineStyle") };
            var text = new TextBlock { Text = v == 0 ? "0" : Format.Tokens(v), HorizontalAlignment = HorizontalAlignment.Right, VerticalAlignment = VerticalAlignment.Top, Style = Axis.Style("SecondaryCaptionStyle"), Margin = new(0, PlotHeight * (1 - (double)v / top), 0, 0) };
            line.Margin = new(0, v == 0 ? 0 : PlotHeight * (1 - (double)v / top), 0, 0);
            lines.Children.Add(line);
            scale.Children.Add(text);
        }
        root.Children.Add(scale);
        Grid.SetColumn(lines, 1);
        root.Children.Add(lines);

        var bars = new Grid();
        var labels = new Grid();
        for (var i = 0; i < report.Bars.Count; i++)
        {
            bars.ColumnDefinitions.Add(new() { Width = new(1, GridUnitType.Star) });
            var bar = Draw(report, report.Bars[i], top, report.Bars.Count <= 7 ? 24 : 10);
            Grid.SetColumn(bar, i);
            bars.Children.Add(bar);
            if (report.Bars[i].Label != "") labels.Children.Add(Axis.Label(new((i + 0.5) / report.Bars.Count, report.Bars[i].Label)));
        }
        Grid.SetColumn(bars, 1);
        Grid.SetColumn(labels, 1);
        Grid.SetRow(labels, 1);
        root.Children.Add(bars);
        root.Children.Add(labels);
        Content = root;
    }

    private static FrameworkElement Draw(UsageReport report, UsageBar bar, long top, double width)
    {
        var column = new Grid { MaxWidth = width, Margin = new(1, 0, 1, 0) };
        // 从上往下：空着的、后面的工具、前面的工具。最上面那段是圆角
        void Row(double share) => column.RowDefinitions.Add(new() { Height = new(Math.Max(0, share), GridUnitType.Star) });
        Row(top - bar.Total);
        var first = true;
        for (var k = bar.Parts.Count - 1; k >= 0; k--)
        {
            if (bar.Parts[k] == 0) continue;
            Row(bar.Parts[k]);
            var part = new Border { CornerRadius = new(first ? 4 : 0, first ? 4 : 0, 0, 0), Margin = new(0, first ? 0 : 2, 0, 0), Style = Axis.Style(SlotOf(report.Accounts[k]) + "BarStyle") };
            Grid.SetRow(part, column.RowDefinitions.Count - 1);
            column.Children.Add(part);
            first = false;
        }
        // 整个格子都能停，不用对准细细的柱子
        var hit = new Grid { Background = new Microsoft.UI.Xaml.Media.SolidColorBrush(Microsoft.UI.Colors.Transparent) };
        hit.Children.Add(column);
        var detail = bar.Total == 0 ? Words.Say("usage.nothingAt") : string.Join("\n", report.Accounts.Select((w, k) => $"{w.Full} {Format.Tokens(bar.Parts[k])}"));
        ToolTipService.SetToolTip(hit, $"{bar.Title}\n{detail}");
        AutomationProperties.SetName(hit, Words.List([bar.Title, .. detail.Split('\n')]));
        return hit;
    }

    /// <summary>挑一个整数刻度，三到五条线。</summary>
    private static (long Top, long Step) Steps(long most)
    {
        if (most <= 0) return (4, 1);
        var unit = (long)Math.Pow(10, Math.Max(0, Math.Floor(Math.Log10(most)) - 1));
        foreach (var n in new long[] { 5, 10, 20, 25, 50 })
            if (most <= n * unit * 4) { var step = n * unit; return ((most + step - 1) / step * step, step); }
        return (most, most);
    }
}
