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

/// <summary>支持哪些服务，哪些已经加了，没加的差哪一步。</summary>
public sealed partial class AddPage : Page
{
    private sealed record Row(Provider Provider, SettingsCard Card, DoneMark Done, Button Button);

    private readonly Engine _engine = App.Current.Engine;
    private readonly List<Row> _rows = [];

    public AddPage()
    {
        InitializeComponent();
        foreach (var provider in Kinds.All)
        {
            var (done, button) = (new DoneMark { Text = "已添加" }, new Button());
            var side = new Grid();
            side.Children.Add(done);
            side.Children.Add(button);
            var row = new Row(provider, new() { Header = provider.Name(), HeaderIcon = new FontIcon { Glyph = AccountView.GlyphOf(provider) }, Content = side }, done, button);
            button.Click += async (_, _) => await Add(provider);
            _rows.Add(row);
            (provider.IsPrepaid() ? Keys : Tools).Children.Add(row.Card);
        }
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
            row.Done.Visibility = done && button == "" ? Visibility.Visible : Visibility.Collapsed;
            row.Button.Visibility = button != "" ? Visibility.Visible : Visibility.Collapsed;
            row.Button.Content = button;
            AutomationProperties.SetName(row.Button, $"{button} {row.Provider.Name()}");
        }
        WslNote.Visibility = state.SleepingWsl.Count > 0 ? Visibility.Visible : Visibility.Collapsed;
        WslNote.Text = $"工具装在 WSL 里的话，先打开 {string.Join("、", state.SleepingWsl)}，几分钟内会自动查到。";
    }

    private (bool Done, string Text, string Button) Say(AppState state, Provider provider)
    {
        var link = state.Links.GetValueOrDefault(Engine.LinkOf(provider));
        var seen = state.LastSeen(provider) is not null;
        if (provider.IsPrepaid())
            return !state.Config.Tracks(provider) || _engine.Secrets.Get(KeyDialog.NameOf(provider)) is null ? (false, "余额", "填 Key") : (true, link?.Problem ?? "余额", "");
        if (!state.Config.Tracks(provider)) return (false, "在这台电脑上用过就能读", "添加");
        if (link is null) return (seen, "正在查第一次", "");
        if (link.Problem is null) return (true, link.Plan is { } plan ? $"你的 {plan} 套餐" : "已经读到额度", "");
        if (link.Missing) return (seen, link.Fix is null ? "这台电脑上没找到。装好并登录后会自动出现" : "还没装官方的终端版，额度要靠它来问", link.Fix?.Button ?? "");
        return (seen, link.Problem, link.Fix?.Button ?? "");
    }

    private async Task Add(Provider provider)
    {
        var state = _engine.State;
        if (provider.IsPrepaid()) await KeyDialog.Ask(provider, XamlRoot);
        else if (!state.Config.Tracks(provider)) _engine.Configure(c => c.Track(provider, true).Show(provider, true));
        else if (state.Links.GetValueOrDefault(Engine.LinkOf(provider))?.Fix is { } fix) await FixDialog.Ask(fix, XamlRoot);
    }
}
