using System.Runtime.InteropServices;
using Microsoft.Win32;

namespace Yuanque.Shell;

internal readonly record struct Rgb(byte R, byte G, byte B);

/// <summary>画成位图的小圆环：一圈表示还剩多少。托盘图标和导航里的账户图标用它。</summary>
internal static class GaugeIcon
{
    public static bool TaskbarIsLight
    {
        get
        {
            using var key = Registry.CurrentUser.OpenSubKey(@"Software\Microsoft\Windows\CurrentVersion\Themes\Personalize");
            return key?.GetValue("SystemUsesLightTheme") is 1;
        }
    }

    /// <summary>托盘图标的句柄，用完要 DestroyIcon。颜色跟着任务栏的深浅走，快用完时变红。</summary>
    public static nint Draw(int size, double? left, bool lightTaskbar)
    {
        var info = new Native.BitmapInfo { Size = 40, Width = size, Height = -size, Planes = 1, BitCount = 32 };
        var color = Native.CreateDIBSection(0, ref info, 0, out var bits, 0, 0);
        Rgb ink = lightTaskbar ? new(0x1A, 0x1A, 0x1A) : new(0xFF, 0xFF, 0xFF), low = lightTaskbar ? new(0xC4, 0x2B, 0x1C) : new(0xFF, 0x99, 0xA4);
        // 快用完时整个圈都变红，只有一小截变红在托盘里看不出来
        var pixels = left <= 5 ? Pixels(size, left, low, low, 0.6, 0.29) : Pixels(size, left, ink, ink, 0.35, 0.29);
        Marshal.Copy(pixels, 0, bits, pixels.Length);
        var mask = Native.CreateBitmap(size, size, 1, 1, new byte[(size + 15) / 16 * 2 * size]);
        var icon = new Native.IconInfo { IsIcon = 1, Mask = mask, Color = color };
        var handle = Native.CreateIconIndirect(ref icon);
        Native.DeleteObject(mask);
        Native.DeleteObject(color);
        return handle;
    }

    /// <summary>BGRA，透明度已经预乘。left 是 null 时只画底圈。inside 是内圈半径占边长的多少，越大越细。</summary>
    internal static byte[] Pixels(int size, double? left, Rgb fill, Rgb track, double faint, double inside)
    {
        var share = Math.Clamp((left ?? 0) / 100, 0, 1);
        // 还剩一点点时也要看得见
        if (left > 0) share = Math.Max(share, 0.04);

        var pixels = new byte[size * size * 4];
        double center = size / 2.0, outer = size * 0.47, inner = size * inside;
        const int Fine = 4;
        for (var y = 0; y < size; y++)
            for (var x = 0; x < size; x++)
            {
                double full = 0, dim = 0;
                for (var i = 0; i < Fine * Fine; i++)
                {
                    double dx = x + (i % Fine + 0.5) / Fine - center, dy = y + (i / Fine + 0.5) / Fine - center;
                    var r = Math.Sqrt(dx * dx + dy * dy);
                    if (r > outer || r < inner) continue;
                    // 从正上方顺时针
                    var turn = (Math.Atan2(dx, -dy) / (2 * Math.PI) + 1) % 1;
                    if (turn < share) full++; else dim++;
                }
                full /= Fine * Fine;
                dim *= faint / (Fine * Fine);
                var alpha = full + dim;
                var at = (y * size + x) * 4;
                // 图标位图要预乘透明度
                pixels[at] = (byte)Math.Round(fill.B * full + track.B * dim);
                pixels[at + 1] = (byte)Math.Round(fill.G * full + track.G * dim);
                pixels[at + 2] = (byte)Math.Round(fill.R * full + track.R * dim);
                pixels[at + 3] = (byte)Math.Round(255 * alpha);
            }
        return pixels;
    }
}
