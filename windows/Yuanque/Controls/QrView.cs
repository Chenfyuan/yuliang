using Microsoft.UI;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Windows.Foundation;
using Yuanque.Model;
using Path = Microsoft.UI.Xaml.Shapes.Path;

namespace Yuanque.Controls;

/// <summary>二维码。深色模式下也是白底黑码，不然有的手机认不出来。</summary>
public sealed partial class QrView : UserControl
{
    // 标准要求四周留 4 格白边
    private const int Quiet = 4;
    private readonly Path _dark = new() { Fill = new SolidColorBrush(Colors.Black), HorizontalAlignment = HorizontalAlignment.Left, VerticalAlignment = VerticalAlignment.Top };
    private Qr? _qr;
    private double _drawnAt;

    public QrView()
    {
        Content = new Border { Background = new SolidColorBrush(Colors.White), CornerRadius = new(4), Child = _dark };
        IsTabStop = false;
        Loaded += (_, _) => Draw();
    }

    public string Text
    {
        get;
        set
        {
            if (field == value) return;
            field = value;
            _qr = value == "" ? null : Qr.Of(value);
            _drawnAt = 0;
            Draw();
        }
    } = "";

    /// <summary>每一格都落在整数个像素上，边缘才清楚。同一行连着的黑格画成一条。</summary>
    private void Draw()
    {
        if (_qr is not { } qr || XamlRoot is not { } root || _drawnAt == root.RasterizationScale) return;
        _drawnAt = root.RasterizationScale;
        var cell = Math.Max(1, Math.Floor(Width * _drawnAt / (qr.Size + 2 * Quiet))) / _drawnAt;
        var edge = Math.Floor((Width - cell * qr.Size) / 2 * _drawnAt) / _drawnAt;
        var cells = new GeometryGroup();
        for (var y = 0; y < qr.Size; y++)
            for (var x = 0; x < qr.Size; x++)
            {
                if (!qr[x, y]) continue;
                var from = x;
                while (x + 1 < qr.Size && qr[x + 1, y]) x++;
                cells.Children.Add(new RectangleGeometry { Rect = new Rect(edge + from * cell, edge + y * cell, (x - from + 1) * cell, cell) });
            }
        _dark.Data = cells;
    }
}
