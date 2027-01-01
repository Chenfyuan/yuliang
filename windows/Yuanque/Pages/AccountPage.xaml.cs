using CommunityToolkit.WinUI.Controls;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Navigation;
using Yuanque.Controls;
using Yuanque.Forecasts;
using Yuanque.Host;
using Yuanque.Model;
using Yuanque.Shell;

namespace Yuanque.Pages;

/// <summary>一个账户的详情：每个额度、怎么用掉的，和只管这个账户的设置。</summary>
public sealed partial class AccountPage : Page
{
    private readonly Engine _engine = App.Current.Engine;
    private readonly Dashboard _board = App.Current.Dashboard;
    private Who _who;

    public AccountPage() => InitializeComponent();

    private AccountView Account { get; set; } = new(Provider.ClaudeCode);

    protected override void OnNavigatedTo(NavigationEventArgs e)
    {
        _who = Who.Parse((string)e.Parameter) ?? Provider.ClaudeCode;
        Account = _board.Accounts.FirstOrDefault(a => a.Who == _who) ?? new(_who);
        Bindings.Update();
        App.Current.Refreshed += Show;
        Show();
    }

    protected override void OnNavigatedFrom(NavigationEventArgs e)
    {
        App.Current.Refreshed -= Show;
        Bindings.StopTracking();
    }

    private void Show()
    {
        var state = App.Current.Shown;
        var trouble = _board.Troubles.FirstOrDefault(t => t.Who == _who);
        Trouble.IsOpen = trouble is not null;
        (Trouble.Title, Trouble.Message, TroubleButton.Content) = (trouble?.Title ?? "", trouble?.Text ?? "", trouble?.Button ?? "");
        TroubleButton.Visibility = Shown(Account.Here is not null);
        Elsewhere.IsOpen = trouble is null && Account.Here is { Provider: Provider.ClaudeCode, Dir: null } && state.ElsewhereClaude && Account.HasQuota;
        MoneyCard.Visibility = Shown(Account.Money != "");
        Waiting.Visibility = Shown(Account.Note != "");
        ShowTrend(state);

        Settings.Visibility = Shown(!App.Current.IsSample);
        ShowSwitch.IsOn = state.Config.Shows(_who);
        AlertSwitch.IsOn = !state.Config.Muted.Contains(_who);
        AlertSwitch.IsEnabled = state.Config.Alerts;
        AlertCard.Description = state.Config.Alerts ? "" : "设置里把提醒整个关掉了";
        AlertCard.Visibility = Shown(!Account.IsPrepaid);
        var here = Account.Here;
        var computers = Account.Computers.Count == 0 ? "" : $"“{string.Join("”“", Account.Computers)}”";
        NameCard.Visibility = Shown(here is not null && _who.Provider.CanRepeat());
        NameCard.Description = _who.Name == "" ? "没起名字。有几个账户时，起个名字好分开" : computers == "" ? _who.Name : $"{_who.Name}。{computers}上也有它，改名要在那边也改一次";
        KeyCard.Visibility = Shown(here is not null && _who.Provider.IsKeyed());
        KeyCard.Description = _who.Provider.HasRegions() ? $"{(here?.Global == true ? "国际版" : "国内版")}，加密后存在这台电脑上" : "加密后存在这台电脑上";
        RemoveCard.Visibility = Shown(here is not null);
        RemoveCard.Description = _who.Provider.IsKeyed() ? "删掉这台电脑上存的 Key 和它的历史" : here?.Dir is null ? "不再读它的额度，随时能在“添加账户”里加回来" : "退出这个账号的登录，删掉它的历史";
        From.Visibility = Shown(here is null && computers != "");
        From.Text = $"这个账户在{computers}上，是同步过来的。";
        ShowLines(state);
    }

    private static Visibility Shown(bool value) => value ? Visibility.Visible : Visibility.Collapsed;

    private void ShowTrend(AppState state)
    {
        var now = DateTimeOffset.UtcNow;
        // 5 小时的额度看半天，更长的看一周
        var kind = Account.Quotas.Any(q => q.Kind == WindowKind.FiveHour) ? WindowKind.FiveHour : Account.Main?.Kind;
        var from = now - (kind == WindowKind.FiveHour ? TimeSpan.FromHours(12) : TimeSpan.FromDays(7));
        var points = kind is null ? [] : Trend.Of(state.Of(_who).Where(r => r.Window == kind), from, now);
        TrendCard.Visibility = Shown(points.Count > 2);
        if (points.Count <= 2) return;
        var (name, span) = (Headline.Of(kind!.Value), kind == WindowKind.FiveHour ? "过去 12 小时" : "过去 7 天");
        TrendTitle.Text = $"{name}，{span}";
        Chart.Show(new TrendLine[] { new(points, "Trend") }, Trend.Ticks(from, now), $"{name}{span}的走势，从 {Format.Percent(points[0].Left)}% 到现在的 {Format.Percent(points[^1].Left)}%");
    }

    /// <summary>状态栏只有终端版会运行。没装终端版、也没接过的人看不到这几行。</summary>
    private void ShowLines(AppState state)
    {
        var lines = new List<(string? Distro, ClaudeState State)>();
        if (Account.Here is { Provider: Provider.ClaudeCode, Dir: null } first)
        {
            if (state.Claude is { } here && (here == ClaudeState.Connected || (here is ClaudeState.Ready or ClaudeState.Broken && state.Links.GetValueOrDefault(first.Id) is { Missing: false }))) lines.Add((null, here));
            lines.AddRange(state.WslClaude.Select(w => ((string?)w.Key, w.Value)));
        }
        if (!Lines.Children.Cast<SettingsCard>().Select(c => c.Tag as string).SequenceEqual(lines.Select(l => l.Distro)))
        {
            Lines.Children.Clear();
            foreach (var (distro, _) in lines)
            {
                var button = new Button();
                button.Click += (_, _) => Connect(button, distro);
                Lines.Children.Add(new SettingsCard { Tag = distro, Header = distro is null ? "终端状态栏" : $"终端状态栏（WSL：{distro}）", HeaderIcon = new FontIcon { Glyph = "\uE756" }, Content = button });
            }
        }
        for (var i = 0; i < lines.Count; i++)
        {
            var card = (SettingsCard)Lines.Children[i];
            var button = (Button)card.Content;
            card.Description = (lines[i].State, state.StatusLine) switch
            {
                (ClaudeState.Connected, StatusLine.Working) => "已接入",
                (ClaudeState.Connected, StatusLine.NoLimits) => "已接入，运行过，但没收到额度。只有 Pro、Max 和 Ultra 订阅有，要等它回完一条消息",
                (ClaudeState.Connected, _) => "已接入，还没运行过。只有终端版会运行它，桌面 App 和 VS Code 不会",
                (ClaudeState.Broken, _) => "它的 settings.json 不是有效的 JSON，先修好再接入",
                _ => "可选。在终端里用的时候实时更新，你原来的状态栏照常显示",
            };
            button.Content = lines[i].State == ClaudeState.Connected ? "断开" : "接入";
            button.Visibility = Shown(lines[i].State is ClaudeState.Connected or ClaudeState.Ready);
            AutomationProperties.SetName(button, $"{button.Content} {card.Header}");
        }
    }

    private async void Connect(Button button, string? distro)
    {
        var state = _engine.State;
        var connected = (distro is null ? state.Claude : state.WslClaude[distro]) == ClaudeState.Connected;
        button.IsEnabled = false;
        var error = await Task.Run(() => _engine.ConnectClaude(!connected, distro));
        button.IsEnabled = true;
        Problem.Message = error ?? "";
        Problem.IsOpen = error is not null;
    }

    private async void OnTrouble(object sender, RoutedEventArgs e)
    {
        if (_board.Troubles.FirstOrDefault(t => t.Who == _who)?.Fix is { } fix) await FixDialog.Ask(fix, XamlRoot);
        else _engine.Refresh();
    }

    private void OnShow(object sender, RoutedEventArgs e)
    {
        if (ShowSwitch.IsOn != App.Current.Shown.Config.Shows(_who)) _engine.Configure(c => c.Show(_who, ShowSwitch.IsOn));
    }

    private void OnAlert(object sender, RoutedEventArgs e)
    {
        if (AlertSwitch.IsOn == App.Current.Shown.Config.Muted.Contains(_who)) _engine.Configure(c => c.Mute(_who, !AlertSwitch.IsOn));
    }

    private async void OnKey(object sender, RoutedEventArgs e) => await KeyDialog.Ask(_who.Provider, XamlRoot, Account.Here);

    private async void OnName(object sender, RoutedEventArgs e)
    {
        if (Account.Here is not { } here) return;
        var name = _who.Name;
        Task<string?> Save(string text) { name = text.Trim(); return Task.FromResult(_engine.Rename(here.Id, text)); }
        // 名字变了，这一页也要换成新名字的
        if (await NameDialog.Ask($"给 {_who.Provider.Name()} 起名字", "保存", name, "最多 12 个字。历史和设置都跟着走。", Save, XamlRoot) && name != _who.Name) App.Current.ShowAccount(new(_who.Provider, name));
    }

    private async void OnRemove(object sender, RoutedEventArgs e)
    {
        var sure = new ContentDialog
        {
            Title = $"移除 {Account.Name}？",
            Content = new TextBlock
            {
                TextWrapping = TextWrapping.Wrap,
                Text = _who.Provider.IsKeyed() ? "这台电脑上存的 Key 和它的历史会删掉，想加回来要再填一次。"
                    : Account.Here?.Dir is null ? $"它的历史会删掉。{_who.Provider.Name()} 本身不受影响，登录也还在。" : $"会退出“{_who.Name}”的登录，并删掉圆缺里它的历史。你平时用的那个不受影响。",
            },
            PrimaryButtonText = "移除",
            CloseButtonText = "取消",
            DefaultButton = ContentDialogButton.Close,
            Style = (Style)Application.Current.Resources["DefaultContentDialogStyle"],
            XamlRoot = XamlRoot,
            RequestedTheme = ActualTheme,
        };
        if (await sure.ShowAsync() != ContentDialogResult.Primary) return;
        if (Account.Here is { } here) await _engine.Remove(here.Id);
    }
}
