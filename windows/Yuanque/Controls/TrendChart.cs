using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Shapes;
using Yuanque.Forecasts;

namespace Yuanque.Controls;

/// <param name="Line">用哪种线的样式。</param>
/// <param name="Label">线尾写的字，只有一条线时不用写。</param>
public sealed record TrendLine(IReadOnlyList<(double X, double Left)> Points, string Line, string Label = "");

/// <summary>额度过去一段时间怎么走的。</summary>
public sealed partial class TrendChart : UserControl
{
    private const double PlotHeight = 104, Dot = 8;

    private readonly Grid _plot = new() { Height = PlotHeight };
    private readonly Canvas _canvas = new();
    private readonly Grid _labels = new();
    private readonly Canvas _ends = new() { Height = PlotHeight };
    private readonly Grid _root = new() { ColumnSpacing = 12, RowSpacing = 6 };
    private IReadOnlyList<TrendLine> _lines = [];

    public TrendChart()
    {
        IsTabStop = false;
        foreach (var width in new[] { GridLength.Auto, new(1, GridUnitType.Star), GridLength.Auto }) _root.ColumnDefinitions.Add(new() { Width = width });
        foreach (var height in new[] { new GridLength(PlotHeight), GridLength.Auto }) _root.RowDefinitions.Add(new() { Height = height });
        var scale = new Grid { Margin = new(0, -8, 0, -8) };
        for (var i = 0; i < 3; i++)
        {
            scale.Children.Add(new TextBlock { Text = new[] { "100%", "50%", "0" }[i], HorizontalAlignment = HorizontalAlignment.Right, VerticalAlignment = VerticalAlignment.Top, Style = Axis.Style("SecondaryCaptionStyle"), Margin = new(0, PlotHeight * i / 2, 0, 0) });
            _plot.Children.Add(new Rectangle { Height = 1, VerticalAlignment = (VerticalAlignment)i, Style = Axis.Style("GridLineStyle") });
        }
        _plot.Children.Add(_canvas);
        _plot.SizeChanged += (_, _) => Draw();
        Grid.SetColumn(_plot, 1);
        Grid.SetColumn(_labels, 1);
        Grid.SetRow(_labels, 1);
        Grid.SetColumn(_ends, 2);
        foreach (var item in new FrameworkElement[] { scale, _plot, _labels, _ends }) _root.Children.Add(item);
        Content = _root;
    }

    public void Show(IReadOnlyList<TrendLine> lines, IReadOnlyList<Tick> ticks, string spoken)
    {
        _lines = lines;
        _labels.Children.Clear();
        foreach (var tick in ticks) _labels.Children.Add(Axis.Label(tick));
        _labels.Children.Add(new TextBlock { Text = "现在", HorizontalAlignment = HorizontalAlignment.Right, Style = Axis.Style("SecondaryCaptionStyle") });
        _ends.Children.Clear();
        var named = lines.Where(l => l.Label != "" && l.Points.Count > 0).OrderByDescending(l => l.Points[^1].Left).ToList();
        // 两条线尾巴挨着时，字往下错开，不压在一起
        var next = -8.0;
        double wide = 0;
        foreach (var line in named)
        {
            var text = new TextBlock { Text = line.Label, Style = Axis.Style("CaptionTextBlockStyle"), TextWrapping = TextWrapping.NoWrap };
            text.Measure(new(double.PositiveInfinity, double.PositiveInfinity));
            wide = Math.Max(wide, text.DesiredSize.Width);
            var top = Math.Clamp(PlotHeight * (1 - line.Points[^1].Left / 100) - 8, next, PlotHeight - 8);
            Canvas.SetTop(text, top);
            next = top + 18;
            _ends.Children.Add(text);
        }
        _ends.Width = wide;
        AutomationProperties.SetName(this, spoken);
        Draw();
    }

    private void Draw()
    {
        _canvas.Children.Clear();
        var (width, height) = (_plot.ActualWidth - Dot / 2, PlotHeight);
        if (width <= 0) return;
        foreach (var line in _lines.Where(l => l.Points.Count > 0))
        {
            var shape = new Polyline { Style = Axis.Style(line.Line + "LineStyle") };
            foreach (var (x, left) in line.Points) shape.Points.Add(new(width * x, height * (1 - left / 100)));
            _canvas.Children.Add(shape);
            var end = new Ellipse { Width = Dot, Height = Dot };
            end.SetBinding(Shape.FillProperty, new Microsoft.UI.Xaml.Data.Binding { Source = shape, Path = new(nameof(Shape.Stroke)) });
            Canvas.SetLeft(end, width - Dot / 2);
            Canvas.SetTop(end, height * (1 - line.Points[^1].Left / 100) - Dot / 2);
            _canvas.Children.Add(end);
        }
    }
}
