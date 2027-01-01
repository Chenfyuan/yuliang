using System.Runtime.InteropServices;
using Yuanque.Model;

namespace Yuanque.Shell;

public readonly record struct ScreenBox(int Left, int Top, int Right, int Bottom);

/// <summary>托盘图标。左键开面板，右键出菜单。</summary>
public sealed partial class TrayIcon : IDisposable
{
    private const uint Callback = 0x8001, Add = 0, Modify = 1, Delete = 2, SetVersion = 4;
    private const uint HasMessage = 1, HasIcon = 2, HasTip = 4, HasInfo = 0x10, ShowTip = 0x80;
    private readonly Native.WindowProc _proc;
    private readonly Action _onClick, _onNotification;
    private readonly Action<int, int> _onMenu;
    private readonly uint _taskbarCreated = Native.RegisterWindowMessageW("TaskbarCreated");
    private readonly nint _window;
    private (string Tip, double? Left) _shown = (Words.Say("app.name"), null);
    private (int Size, int Left, bool Light)? _drawn;
    private readonly nint _appIcon;
    private nint _icon;

    public TrayIcon(Action onClick, Action<int, int> onMenu, Action onNotification)
    {
        (_onClick, _onMenu, _onNotification) = (onClick, onMenu, onNotification);
        _proc = OnMessage;
        var instance = Native.GetModuleHandleW(null);
        var type = new Native.WindowClass { Size = (uint)Marshal.SizeOf<Native.WindowClass>(), Proc = _proc, Instance = instance, Name = "YuanqueTray" };
        Native.RegisterClassExW(ref type);
        // 要收得到“任务栏重启了”的广播，所以是一个不显示的普通窗口，不能是纯消息窗口
        _window = Native.CreateWindowExW(0, type.Name, "", 0, 0, 0, 0, 0, 0, 0, instance, 0);
        _appIcon = Native.LoadImageW(0, Path.Combine(AppContext.BaseDirectory, "Assets", "yuanque.ico"), 1, 48, 48, 0x10);
        Show();
    }

    public void Update(string tip, double? left)
    {
        _shown = (tip, left);
        Draw();
        var data = Data(HasIcon | HasTip | ShowTip);
        Native.Shell_NotifyIconW(Modify, ref data);
    }

    /// <summary>
    /// 系统通知。Windows 10 和 11 会把它显示成普通的通知，也进通知中心。
    /// Windows App SDK 自己的通知接口要另装一个系统组件，自带运行库的程序用不了。
    /// </summary>
    public void Notify(string title, string text)
    {
        var data = Data(HasInfo);
        // 用应用自己的大图标，不用托盘上那个圈
        data.InfoFlags = 0x4 | 0x20;
        data.BalloonIcon = _appIcon;
        data.InfoTitle = Cut(title, 63);
        data.Info = Cut(text, 255);
        Native.Shell_NotifyIconW(Modify, ref data);
    }

    /// <summary>图标在屏幕上的位置。收在折叠区里时是那个小箭头的位置。</summary>
    public ScreenBox? Bounds
    {
        get
        {
            var id = new Native.NotifyIconIdentifier { Size = (uint)Marshal.SizeOf<Native.NotifyIconIdentifier>(), Window = _window, Id = 1 };
            return Native.Shell_NotifyIconGetRect(ref id, out var r) == 0 ? new(r.Left, r.Top, r.Right, r.Bottom) : null;
        }
    }

    public void Dispose()
    {
        var data = Data(0);
        Native.Shell_NotifyIconW(Delete, ref data);
        Native.DestroyWindow(_window);
        if (_icon != 0) Native.DestroyIcon(_icon);
        if (_appIcon != 0) Native.DestroyIcon(_appIcon);
    }

    private void Show()
    {
        Draw();
        var data = Data(HasMessage | HasIcon | HasTip | ShowTip);
        Native.Shell_NotifyIconW(Add, ref data);
        data.Version = 4;
        Native.Shell_NotifyIconW(SetVersion, ref data);
    }

    private void Draw()
    {
        var wanted = (Native.GetSystemMetricsForDpi(49, Native.GetDpiForWindow(_window)), _shown.Left is { } left ? (int)Math.Ceiling(left) : -1, GaugeIcon.TaskbarIsLight);
        if (wanted == _drawn) return;
        _drawn = wanted;
        var old = _icon;
        _icon = GaugeIcon.Draw(wanted.Item1, _shown.Left, wanted.Item3);
        if (old != 0) Native.DestroyIcon(old);
    }

    private Native.NotifyIconData Data(uint flags) => new()
    {
        Size = (uint)Marshal.SizeOf<Native.NotifyIconData>(),
        Window = _window,
        Id = 1,
        Flags = flags,
        Callback = Callback,
        Icon = _icon,
        Tip = Cut(_shown.Tip, 127),
        Info = "",
        InfoTitle = "",
    };

    private static string Cut(string text, int most) => text.Length <= most ? text : text[..(most - 1)] + "…";

    private nint OnMessage(nint window, uint message, nint w, nint l)
    {
        if (message == _taskbarCreated) Show();
        // 系统的深浅色或缩放变了，图标要重画
        else if (message is 0x001A or 0x02E0 && _window != 0) Update(_shown.Tip, _shown.Left);
        else if (message == Callback)
        {
            switch ((uint)l & 0xFFFF)
            {
                case 0x0400 or 0x0401: _onClick(); break;
                case 0x007B: _onMenu((short)(w & 0xFFFF), (short)((w >> 16) & 0xFFFF)); break;
                case 0x0405: _onNotification(); break;
            }
            return 0;
        }
        return Native.DefWindowProcW(window, message, w, l);
    }
}
