using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Shapes;
using Yuanque.Forecasts;
using Yuanque.Model;

namespace Yuanque.Controls;

/// <summary>时间线和图表共用的零件。位置都写成星号比例，窗口变宽变窄时不用重算。</summary>
internal static class Axis
{
    public static Style Style(string key) => (Style)Application.Current.Resources[key];

    /// <summary>在一行里按比例放一样东西：左边空 at，宽 width。</summary>
    public static Grid Place(FrameworkElement item, double at, double width)
    {
        var row = new Grid();
        foreach (var share in new[] { at, width, Math.Max(0, 1 - at - width) }) row.ColumnDefinitions.Add(new() { Width = new(share, GridUnitType.Star) });
        Grid.SetColumn(item, 1);
        row.Children.Add(item);
        return row;
    }

    /// <summary>一条竖线。</summary>
    public static Grid Vertical(double at, string style) => Place(new Rectangle { Width = 1, HorizontalAlignment = HorizontalAlignment.Left, Style = Style(style) }, at, 1 - at);

    /// <summary>刻度上的字，居中对着刻度。紧靠左边的从刻度开始写，不然会出界。</summary>
    public static Grid Label(Tick tick)
    {
        var text = new TextBlock { Text = tick.Text, Style = Style("SecondaryCaptionStyle"), TextWrapping = TextWrapping.NoWrap };
        var half = Math.Min(tick.At, 1 - tick.At);
        if (tick.At < 0.02) return Place(text, tick.At, 1 - tick.At);
        text.HorizontalAlignment = HorizontalAlignment.Center;
        return Place(text, tick.At - half, 2 * half);
    }

    /// <summary>一排刻度，一头写着“现在”。窗口窄的时候，和“现在”挤在一起的那个刻度先不写。</summary>
    /// <returns>宽度变了以后要再调一次。</returns>
    public static Action Labels(Grid row, IReadOnlyList<Tick> ticks, HorizontalAlignment now)
    {
        row.Children.Clear();
        var mark = new TextBlock { Text = Words.Say("timeline.now"), HorizontalAlignment = now, Style = Style("SecondaryCaptionStyle") };
        var labels = ticks.Select(t => (t.At, Place: Label(t))).ToList();
        row.Children.Add(mark);
        foreach (var label in labels) row.Children.Add(label.Place);
        void Fit()
        {
            if (row.ActualWidth <= 0) return;
            mark.Measure(new(double.PositiveInfinity, double.PositiveInfinity));
            foreach (var (at, place) in labels)
            {
                var text = (TextBlock)place.Children[0];
                text.Measure(new(double.PositiveInfinity, double.PositiveInfinity));
                var gap = (now == HorizontalAlignment.Left ? at : 1 - at) * row.ActualWidth - text.DesiredSize.Width / 2 - mark.DesiredSize.Width;
                place.Visibility = gap < 8 ? Visibility.Collapsed : Visibility.Visible;
            }
        }
        Fit();
        return Fit;
    }
}
