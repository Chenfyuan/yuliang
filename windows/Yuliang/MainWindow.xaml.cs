using Microsoft.UI.Windowing;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Navigation;
using Windows.Graphics;
using WinRT.Interop;
using Yuliang.Host;
using Yuliang.Pages;
using Yuliang.Shell;

namespace Yuliang;

public sealed partial class MainWindow : Window
{
    private readonly nint _handle;
    private double _fitted;

    public MainWindow()
    {
        InitializeComponent();
        _handle = WindowNative.GetWindowHandle(this);
        ExtendsContentIntoTitleBar = true;
        SetTitleBar(AppTitleBar);
        AppWindow.SetIcon(Path.Combine(AppContext.BaseDirectory, "Assets", "yuliang.ico"));
        Place();
        ApplyLook();
        Root.Loaded += (_, _) =>
        {
            FitCaptionButtons();
            Root.XamlRoot.Changed += (_, _) => FitCaptionButtons();
        };
        Closed += (_, _) => Remember();
    }

    /// <summary>
    /// 换过显示比例、又没有重新登录 Windows 时，系统画的最小化、关闭按钮会停在旧的比例，和标题对不齐。
    /// 改一下标题栏高度再改回来，它就按现在的比例重画。
    /// </summary>
    private void FitCaptionButtons()
    {
        if (Root.XamlRoot is not { } root || root.RasterizationScale == _fitted) return;
        _fitted = root.RasterizationScale;
        AppWindow.TitleBar.PreferredHeightOption = TitleBarHeightOption.Tall;
        AppWindow.TitleBar.PreferredHeightOption = TitleBarHeightOption.Standard;
    }

    private double Scale => Native.GetDpiForWindow(_handle) / 96.0;

    /// <summary>用上次的大小，放在屏幕中间，不超出工作区。</summary>
    private void Place()
    {
        var settings = App.Current.Settings;
        var area = DisplayArea.GetFromWindowId(AppWindow.Id, DisplayAreaFallback.Nearest).WorkArea;
        var size = new SizeInt32(Math.Min((int)(settings.Width * Scale), area.Width), Math.Min((int)(settings.Height * Scale), area.Height));
        AppWindow.MoveAndResize(new(area.X + (area.Width - size.Width) / 2, area.Y + (area.Height - size.Height) / 2, size.Width, size.Height));
        if (AppWindow.Presenter is not OverlappedPresenter presenter) return;
        presenter.PreferredMinimumWidth = (int)(400 * Scale);
        presenter.PreferredMinimumHeight = (int)(400 * Scale);
    }

    private void Remember()
    {
        if (AppWindow.Presenter is not OverlappedPresenter { State: OverlappedPresenterState.Restored }) return;
        var settings = App.Current.Settings;
        (settings.Width, settings.Height) = (AppWindow.Size.Width / Scale, AppWindow.Size.Height / Scale);
        settings.Save();
    }

    public void BringToFront()
    {
        if (AppWindow.Presenter is OverlappedPresenter { State: OverlappedPresenterState.Minimized } presenter) presenter.Restore();
        Activate();
        Native.SetForegroundWindow(_handle);
    }

    public void ApplyLook()
    {
        (Root.RequestedTheme, AppWindow.TitleBar.PreferredTheme) = App.Current.Engine.State.Config.Look switch
        {
            Look.Light => (ElementTheme.Light, TitleBarTheme.Light),
            Look.Dark => (ElementTheme.Dark, TitleBarTheme.Dark),
            _ => (ElementTheme.Default, TitleBarTheme.UseDefaultAppMode),
        };
    }

    public void GoTo(Type page)
    {
        if (Pages.CurrentSourcePageType != page) Pages.Navigate(page);
    }

    private void OnNavigationLoaded(object sender, RoutedEventArgs e)
    {
        if (Navigation.SettingsItem is NavigationViewItem settings) settings.Content = "设置";
        if (Pages.Content is null) GoTo(typeof(OverviewPage));
        else Select(Pages.CurrentSourcePageType);
    }

    private void OnSelectionChanged(NavigationView sender, NavigationViewSelectionChangedEventArgs args)
    {
        var page = args.IsSettingsSelected ? typeof(SettingsPage) : ReferenceEquals(args.SelectedItem, SourcesItem) ? typeof(SourcesPage) : typeof(OverviewPage);
        if (Pages.CurrentSourcePageType != page) Pages.Navigate(page, null, args.RecommendedNavigationTransitionInfo);
    }

    private void OnNavigated(object sender, NavigationEventArgs e)
    {
        // 概览是首页，回到这里就没有上一页了，返回按钮跟着收起来
        if (e.SourcePageType == typeof(OverviewPage)) Pages.BackStack.Clear();
        Select(e.SourcePageType);
    }

    private void Select(Type page) => Navigation.SelectedItem = page == typeof(SettingsPage) ? Navigation.SettingsItem : page == typeof(SourcesPage) ? SourcesItem : OverviewItem;

    private void OnBack(TitleBar sender, object args)
    {
        if (Pages.CanGoBack) Pages.GoBack();
    }

    private void OnTogglePane(TitleBar sender, object args) => Navigation.IsPaneOpen = !Navigation.IsPaneOpen;
}
