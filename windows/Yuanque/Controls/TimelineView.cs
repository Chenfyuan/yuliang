using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Shapes;
using Yuanque.Forecasts;
using Yuanque.Model;

namespace Yuanque.Controls;

/// <summary>接下来 6 小时：每个工具一行，有得用的画实线，用完到重置之间是虚线。</summary>
public sealed partial class TimelineView : UserControl
{
    public static readonly DependencyProperty TimelineProperty = DependencyProperty.Register(nameof(Timeline), typeof(Timeline), typeof(TimelineView), new(null, (d, _) => ((TimelineView)d).Build()));

    private const double RowHeight = 24, NameWidth = 104;

    public TimelineView() => IsTabStop = false;

    public Timeline? Timeline { get => (Timeline?)GetValue(TimelineProperty); set => SetValue(TimelineProperty, value); }

    private void Build()
    {
        if (Timeline is not { } timeline) return;
        var root = new Grid { RowSpacing = 4 };
        root.ColumnDefinitions.Add(new() { Width = new(NameWidth) });
        root.ColumnDefinitions.Add(new() { Width = new(1, GridUnitType.Star) });
        root.RowDefinitions.Add(new() { Height = GridLength.Auto });
        root.RowDefinitions.Add(new() { Height = GridLength.Auto });

        root.Children.Add(new TextBlock { Text = "接下来 6 小时", Style = Axis.Style("SecondaryCaptionStyle") });
        var head = new Grid();
        head.Children.Add(new TextBlock { Text = "现在", HorizontalAlignment = HorizontalAlignment.Left, Style = Axis.Style("SecondaryCaptionStyle") });
        foreach (var tick in timeline.Ticks) head.Children.Add(Axis.Label(tick));
        Grid.SetColumn(head, 1);
        root.Children.Add(head);

        var lines = new Grid();
        foreach (var tick in timeline.Ticks) lines.Children.Add(Axis.Vertical(tick.At, "GridLineStyle"));
        lines.Children.Add(Axis.Vertical(0, "NowLineStyle"));
        Put(lines, 1);

        var names = new StackPanel();
        var lanes = new StackPanel();
        foreach (var lane in timeline.Lanes)
        {
            // 名字里把整行的意思说全，读屏软件一次念完
            var name = new TextBlock { Text = lane.Provider.Name(), Style = Axis.Style("CaptionTextBlockStyle"), Height = RowHeight, Padding = new(0, 4, 8, 0), TextWrapping = TextWrapping.NoWrap, TextTrimming = TextTrimming.CharacterEllipsis };
            AutomationProperties.SetName(name, lane.Spoken);
            names.Children.Add(name);
            var row = new Grid { Height = RowHeight };
            foreach (var s in lane.Stretches) row.Children.Add(Axis.Place(Draw(s), s.From, s.To - s.From));
            lanes.Children.Add(row);
        }
        Put(names, 0);
        Put(lanes, 1);
        Content = root;

        void Put(FrameworkElement item, int column)
        {
            Grid.SetRow(item, 1);
            Grid.SetColumn(item, column);
            root.Children.Add(item);
        }
    }

    private static FrameworkElement Draw(Stretch s) => s.Kind == StretchKind.Gone
        ? new Line { X2 = 1, Stretch = Microsoft.UI.Xaml.Media.Stretch.Fill, VerticalAlignment = VerticalAlignment.Center, Margin = new(3, 0, 3, 0), StrokeDashArray = [2, 3], Style = Axis.Style("GoneLaneStyle") }
        : new Rectangle { Height = 3, RadiusX = 1.5, RadiusY = 1.5, VerticalAlignment = VerticalAlignment.Center, Margin = new(s.From > 0 ? 1 : 0, 0, 1, 0), Style = Axis.Style(s.Kind == StretchKind.Tight ? "TightLaneStyle" : "FreeLaneStyle") };
}
