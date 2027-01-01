using Microsoft.UI.Dispatching;
using Microsoft.UI.Windowing;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Controls.Primitives;
using WinRT.Interop;
using Yuanque.Host;
using Yuanque.Model;
using Yuanque.Pages;

namespace Yuanque.Shell;

/// <summary>托盘图标的右键菜单。菜单本身是 WinUI 的 MenuFlyout，需要一个看不见的小窗口托着它。</summary>
public sealed partial class TrayMenu
{
    private readonly Window _window = new() { Title = Words.Say("tray.menu") };
    private readonly Grid _anchor = new() { Language = Words.Tag };
    private readonly MenuFlyout _menu = new();
    private readonly nint _handle;

    public TrayMenu()
    {
        _window.Content = _anchor;
        _handle = WindowNative.GetWindowHandle(_window);
        var presenter = OverlappedPresenter.CreateForContextMenu();
        presenter.SetBorderAndTitleBar(false, false);
        presenter.IsAlwaysOnTop = true;
        _window.AppWindow.SetPresenter(presenter);
        _window.AppWindow.IsShownInSwitchers = false;
        Add(Words.Say("tray.open"), "\uE8A7", () => App.Current.ShowMain());
        Add(Words.Say("button.refresh"), "\uE72C", App.Current.Engine.Refresh);
        Add(Words.Say("page.settings"), "\uE713", () => App.Current.ShowMain(typeof(SettingsPage)));
        _menu.Items.Add(new MenuFlyoutSeparator());
        Add(Words.Say("button.quit"), "\uE7E8", App.Current.Quit);
        // 点“退出”时窗口可能先没了，这个事件才到
        _menu.Closed += (_, _) => _window.AppWindow?.Hide();
    }

    public void Show(int x, int y)
    {
        _anchor.RequestedTheme = App.Current.Engine.State.Config.Look switch { Look.Light => ElementTheme.Light, Look.Dark => ElementTheme.Dark, _ => ElementTheme.Default };
        _window.AppWindow.MoveAndResize(new(x, y, 1, 1));
        _window.Activate();
        // 不在前台的话，点别处菜单不会收起来
        Native.SetForegroundWindow(_handle);
        if (_anchor.IsLoaded) Open();
        else _anchor.Loaded += (_, _) => Open();
    }

    public void Close() => _window.Close();

    private void Open() => _menu.ShowAt(_anchor, new FlyoutShowOptions { Placement = FlyoutPlacementMode.TopEdgeAlignedRight });

    private void Add(string text, string glyph, Action action)
    {
        var item = new MenuFlyoutItem { Text = text, Icon = new FontIcon { Glyph = glyph } };
        // 等菜单自己收完再做，不然“退出”会在菜单还没关好时把它拆掉
        item.Click += (_, _) => _window.DispatcherQueue.TryEnqueue(DispatcherQueuePriority.Low, () => action());
        _menu.Items.Add(item);
    }
}
