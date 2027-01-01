using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Windows.Foundation;

namespace Yuliang.Controls;

/// <summary>等宽卡片，窗口宽就多排几列。同一行的卡片一样高。</summary>
public sealed partial class CardGrid : Panel
{
    public double MinItemWidth { get; set; } = 260;

    /// <summary>内容之间的间距，微软的规范是 12。</summary>
    public double Gap { get; set; } = 12;

    /// <summary>上下两行的间距，不设就和左右一样。</summary>
    public double RowGap { get => field > 0 ? field : Gap; set; }

    private (int Columns, double Width) Plan(double available)
    {
        var width = double.IsFinite(available) ? available : MinItemWidth * Math.Max(1, Children.Count);
        var columns = Math.Clamp((int)((width + Gap) / (MinItemWidth + Gap)), 1, Math.Max(1, Children.Count));
        return (columns, Math.Max(0, (width - Gap * (columns - 1)) / columns));
    }

    protected override Size MeasureOverride(Size availableSize)
    {
        var (columns, width) = Plan(availableSize.Width);
        double height = 0;
        foreach (var row in Children.Chunk(columns))
        {
            foreach (var child in row) child.Measure(new(width, double.PositiveInfinity));
            height += (height > 0 ? RowGap : 0) + row.Max(c => c.DesiredSize.Height);
        }
        return new(width * columns + Gap * (columns - 1), height);
    }

    protected override Size ArrangeOverride(Size finalSize)
    {
        var (columns, width) = Plan(finalSize.Width);
        double top = 0;
        foreach (var row in Children.Chunk(columns))
        {
            var height = row.Max(c => c.DesiredSize.Height);
            for (var i = 0; i < row.Length; i++) row[i].Arrange(new(i * (width + Gap), top, width, height));
            top += height + RowGap;
        }
        return finalSize;
    }
}
