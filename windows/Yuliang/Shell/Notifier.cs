using Microsoft.Windows.AppNotifications;
using Microsoft.Windows.AppNotifications.Builder;

namespace Yuliang.Shell;

/// <summary>系统通知。用不了 Windows App SDK 的通知时，改由托盘图标弹。</summary>
public sealed partial class Notifier : IDisposable
{
    private readonly TrayIcon _tray;
    private readonly bool _native;

    public Notifier(TrayIcon tray, Action onClick)
    {
        _tray = tray;
        try
        {
            if (!AppNotificationManager.IsSupported()) return;
            AppNotificationManager.Default.NotificationInvoked += (_, _) => onClick();
            AppNotificationManager.Default.Register("余量", new Uri(Path.Combine(AppContext.BaseDirectory, "Assets", "yuliang.png")));
            _native = true;
        }
        catch (System.Runtime.InteropServices.COMException) { /* 用托盘的 */ }
    }

    public void Show(string title, string text)
    {
        if (_native) AppNotificationManager.Default.Show(new AppNotificationBuilder().AddText(title).AddText(text).BuildNotification());
        else _tray.Notify(title, text);
    }

    /// <summary>退出时收回。以后点通知，系统会重新把余量打开。</summary>
    public void Dispose()
    {
        if (_native) AppNotificationManager.Default.Unregister();
    }

    public static void Unregister()
    {
        try { if (AppNotificationManager.IsSupported()) AppNotificationManager.Default.UnregisterAll(); }
        catch (System.Runtime.InteropServices.COMException) { /* 没登记过 */ }
    }
}
