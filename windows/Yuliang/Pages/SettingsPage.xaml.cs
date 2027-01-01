using System.Diagnostics;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Navigation;
using Yuliang.Host;
using Yuliang.Model;
using Yuliang.Shell;

namespace Yuliang.Pages;

public sealed partial class SettingsPage : Page
{
    private readonly Engine _engine = App.Current.Engine;
    private string? _syncError;

    public SettingsPage() => InitializeComponent();

    private string Version { get; } = "1.0.0";

    protected override void OnNavigatedTo(NavigationEventArgs e)
    {
        AddressBox.Text = _engine.State.Config.Server;
        StartupSwitch.IsOn = Autostart.Enabled;
        App.Current.Refreshed += Show;
        Show();
    }

    protected override void OnNavigatedFrom(NavigationEventArgs e) => App.Current.Refreshed -= Show;

    private void Show()
    {
        var state = _engine.State;
        LookBox.SelectedIndex = (int)state.Config.Look;
        AlertSwitch.IsOn = state.Config.Alerts;

        var on = state.Config.Server != "";
        var link = state.Links.GetValueOrDefault(Engine.Server);
        SyncCard.Description = !on ? "填上你自己的后端，手机和其他电脑就能看到同一份额度" : link?.Problem ?? (link?.OkAt is { } at ? $"已同步，{Format.Ago(at, DateTimeOffset.UtcNow)}" : "正在同步");
        TokenBox.PlaceholderText = on ? "已保存" : "";
        SyncResult.Description = _syncError ?? "";
        SyncButton.Content = on && AddressBox.Text.Trim() == "" ? "停用同步" : "连接并保存";
        SyncButton.IsEnabled = !SyncBusy.IsActive && (on || AddressBox.Text.Trim() != "");
    }

    private void OnLook(object sender, SelectionChangedEventArgs e)
    {
        var look = (Look)LookBox.SelectedIndex;
        if (LookBox.SelectedIndex < 0 || look == _engine.State.Config.Look) return;
        _engine.Configure(c => c with { Look = look });
        App.Current.ApplyLook();
    }

    private void OnAlerts(object sender, RoutedEventArgs e)
    {
        if (AlertSwitch.IsOn != _engine.State.Config.Alerts) _engine.Configure(c => c with { Alerts = AlertSwitch.IsOn });
    }

    private void OnStartup(object sender, RoutedEventArgs e)
    {
        if (StartupSwitch.IsOn != Autostart.Enabled) Autostart.Enabled = StartupSwitch.IsOn;
    }

    private void OnSyncEdited(object sender, RoutedEventArgs e)
    {
        _syncError = null;
        Show();
    }

    private async void OnSync(object sender, RoutedEventArgs e)
    {
        var (address, token) = (AddressBox.Text, TokenBox.Password);
        SyncBusy.IsActive = true;
        Show();
        _syncError = await Task.Run(() => _engine.SaveServer(address, token));
        SyncBusy.IsActive = false;
        if (_syncError is null) TokenBox.Password = "";
        Show();
    }

    private void OnOpenFolder(object sender, RoutedEventArgs e) => Process.Start(new ProcessStartInfo(new Home().Dir) { UseShellExecute = true });
}
