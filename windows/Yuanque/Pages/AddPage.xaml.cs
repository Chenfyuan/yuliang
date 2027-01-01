using CommunityToolkit.WinUI.Controls;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Navigation;
using Yuanque.Controls;
using Yuanque.Host;
using Yuanque.Model;
using Yuanque.Shell;

namespace Yuanque.Pages;

/// <summary>支持哪些服务，哪些已经加了，没加的差哪一步，还能不能再加一个。</summary>
public sealed partial class AddPage : Page
{
    /// <param name="More">已经有一个了，再加一个。填 Key 的服务和“添加”用同一个按钮，这里是 null。</param>
    private sealed record Row(Provider Provider, SettingsCard Card, DoneMark Done, Button Button, SettingsCard? More);

    private readonly Engine _engine = App.Current.Engine;
    private readonly List<Row> _rows = [];
    private string? _joined;

    public AddPage()
    {
        InitializeComponent();
        foreach (var provider in Kinds.All)
        {
            var (done, button) = (new DoneMark { Text = Words.Say("state.added") }, new Button());
            var side = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 12 };
            side.Children.Add(done);
            side.Children.Add(button);
            var row = new Row(provider, new() { Header = provider.Name(), HeaderIcon = new FontIcon { Glyph = AccountView.GlyphOf(provider) }, Content = side }, done, button, provider.CanRepeat() && !provider.IsKeyed() ? Another(provider) : null);
            button.Click += async (_, _) => await Add(provider);
            _rows.Add(row);
            var list = provider.IsKeyed() ? Keys : Tools;
            list.Children.Add(row.Card);
            if (row.More is not null) list.Children.Add(row.More);
        }
    }

    private SettingsCard Another(Provider provider)
    {
        var button = new Button { Content = Words.Say("button.signIn") };
        AutomationProperties.SetName(button, Words.Say("account.signInAnother", ("provider", provider.Name())));
        button.Click += async (_, _) => await Join(provider);
        return new()
        {
            Header = Words.Say("account.signInAnother", ("provider", provider.Name())), Description = Words.Say("account.signInAnother.note"),
            HeaderIcon = new FontIcon { Glyph = "\uE8FA" }, Content = button,
        };
    }

    protected override void OnNavigatedTo(NavigationEventArgs e)
    {
        App.Current.Refreshed += Show;
        Show();
    }

    protected override void OnNavigatedFrom(NavigationEventArgs e) => App.Current.Refreshed -= Show;

    private void Show()
    {
        var state = _engine.State;
        foreach (var row in _rows)
        {
            var (done, text, button) = Say(state, row.Provider);
            row.Card.Description = text;
            row.Done.Visibility = Shown(done && (button == "" || row.Provider.IsKeyed()));
            row.Button.Visibility = Shown(button != "");
            row.Button.Content = button;
            AutomationProperties.SetName(row.Button, $"{button} {row.Provider.Name()}");
            if (row.More is null) continue;
            // 平时用的那个装好、登录了，才谈得上再登录一个
            row.More.Visibility = Shown(state.Config.Accounts.Any(a => a.Provider == row.Provider && state.Links.GetValueOrDefault(a.Id) is { Missing: false }));
            row.More.IsEnabled = state.Joining is null;
        }
        WslNote.Visibility = Shown(state.SleepingWsl.Count > 0);
        WslNote.Text = Words.Say("add.wsl", ("distros", Words.Names(state.SleepingWsl)));
        ShowJoining(state);
    }

    private static Visibility Shown(bool value) => value ? Visibility.Visible : Visibility.Collapsed;

    /// <summary>登录在另一个窗口里进行，这里说等着什么、成了没有。</summary>
    private void ShowJoining(AppState state)
    {
        if (state.Joining is { } joining)
        {
            _joined = joining.Account.Id;
            (Waiting.Severity, Waiting.Title) = (InfoBarSeverity.Informational, Words.Say("add.waiting", ("name", joining.Account.Name)));
            Waiting.Message = Words.Say("add.waiting.text");
            (WaitingButton.Visibility, Waiting.IsClosable, Waiting.IsOpen) = (Visibility.Visible, false, true);
            return;
        }
        if (_joined is not { } id) return;
        _joined = null;
        var account = state.Config.Find(id);
        (Waiting.Severity, Waiting.Title) = account is null ? (InfoBarSeverity.Informational, Words.Say("add.notAdded")) : (InfoBarSeverity.Success, Words.Say("add.added", ("name", account.Who.Full)));
        Waiting.Message = account is null ? Words.Say("add.notAdded.text") : Words.Say("add.added.text");
        (WaitingButton.Visibility, Waiting.IsClosable, Waiting.IsOpen) = (Visibility.Collapsed, true, true);
    }

    private (bool Done, string Text, string Button) Say(AppState state, Provider provider)
    {
        var accounts = state.Config.Accounts.Where(a => a.Provider == provider).ToList();
        if (provider.IsKeyed())
        {
            var what = Words.Cap(Words.Say(provider == Provider.MiniMax ? "add.minimax" : provider == Provider.Moonshot ? "add.moonshot" : "quota.balance"));
            if (accounts.Count == 0) return (false, what, Words.Say("button.addKey"));
            var problem = accounts.Select(a => (a.Who, state.Links.GetValueOrDefault(a.Id)?.Problem)).FirstOrDefault(x => x.Problem is not null);
            return (true, problem.Problem is { } p ? (accounts.Count > 1 ? Words.Say("add.problem", ("name", problem.Who.Full), ("problem", p)) : p) : accounts.Count > 1 ? Words.Count("add.accounts", accounts.Count) : what, Words.Say("button.addAnother"));
        }
        if (state.Config.First(provider) is not { } first) return (false, Words.Say("add.useHere"), Words.Say("button.add"));
        var link = state.Links.GetValueOrDefault(first.Id);
        var seen = state.Readings.Any(r => r.Account == first.Id);
        if (link is null) return (seen, Words.Say("add.checking"), "");
        if (link.Problem is null) return (true, link.Plan is { } plan ? Words.Say("add.yourPlan", ("plan", plan)) : Words.Say("add.reading"), "");
        if (link.Missing) return (seen, Words.Say(link.Fix is null ? "add.notHere" : "add.noTerminal"), link.Fix?.Button ?? "");
        return (seen, link.Problem, link.Fix?.Button ?? "");
    }

    private async Task Add(Provider provider)
    {
        var state = _engine.State;
        if (provider.IsKeyed()) await KeyDialog.Ask(provider, XamlRoot);
        else if (state.Config.First(provider) is not { } first) _engine.Track(provider);
        else if (state.Links.GetValueOrDefault(first.Id)?.Fix is { } fix) await FixDialog.Ask(fix, XamlRoot);
    }

    private async Task Join(Provider provider)
    {
        var hint = Words.Say("account.joinHint", ("provider", provider.Name()));
        if (!await NameDialog.Ask(Words.Say("account.signInAnother", ("provider", provider.Name())), Words.Say("button.next"), "", hint, name => Task.Run(() => _engine.StartJoining(provider, name)), XamlRoot)) return;
        if (_engine.State.Joining is { } joining && !await FixDialog.Ask(joining.Fix, XamlRoot)) await Task.Run(_engine.StopJoining);
    }

    private async void OnStopWaiting(object sender, RoutedEventArgs e) => await Task.Run(_engine.StopJoining);
}
