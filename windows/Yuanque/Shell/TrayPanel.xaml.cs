using Microsoft.UI.Windowing;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Input;
using Windows.Graphics;
using WinRT.Interop;
using Yuanque.Host;
using Yuanque.Model;
using Yuanque.Pages;

namespace Yuanque.Shell;

/// <summary>点托盘图标弹出来的面板，样子和行为照着 Windows 11 自己的音量、网络面板。</summary>
public sealed partial class TrayPanel : Window
{
    private const int Margin = 12;
    private readonly nint _handle;
    private ScreenBox? _icon;
    private DateTime _hiddenAt;

    public TrayPanel()
    {
        InitializeComponent();
        Root.Language = Words.Tag;
        _handle = WindowNative.GetWindowHandle(this);
        var presenter = OverlappedPresenter.CreateForContextMenu();
        presenter.IsAlwaysOnTop = true;
        AppWindow.SetPresenter(presenter);
        AppWindow.IsShownInSwitchers = false;
        Native.RoundCorners(_handle);
        Activated += (_, e) =>
        {
            if (e.WindowActivationState == WindowActivationState.Deactivated) Hide();
        };
    }

    public Dashboard Board { get; } = App.Current.Dashboard;

    public void Toggle(ScreenBox? icon)
    {
        // 面板开着时点图标：先失去焦点自己收起来，紧接着才收到这次点击，不能又打开
        if (AppWindow.IsVisible || DateTime.UtcNow - _hiddenAt < TimeSpan.FromMilliseconds(300))
        {
            Hide();
            return;
        }
        _icon = icon;
        Root.RequestedTheme = App.Current.Engine.State.Config.Look switch { Look.Light => ElementTheme.Light, Look.Dark => ElementTheme.Dark, _ => ElementTheme.Default };
        Place();
        Activate();
        Native.SetForegroundWindow(_handle);
    }

    public void Hide()
    {
        if (!AppWindow.IsVisible) return;
        _hiddenAt = DateTime.UtcNow;
        AppWindow.Hide();
    }

    /// <summary>靠着托盘图标，离屏幕边缘 12，内容太多时不超出屏幕。</summary>
    private void Place()
    {
        var point = _icon is { } i ? new PointInt32((i.Left + i.Right) / 2, (i.Top + i.Bottom) / 2) : new PointInt32(int.MaxValue, int.MaxValue);
        var area = DisplayArea.GetFromPoint(point, DisplayAreaFallback.Primary).WorkArea;
        AppWindow.Move(new(area.X, area.Y));
        var scale = Native.GetDpiForWindow(_handle) / 96.0;
        // 第一次显示之前还没排过版，先给个大概，排完版会再摆一次
        var content = Body.ActualHeight > 0 ? Body.ActualHeight : 400;
        var margin = (int)(Margin * scale);
        var width = (int)Math.Ceiling(360 * scale);
        var height = Math.Min((int)Math.Ceiling(content * scale), area.Height - 2 * margin);
        var x = Math.Clamp((_icon is null ? area.X + area.Width : point.X) - width / 2, area.X + margin, area.X + area.Width - margin - width);
        // 任务栏在上面时贴着上边
        var y = _icon is not null && point.Y < area.Y ? area.Y + margin : area.Y + area.Height - margin - height;
        AppWindow.MoveAndResize(new(x, y, width, height));
    }

    private void OnBodySizeChanged(object sender, SizeChangedEventArgs e)
    {
        if (AppWindow.IsVisible) Place();
    }

    private void OnEscape(KeyboardAccelerator sender, KeyboardAcceleratorInvokedEventArgs args)
    {
        args.Handled = true;
        Hide();
    }

    private void OnOpen(object sender, RoutedEventArgs e) => App.Current.ShowMain();

    private void OnRefresh(object sender, RoutedEventArgs e) => App.Current.Engine.Refresh();

    private void OnSettings(object sender, RoutedEventArgs e) => App.Current.ShowMain(typeof(SettingsPage));
}
