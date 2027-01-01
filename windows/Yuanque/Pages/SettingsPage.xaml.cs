using System.Diagnostics;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Navigation;
using Yuanque.Host;
using Yuanque.Model;
using Yuanque.Shell;

namespace Yuanque.Pages;

public sealed partial class SettingsPage : Page
{
    private readonly Engine _engine = App.Current.Engine;
    private static readonly string[] Languages = ["", "zh", "en"];
    // 打开时用的那个，换过又换回来就不用重新打开
    private static readonly string Running = App.Current.Settings.Language ?? "";
    private string? _syncError;

    public SettingsPage() => InitializeComponent();

    private string Version { get; } = Words.Say("settings.version", ("version", typeof(SettingsPage).Assembly.GetName().Version!.ToString(3)));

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
        LanguageBox.SelectedIndex = Math.Max(0, Array.IndexOf(Languages, App.Current.Settings.Language));
        AlertSwitch.IsOn = state.Config.Alerts;
        BackSwitch.IsOn = state.Config.Back;

        var on = state.Config.Server != "";
        var link = state.Links.GetValueOrDefault(Engine.Server);
        SyncCard.Description = !on ? Words.Say("settings.server.off") : link?.Problem ?? (link?.OkAt is { } at ? Words.Say("settings.server.synced", ("updated", Format.Ago(at, DateTimeOffset.UtcNow))) : Words.Say("settings.server.syncing"));
        SyncResult.Description = _syncError ?? "";
        SyncButton.Content = Words.Say(on && AddressBox.Text.Trim() == "" ? "settings.server.stop" : "settings.server.connect");
        SyncButton.IsEnabled = !SyncBusy.IsActive && (on || AddressBox.Text.Trim() != "");
    }

    private void OnLook(object sender, SelectionChangedEventArgs e)
    {
        var look = (Look)LookBox.SelectedIndex;
        if (LookBox.SelectedIndex < 0 || look == _engine.State.Config.Look) return;
        _engine.Configure(c => c with { Look = look });
        App.Current.ApplyLook();
    }

    private void OnLanguage(object sender, SelectionChangedEventArgs e)
    {
        if (LanguageBox.SelectedIndex < 0) return;
        var language = Languages[LanguageBox.SelectedIndex];
        if (language != App.Current.Settings.Language)
        {
            App.Current.Settings.Language = language;
            App.Current.Settings.Save();
        }
        var changed = language != Running;
        LanguageCard.Description = changed ? Words.Say("settings.language.note") : "";
        ReopenButton.Visibility = changed ? Visibility.Visible : Visibility.Collapsed;
    }

    private void OnReopen(object sender, RoutedEventArgs e) => App.Current.Reopen();

    private void OnAlerts(object sender, RoutedEventArgs e)
    {
        if (AlertSwitch.IsOn != _engine.State.Config.Alerts) _engine.Configure(c => c with { Alerts = AlertSwitch.IsOn });
    }

    private void OnBack(object sender, RoutedEventArgs e)
    {
        if (BackSwitch.IsOn != _engine.State.Config.Back) _engine.Configure(c => c with { Back = BackSwitch.IsOn });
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
        var (address, code) = (AddressBox.Text, CodeBox.Text);
        SyncBusy.IsActive = true;
        Show();
        _syncError = await Task.Run(() => _engine.SaveServer(address, code));
        SyncBusy.IsActive = false;
        if (_syncError is null) CodeBox.Text = "";
        Show();
    }

    private void OnOpenFolder(object sender, RoutedEventArgs e) => Process.Start(new ProcessStartInfo(new Home().Dir) { UseShellExecute = true });
}
