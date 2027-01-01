using System.Diagnostics;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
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
    private string? _syncError, _inviteError;
    private string _phones = "";
    private bool _reveal;

    public SettingsPage()
    {
        InitializeComponent();
        ScanCard.SizeChanged += (_, _) => Reveal();
    }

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
        ShowPhones(state.Config);

        var on = state.Config.Server != "";
        var link = state.Links.GetValueOrDefault(Engine.Server);
        SyncCard.Description = !on ? Words.Say("settings.server.off") : link?.Problem ?? (link?.OkAt is { } at ? Words.Say("settings.server.synced", ("updated", Format.Ago(at, DateTimeOffset.UtcNow))) : Words.Say("settings.server.syncing"));
        SyncResult.Description = _syncError ?? "";
        SyncButton.Content = Words.Say(on && AddressBox.Text.Trim() == "" ? "settings.server.stop" : "settings.server.connect");
        SyncButton.IsEnabled = !SyncBusy.IsActive && (on || AddressBox.Text.Trim() != "");
    }

    private void ShowPhones(Config config)
    {
        // 有自己的后端时手机直接连后端，这台电脑不用听，也就没有开关
        var (viaServer, invite) = (config.Server != "", _engine.Inviting);
        var open = viaServer || config.Phones;
        PhoneSwitch.Visibility = viaServer ? Visibility.Collapsed : Visibility.Visible;
        PhoneSwitch.IsOn = config.Phones;
        PhoneCard.Description = Words.Say(viaServer ? "phone.viaServer" : config.Phones ? "sync.phone.on" : "phone.off");

        static Visibility When(bool yes) => yes ? Visibility.Visible : Visibility.Collapsed;
        ScanCard.Visibility = When(open && invite is not null);
        if (invite is not null)
        {
            ScanCode.Text = invite.Link;
            ScanPair.Text = invite.Pair.Code;
            ScanAddress.Text = string.Join("\n", invite.Addresses);
        }
        var phones = viaServer ? [] : _engine.Phones.All;
        ConnectCard.Visibility = When(open && (invite is null || phones.Count > 0));
        ConnectCard.Header = viaServer ? Words.Say("phone.connect") : Words.Say("sync.phones");
        ConnectCard.Description = _inviteError ?? (viaServer || phones.Count > 0 ? "" : Words.Say("sync.phones.none"));
        ConnectButton.Visibility = When(invite is null);
        PhonesCard.Visibility = When(open && phones.Count > 0);
        StuckCard.Visibility = When(!viaServer && open && phones.Count == 0);

        // 每次刷新都重画会丢焦点，名单没变就只换时间
        var now = string.Join("|", phones.Select(p => p.Hash));
        if (now != _phones)
        {
            _phones = now;
            PhoneList.Children.Clear();
            foreach (var phone in phones) PhoneList.Children.Add(PhoneRow(phone));
        }
        foreach (var (row, phone) in PhoneList.Children.Zip(phones)) ((TextBlock)((StackPanel)((Grid)row).Children[0]).Children[1]).Text = Words.Say("sync.phones.last", ("past", Format.Past(phone.SeenAt ?? phone.PairedAt, DateTimeOffset.UtcNow)));
    }

    private Grid PhoneRow(Phone phone)
    {
        var words = new StackPanel { VerticalAlignment = VerticalAlignment.Center };
        words.Children.Add(new TextBlock { Text = phone.Name, TextTrimming = TextTrimming.CharacterEllipsis });
        words.Children.Add(new TextBlock { Style = (Style)Application.Current.Resources["SecondaryCaptionStyle"] });
        var button = new Button { Content = Words.Say("button.disconnect"), VerticalAlignment = VerticalAlignment.Center };
        AutomationProperties.SetName(button, Words.Say("phone.remove.named", ("phone", phone.Name)));
        button.Click += async (_, _) => await Disconnect(phone);
        var row = new Grid { ColumnSpacing = 12, ColumnDefinitions = { new() { Width = new(1, GridUnitType.Star) }, new() { Width = GridLength.Auto } } };
        Grid.SetColumn(button, 1);
        row.Children.Add(words);
        row.Children.Add(button);
        return row;
    }

    private async Task Disconnect(Phone phone)
    {
        var sure = new ContentDialog
        {
            Title = Words.Say("sync.remove.title", ("phone", phone.Name)),
            Content = new TextBlock { TextWrapping = TextWrapping.Wrap, Text = Words.Say("sync.remove.note") },
            PrimaryButtonText = Words.Say("button.disconnect"),
            CloseButtonText = Words.Say("button.cancel"),
            DefaultButton = ContentDialogButton.Close,
            Style = (Style)Application.Current.Resources["DefaultContentDialogStyle"],
            XamlRoot = XamlRoot,
            RequestedTheme = ActualTheme,
        };
        if (await sure.ShowAsync() == ContentDialogResult.Primary) _engine.Phones.Remove(phone.Hash);
    }

    private async void OnPhone(object sender, RoutedEventArgs e)
    {
        var on = PhoneSwitch.IsOn;
        if (on == _engine.State.Config.Phones) return;
        _engine.SharePhones(on);
        // 展开时会自己去要码
        if (!on || !PhoneCard.IsExpanded) PhoneCard.IsExpanded = on;
        else await InviteFirst();
    }

    /// <summary>还没有手机连着时，展开就是来扫码的。</summary>
    private async void OnPhoneOpened(object? sender, EventArgs e) => await InviteFirst();

    private async Task InviteFirst()
    {
        var config = _engine.State.Config;
        if (_engine.Inviting is null && (config.Server != "" || (config.Phones && _engine.Phones.All.Count == 0))) await Invite();
    }

    private async void OnInvite(object sender, RoutedEventArgs e) => await Invite();

    private async Task Invite()
    {
        _inviteError = await Task.Run(_engine.Invite);
        _reveal = true;
        Show();
        Reveal();
    }

    /// <summary>二维码在页面最下面，展开后多半在窗口外面，排好了就滚过去。</summary>
    private void Reveal()
    {
        if (!_reveal || ScanCard.Visibility == Visibility.Collapsed || ScanCard.ActualHeight <= 0) return;
        _reveal = false;
        DispatcherQueue.TryEnqueue(Microsoft.UI.Dispatching.DispatcherQueuePriority.Low, () =>
        {
            // 展开的动画还在移动里面的卡片，按它算会只滚到一半，所以按外面这张算
            var bottom = PhoneCard.TransformToVisual(this).TransformPoint(new(0, PhoneCard.ActualHeight)).Y;
            if (bottom > ActualHeight) PhoneCard.StartBringIntoView(new() { VerticalAlignmentRatio = 0 });
        });
    }

    private void OnFirewall(object sender, RoutedEventArgs e) =>
        Process.Start(new ProcessStartInfo("control.exe", "/name Microsoft.WindowsFirewall /page pageConfigureApps") { UseShellExecute = true });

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
