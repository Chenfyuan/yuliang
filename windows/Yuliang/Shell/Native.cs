using System.Runtime.InteropServices;

namespace Yuliang.Shell;

/// <summary>WinUI 还没有托盘图标，只有这一块要直接用 Win32。</summary>
internal static class Native
{
    public delegate nint WindowProc(nint window, uint message, nint w, nint l);

    [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
    public struct WindowClass
    {
        public uint Size, Style;
        [MarshalAs(UnmanagedType.FunctionPtr)] public WindowProc Proc;
        public int ClassExtra, WindowExtra;
        public nint Instance, Icon, Cursor, Background;
        public string? Menu;
        public string Name;
        public nint SmallIcon;
    }

    [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
    public struct NotifyIconData
    {
        public uint Size;
        public nint Window;
        public uint Id, Flags, Callback;
        public nint Icon;
        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 128)] public string Tip;
        public uint State, StateMask;
        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 256)] public string Info;
        public uint Version;
        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 64)] public string InfoTitle;
        public uint InfoFlags;
        public Guid Guid;
        public nint BalloonIcon;
    }

    [StructLayout(LayoutKind.Sequential)]
    public struct NotifyIconIdentifier
    {
        public uint Size;
        public nint Window;
        public uint Id;
        public Guid Guid;
    }

    [StructLayout(LayoutKind.Sequential)]
    public struct Rect { public int Left, Top, Right, Bottom; }

    [StructLayout(LayoutKind.Sequential)]
    public struct IconInfo
    {
        public int IsIcon, HotspotX, HotspotY;
        public nint Mask, Color;
    }

    [StructLayout(LayoutKind.Sequential)]
    public struct BitmapInfo
    {
        public uint Size;
        public int Width, Height;
        public ushort Planes, BitCount;
        public uint Compression, ImageSize;
        public int XPerMeter, YPerMeter;
        public uint ColorsUsed, ColorsImportant, Colors;
    }

    [DllImport("user32", CharSet = CharSet.Unicode, ExactSpelling = true)] public static extern ushort RegisterClassExW(ref WindowClass c);
    [DllImport("user32", CharSet = CharSet.Unicode, ExactSpelling = true)] public static extern nint CreateWindowExW(uint exStyle, string name, string title, uint style, int x, int y, int w, int h, nint parent, nint menu, nint instance, nint param);
    [DllImport("user32", ExactSpelling = true)] public static extern nint DefWindowProcW(nint window, uint message, nint w, nint l);
    [DllImport("user32", ExactSpelling = true)] public static extern bool DestroyWindow(nint window);
    [DllImport("user32", CharSet = CharSet.Unicode, ExactSpelling = true)] public static extern uint RegisterWindowMessageW(string name);
    [DllImport("user32", ExactSpelling = true)] public static extern bool SetForegroundWindow(nint window);
    [DllImport("user32", ExactSpelling = true)] public static extern bool AllowSetForegroundWindow(uint process);
    [DllImport("user32", ExactSpelling = true)] public static extern uint GetDpiForWindow(nint window);
    [DllImport("user32", ExactSpelling = true)] public static extern int GetSystemMetricsForDpi(int index, uint dpi);
    [DllImport("user32", ExactSpelling = true)] public static extern nint CreateIconIndirect(ref IconInfo info);
    [DllImport("user32", ExactSpelling = true)] public static extern bool DestroyIcon(nint icon);
    [DllImport("user32", ExactSpelling = true)] public static extern nint GetWindowLongPtrW(nint window, int index);
    [DllImport("user32", ExactSpelling = true)] public static extern nint SetWindowLongPtrW(nint window, int index, nint value);
    [DllImport("gdi32", ExactSpelling = true)] public static extern nint CreateDIBSection(nint dc, ref BitmapInfo info, uint usage, out nint bits, nint section, uint offset);
    [DllImport("gdi32", ExactSpelling = true)] public static extern nint CreateBitmap(int w, int h, uint planes, uint bits, byte[]? data);
    [DllImport("gdi32", ExactSpelling = true)] public static extern bool DeleteObject(nint o);
    [DllImport("shell32", CharSet = CharSet.Unicode, ExactSpelling = true)] public static extern bool Shell_NotifyIconW(uint message, ref NotifyIconData data);
    [DllImport("shell32", ExactSpelling = true)] public static extern int Shell_NotifyIconGetRect(ref NotifyIconIdentifier id, out Rect rect);
    [DllImport("dwmapi", ExactSpelling = true)] public static extern int DwmSetWindowAttribute(nint window, uint attribute, ref int value, int size);
    [DllImport("kernel32", CharSet = CharSet.Unicode, ExactSpelling = true)] public static extern nint GetModuleHandleW(string? name);

    /// <summary>无边框窗口也用 Windows 11 的圆角。Windows 10 上会返回错误，忽略就行。</summary>
    public static void RoundCorners(nint window)
    {
        var round = 2;
        _ = DwmSetWindowAttribute(window, 33, ref round, sizeof(int));
    }
}
