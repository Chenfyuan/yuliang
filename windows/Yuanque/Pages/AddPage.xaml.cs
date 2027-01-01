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
            var (done, button) = (new DoneMark { Text = "已添加" }, new Button());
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
        var button = new Button { Content = "登录" };
        AutomationProperties.SetName(button, $"再登录一个 {provider.Name()} 账号");
        button.Click += async (_, _) => await Join(provider);
        return new()
        {
            Header = $"再登录一个 {provider.Name()} 账号", Description = "比如公司的和自己的，分开显示。登录由官方程序完成",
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
        WslNote.Text = $"工具装在 WSL 里的话，先打开 {string.Join("、", state.SleepingWsl)}，几分钟内会自动查到。";
        ShowJoining(state);
    }

    private static Visibility Shown(bool value) => value ? Visibility.Visible : Visibility.Collapsed;

    /// <summary>登录在另一个窗口里进行，这里说等着什么、成了没有。</summary>
    private void ShowJoining(AppState state)
    {
        if (state.Joining is { } joining)
        {
            _joined = joining.Account.Id;
            (Waiting.Severity, Waiting.Title) = (InfoBarSeverity.Informational, $"等你登录“{joining.Account.Name}”");
            Waiting.Message = "在刚打开的窗口和浏览器里登录完，这里会自动加上。10 分钟内没登录就算了，不会留下什么。";
            (WaitingButton.Visibility, Waiting.IsClosable, Waiting.IsOpen) = (Visibility.Visible, false, true);
            return;
        }
        if (_joined is not { } id) return;
        _joined = null;
        var account = state.Config.Find(id);
        (Waiting.Severity, Waiting.Title) = account is null ? (InfoBarSeverity.Informational, "没有添加") : (InfoBarSeverity.Success, $"{account.Who.Full} 已添加");
        Waiting.Message = account is null ? "没等到登录，随时可以再试。" : "第一次读额度要几秒。";
        (WaitingButton.Visibility, Waiting.IsClosable, Waiting.IsOpen) = (Visibility.Collapsed, true, true);
    }

    private (bool Done, string Text, string Button) Say(AppState state, Provider provider)
    {
        var accounts = state.Config.Accounts.Where(a => a.Provider == provider).ToList();
        if (provider.IsKeyed())
        {
            var what = provider == Provider.MiniMax ? "套餐额度，填订阅 Key" : provider == Provider.Moonshot ? "开放平台的余额" : "余额";
            if (accounts.Count == 0) return (false, what, "填 Key");
            var problem = accounts.Select(a => (a.Who, state.Links.GetValueOrDefault(a.Id)?.Problem)).FirstOrDefault(x => x.Problem is not null);
            return (true, problem.Problem is { } p ? (accounts.Count > 1 ? $"{problem.Who.Name}：{p}" : p) : accounts.Count > 1 ? $"{accounts.Count} 个账户" : what, "再加一个");
        }
        if (state.Config.First(provider) is not { } first) return (false, "在这台电脑上用过就能读", "添加");
        var link = state.Links.GetValueOrDefault(first.Id);
        var seen = state.Readings.Any(r => r.Account == first.Id);
        if (link is null) return (seen, "正在查第一次", "");
        if (link.Problem is null) return (true, link.Plan is { } plan ? $"你的 {plan} 套餐" : "已经读到额度", "");
        if (link.Missing) return (seen, link.Fix is null ? "这台电脑上没找到。装好并登录后会自动出现" : "还没装官方的终端版，额度要靠它来问", link.Fix?.Button ?? "");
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
        var hint = $"名字只有你自己看得到，用来和平时用的那个分开。接下来会打开官方的 {provider.Name()} 让你登录。";
        if (!await NameDialog.Ask($"再登录一个 {provider.Name()} 账号", "下一步", "", hint, name => Task.Run(() => _engine.StartJoining(provider, name)), XamlRoot)) return;
        if (_engine.State.Joining is { } joining && !await FixDialog.Ask(joining.Fix, XamlRoot)) await Task.Run(_engine.StopJoining);
    }

    private async void OnStopWaiting(object sender, RoutedEventArgs e) => await Task.Run(_engine.StopJoining);
}
