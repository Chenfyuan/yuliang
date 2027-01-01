using Microsoft.UI.Windowing;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media.Animation;
using Microsoft.UI.Xaml.Navigation;
using Windows.Graphics;
using WinRT.Interop;
using Yuanque.Host;
using Yuanque.Model;
using Yuanque.Pages;
using Yuanque.Shell;

namespace Yuanque;

public sealed partial class MainWindow : Window
{
    private readonly nint _handle;
    private readonly List<AccountItem> _accounts = [];
    private (Type? Page, string? Which) _at;
    private double _fitted;

    public MainWindow()
    {
        InitializeComponent();
        Root.Language = Words.Tag;
        _handle = WindowNative.GetWindowHandle(this);
        ExtendsContentIntoTitleBar = true;
        SetTitleBar(AppTitleBar);
        AppWindow.SetIcon(Path.Combine(AppContext.BaseDirectory, "Assets", "yuanque.ico"));
        Place();
        ApplyLook();
        Root.Loaded += (_, _) =>
        {
            FitCaptionButtons();
            Root.XamlRoot.Changed += (_, _) => FitCaptionButtons();
        };
        App.Current.Refreshed += ShowAccounts;
        Root.ActualThemeChanged += (_, _) => ShowAccounts();
        Closed += (_, _) =>
        {
            App.Current.Refreshed -= ShowAccounts;
            Remember();
        };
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

    /// <summary>第一次打开时，概览的位置上是介绍页。</summary>
    private static Type Home => App.Current.Settings.Welcomed || App.Current.IsSample ? typeof(OverviewPage) : typeof(WelcomePage);

    public void GoHome() => GoTo(Home);

    public void GoTo(Type page, string? which = null, NavigationTransitionInfo? how = null)
    {
        if (_at == (page, which)) return;
        if (how is null) Pages.Navigate(page, which);
        else Pages.Navigate(page, which, how);
    }

    private void OnNavigationLoaded(object sender, RoutedEventArgs e)
    {
        if (Navigation.SettingsItem is NavigationViewItem settings) settings.Content = Words.Say("page.settings");
        ShowAccounts();
        if (Pages.Content is null) GoHome();
        else Select();
    }

    /// <summary>导航里的账户跟着数据走。正在看的账户没了，就回概览。</summary>
    private void ShowAccounts()
    {
        var accounts = App.Current.Dashboard.Accounts;
        foreach (var gone in _accounts.Where(i => accounts.All(a => a.Who != i.Who)).ToList())
        {
            if (ReferenceEquals(Navigation.SelectedItem, gone.Item)) Navigation.SelectedItem = null;
            Navigation.MenuItems.Remove(gone.Item);
            _accounts.Remove(gone);
            foreach (var past in Pages.BackStack.Where(p => p.Parameter as string == gone.Who.ToString()).ToList()) Pages.BackStack.Remove(past);
            if (_at == (typeof(AccountPage), gone.Who.ToString())) GoHome();
        }
        var first = Navigation.MenuItems.IndexOf(AccountsHeader) + 1;
        for (var i = 0; i < accounts.Count; i++)
        {
            if (i >= _accounts.Count || _accounts[i].Who != accounts[i].Who)
            {
                var item = new AccountItem(accounts[i].Who);
                _accounts.Insert(i, item);
                Navigation.MenuItems.Insert(first + i, item.Item);
            }
            _accounts[i].Update(accounts[i], Root.ActualTheme == ElementTheme.Dark, Navigation.IsPaneOpen);
        }
        AccountsHeader.Visibility = accounts.Count > 0 ? Visibility.Visible : Visibility.Collapsed;
    }

    private void OnPane(NavigationView sender, object args) => ShowAccounts();

    private void OnSelectionChanged(NavigationView sender, NavigationViewSelectionChangedEventArgs args)
    {
        if (args.SelectedItem is not NavigationViewItem item) return;
        var how = args.RecommendedNavigationTransitionInfo;
        if (args.IsSettingsSelected) GoTo(typeof(SettingsPage), how: how);
        else if (item == UsageItem) GoTo(typeof(UsagePage), how: how);
        else if (item == AddItem) GoTo(typeof(AddPage), how: how);
        else if (item.Tag is string account) GoTo(typeof(AccountPage), account, how);
        else GoTo(Home, how: how);
    }

    private void OnNavigated(object sender, NavigationEventArgs e)
    {
        _at = (e.SourcePageType, e.Parameter is string { Length: > 0 } which ? which : null);
        // 概览是首页，回到这里就没有上一页了，返回按钮跟着收起来
        if (e.SourcePageType == Home) Pages.BackStack.Clear();
        Select();
    }

    private void Select()
    {
        var (page, which) = _at;
        Navigation.SelectedItem = page == typeof(SettingsPage) ? Navigation.SettingsItem
            : page == typeof(UsagePage) ? UsageItem
            : page == typeof(AddPage) ? AddItem
            : page == typeof(AccountPage) ? _accounts.FirstOrDefault(i => i.Who.ToString() == which)?.Item
            : OverviewItem;
    }

    private void OnBack(TitleBar sender, object args)
    {
        if (Pages.CanGoBack) Pages.GoBack();
    }

    private void OnTogglePane(TitleBar sender, object args) => Navigation.IsPaneOpen = !Navigation.IsPaneOpen;
}
