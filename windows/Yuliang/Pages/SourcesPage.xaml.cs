using CommunityToolkit.WinUI.Controls;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Navigation;
using Yuliang.Host;
using Yuliang.Model;

namespace Yuliang.Pages;

public sealed partial class SourcesPage : Page
{
    private readonly Engine _engine = App.Current.Engine;
    private string? _keyError;

    public SourcesPage() => InitializeComponent();

    protected override void OnNavigatedTo(NavigationEventArgs e)
    {
        App.Current.Refreshed += Show;
        Show();
    }

    protected override void OnNavigatedFrom(NavigationEventArgs e) => App.Current.Refreshed -= Show;

    private void Show()
    {
        var state = _engine.State;
        var now = DateTimeOffset.UtcNow;
        string? Seen(Provider p) => state.LastSeen(p) is { } at ? Format.Ago(at, now) : null;
        string? Trouble(string link) => state.Links.GetValueOrDefault(link)?.Problem;

        ShowClaude(ClaudeCard, ClaudeButton, state.Claude, Seen(Provider.ClaudeCode));
        ShowWsl(state, Seen(Provider.ClaudeCode));

        CodexSwitch.IsOn = state.Config.Codex;
        CodexCard.Description = !state.Config.Codex ? "已关闭" : Trouble(Engine.Codex) ?? Seen(Provider.Codex) ?? "正在查第一次";
        KiroSwitch.IsOn = state.Config.Kiro;
        KiroCard.Description = !state.Config.Kiro ? "已关闭" : Trouble(Engine.Kiro) ?? (Seen(Provider.Kiro) is { } kiro ? $"每小时查一次，{kiro}" : "每小时用 kiro-cli 查一次");

        ShowKey(OpenRouterCard, OpenRouterKey, OpenRouterButton, SecretName.OpenRouter, Trouble(Engine.OpenRouter) ?? Seen(Provider.OpenRouter));
        ShowKey(DeepSeekCard, DeepSeekKey, DeepSeekButton, SecretName.DeepSeek, Trouble(Engine.DeepSeek) ?? Seen(Provider.DeepSeek));
    }

    private static void ShowClaude(SettingsCard card, Button button, ClaudeState? state, string? seen)
    {
        card.Description = state switch
        {
            ClaudeState.Connected => seen is null ? "已接入，在终端里打开 Claude Code，发一条消息就有数据" : $"已接入，{seen}",
            ClaudeState.Ready => "接入会改它的状态栏设置，你原来的状态栏照常显示",
            ClaudeState.Broken => "它的 settings.json 不是有效的 JSON，先修好再接入",
            null => "正在找",
            _ => "这台电脑上没找到它的命令行版",
        };
        button.Content = state == ClaudeState.Connected ? "断开" : "接入";
        button.Visibility = state is ClaudeState.Connected or ClaudeState.Ready ? Visibility.Visible : Visibility.Collapsed;
        AutomationProperties.SetName(button, $"{button.Content} {card.Header}");
    }

    private void ShowWsl(AppState state, string? seen)
    {
        var names = WslCards.Children.OfType<SettingsCard>().Select(c => (string)c.Tag);
        if (!names.SequenceEqual(state.WslClaude.Keys))
        {
            WslCards.Children.Clear();
            foreach (var distro in state.WslClaude.Keys)
            {
                var button = new Button { Tag = distro };
                button.Click += OnClaude;
                WslCards.Children.Add(new SettingsCard { Tag = distro, Header = $"Claude Code（WSL：{distro}）", HeaderIcon = new FontIcon { Glyph = "\uE756" }, Content = button });
            }
        }
        foreach (var card in WslCards.Children.OfType<SettingsCard>()) ShowClaude(card, (Button)card.Content, state.WslClaude[(string)card.Tag], seen);
        WslCards.Visibility = WslCards.Children.Count > 0 ? Visibility.Visible : Visibility.Collapsed;
        WslNote.Visibility = state.SleepingWsl.Count > 0 ? Visibility.Visible : Visibility.Collapsed;
        WslNote.Text = $"WSL 里也装了的话，先打开 {string.Join("、", state.SleepingWsl)}，一分钟内会出现在这里。";
    }

    private void ShowKey(SettingsCard card, PasswordBox box, Button button, SecretName name, string? status)
    {
        var saved = _engine.Secrets.Get(name) is not null;
        card.Description = _keyError is not null && box.Password != "" ? _keyError : saved ? status ?? "正在查第一次" : "填了 Key 才会显示余额";
        box.PlaceholderText = saved ? "已保存，粘贴新的可以替换" : "粘贴 Key";
        button.Content = saved && box.Password == "" ? "删除" : "保存";
        button.IsEnabled = saved || box.Password != "";
        AutomationProperties.SetName(button, $"{button.Content} {card.Header} 的 Key");
    }

    private async void OnClaude(object sender, RoutedEventArgs e)
    {
        var button = (Button)sender;
        var distro = button.Tag as string;
        var state = _engine.State;
        var connected = (distro is null ? state.Claude : state.WslClaude[distro]) == ClaudeState.Connected;
        button.IsEnabled = false;
        var error = await Task.Run(() => _engine.ConnectClaude(!connected, distro));
        button.IsEnabled = true;
        Problem.Message = error ?? "";
        Problem.IsOpen = error is not null;
    }

    private void OnCodex(object sender, RoutedEventArgs e)
    {
        if (CodexSwitch.IsOn != _engine.State.Config.Codex) _engine.Configure(c => c with { Codex = CodexSwitch.IsOn });
    }

    private void OnKiro(object sender, RoutedEventArgs e)
    {
        if (KiroSwitch.IsOn != _engine.State.Config.Kiro) _engine.Configure(c => c with { Kiro = KiroSwitch.IsOn });
    }

    private void OnKeyChanged(object sender, RoutedEventArgs e)
    {
        _keyError = null;
        Show();
    }

    private void OnKey(object sender, RoutedEventArgs e)
    {
        var (box, name) = ReferenceEquals(sender, OpenRouterButton) ? (OpenRouterKey, SecretName.OpenRouter) : (DeepSeekKey, SecretName.DeepSeek);
        _keyError = _engine.SaveKey(name, box.Password);
        if (_keyError is null) box.Password = "";
        Show();
    }
}
