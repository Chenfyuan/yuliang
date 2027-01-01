using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Windows.Foundation;
using Yuanque.Shell;

namespace Yuanque.Controls;

/// <summary>一圈表示还剩多少，从正上方顺时针。旁边总有写着数字的文字，读屏软件念那个就行。</summary>
public sealed partial class RingGauge : UserControl
{
    public static readonly DependencyProperty ValueProperty = DependencyProperty.Register(nameof(Value), typeof(double), typeof(RingGauge), new(0.0, (d, _) => ((RingGauge)d).Draw()));
    public static readonly DependencyProperty LevelProperty = DependencyProperty.Register(nameof(Level), typeof(Level), typeof(RingGauge), new(Level.Normal, (d, e) => VisualStateManager.GoToState((RingGauge)d, e.NewValue.ToString(), false)));
    public static readonly DependencyProperty GlyphProperty = DependencyProperty.Register(nameof(Glyph), typeof(string), typeof(RingGauge), new(""));

    public RingGauge() => InitializeComponent();

    public double Value { get => (double)GetValue(ValueProperty); set => SetValue(ValueProperty, value); }

    public Level Level { get => (Level)GetValue(LevelProperty); set => SetValue(LevelProperty, value); }

    /// <summary>圈中间的图形。</summary>
    public string Glyph { get => (string)GetValue(GlyphProperty); set => SetValue(GlyphProperty, value); }

    public double Thickness { get; set; } = 2.5;

    /// <summary>只有余额的账户没有比例，只画底圈。</summary>
    public bool IsPlain { get; set; }

    private void OnSizeChanged(object sender, SizeChangedEventArgs e) => Draw();

    private void Draw()
    {
        var size = Math.Min(Root.ActualWidth, Root.ActualHeight);
        if (size <= Thickness) return;
        Track.StrokeThickness = Math.Max(1, Thickness / 2);
        Arc.StrokeThickness = Thickness;
        // 底圈细一些，中线和上面那段对齐
        Track.Margin = new((Thickness - Track.StrokeThickness) / 2);
        var share = Math.Clamp(Value / 100, 0, 1);
        Arc.Visibility = IsPlain || share <= 0 ? Visibility.Collapsed : Visibility.Visible;
        // 首尾正好重合的弧画不出来，差一点点看不出
        var turn = Math.Min(share, 0.9999) * 2 * Math.PI;
        var radius = (size - Thickness) / 2;
        Point At(double a) => new(size / 2 + radius * Math.Sin(a), size / 2 - radius * Math.Cos(a));
        var figure = new PathFigure { StartPoint = At(0) };
        figure.Segments.Add(new ArcSegment { Point = At(turn), Size = new(radius, radius), IsLargeArc = share > 0.5, SweepDirection = SweepDirection.Clockwise });
        var shape = new PathGeometry();
        shape.Figures.Add(figure);
        Arc.Data = shape;
    }
}
