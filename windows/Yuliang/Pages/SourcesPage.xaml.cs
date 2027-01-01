using CommunityToolkit.WinUI.Controls;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Navigation;
using Yuliang.Controls;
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

        Fix? Fix(string link) => state.Links.GetValueOrDefault(link)?.Fix;

        ClaudeSwitch.IsOn = state.Config.Claude;
        ClaudeCard.Description = !state.Config.Claude ? "已关闭" : Trouble(Engine.Claude) ?? (Seen(Provider.ClaudeCode) is { } claude ? $"每 5 分钟查一次，{claude}" : "正在查第一次");
        ShowFix(ClaudeFix, state.Config.Claude ? Fix(Engine.Claude) : null, "Claude Code");
        ShowLines(state);

        CodexSwitch.IsOn = state.Config.Codex;
        CodexCard.Description = !state.Config.Codex ? "已关闭" : Trouble(Engine.Codex) ?? Seen(Provider.Codex) ?? "正在查第一次";
        ShowFix(CodexFix, state.Config.Codex ? Fix(Engine.Codex) : null, "Codex");
        KiroSwitch.IsOn = state.Config.Kiro;
        KiroCard.Description = !state.Config.Kiro ? "已关闭" : Trouble(Engine.Kiro) ?? (Seen(Provider.Kiro) is { } kiro ? $"每小时查一次，{kiro}" : "每小时用 kiro-cli 查一次");

        ShowKey(OpenRouterCard, OpenRouterKey, OpenRouterButton, SecretName.OpenRouter, Trouble(Engine.OpenRouter) ?? Seen(Provider.OpenRouter));
        ShowKey(DeepSeekCard, DeepSeekKey, DeepSeekButton, SecretName.DeepSeek, Trouble(Engine.DeepSeek) ?? Seen(Provider.DeepSeek));
    }

    private static void ShowFix(Button button, Fix? fix, string name)
    {
        button.Tag = fix;
        button.Content = fix?.Button ?? "";
        button.Visibility = fix is null ? Visibility.Collapsed : Visibility.Visible;
        AutomationProperties.SetName(button, $"{button.Content} {name}");
    }

    /// <summary>状态栏只有终端版会运行。没装终端版、也没接过的人看不到这一组。</summary>
    private void ShowLines(AppState state)
    {
        var local = state.Claude is ClaudeState.Connected || (state.Claude is ClaudeState.Ready or ClaudeState.Broken && state.Links.GetValueOrDefault(Engine.Claude) is { Missing: false });
        LineCard.Visibility = local ? Visibility.Visible : Visibility.Collapsed;
        ShowLine(LineCard, LineButton, state.Claude ?? ClaudeState.NotFound, state.StatusLine);
        ShowWsl(state);
        LineHeader.Visibility = local || WslCards.Visibility == Visibility.Visible ? Visibility.Visible : Visibility.Collapsed;
    }

    private static void ShowLine(SettingsCard card, Button button, ClaudeState state, StatusLine heard)
    {
        card.Description = (state, heard) switch
        {
            (ClaudeState.Connected, StatusLine.Working) => "已接入",
            (ClaudeState.Connected, StatusLine.NoLimits) => "已接入，运行过，但没收到额度。只有 Pro、Max 和 Ultra 订阅有，要等它回完一条消息",
            (ClaudeState.Connected, _) => "已接入，还没运行过。只有终端版会运行它，桌面 App 和 VS Code 不会",
            (ClaudeState.Broken, _) => "它的 settings.json 不是有效的 JSON，先修好再接入",
            _ => "可选。会改它的状态栏设置，你原来的状态栏照常显示",
        };
        button.Content = state == ClaudeState.Connected ? "断开" : "接入";
        button.Visibility = state is ClaudeState.Connected or ClaudeState.Ready ? Visibility.Visible : Visibility.Collapsed;
        AutomationProperties.SetName(button, $"{button.Content} {card.Header}");
    }

    private void ShowWsl(AppState state)
    {
        var names = WslCards.Children.OfType<SettingsCard>().Select(c => (string)c.Tag);
        if (!names.SequenceEqual(state.WslClaude.Keys))
        {
            WslCards.Children.Clear();
            foreach (var distro in state.WslClaude.Keys)
            {
                var button = new Button { Tag = distro };
                button.Click += OnLine;
                WslCards.Children.Add(new SettingsCard { Tag = distro, Header = $"终端状态栏（WSL：{distro}）", HeaderIcon = new FontIcon { Glyph = "\uE895" }, Content = button });
            }
        }
        foreach (var card in WslCards.Children.OfType<SettingsCard>()) ShowLine(card, (Button)card.Content, state.WslClaude[(string)card.Tag], state.StatusLine);
        WslCards.Visibility = WslCards.Children.Count > 0 ? Visibility.Visible : Visibility.Collapsed;
        WslNote.Visibility = state.SleepingWsl.Count > 0 ? Visibility.Visible : Visibility.Collapsed;
        WslNote.Text = $"工具装在 WSL 里的话，先打开 {string.Join("、", state.SleepingWsl)}，几分钟内会自动查到。";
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

    private async void OnLine(object sender, RoutedEventArgs e)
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

    private async void OnFix(object sender, RoutedEventArgs e)
    {
        if (((Button)sender).Tag is Fix fix) await FixDialog.Ask(fix, XamlRoot);
    }

    private void OnClaudeSwitch(object sender, RoutedEventArgs e)
    {
        if (ClaudeSwitch.IsOn != _engine.State.Config.Claude) _engine.Configure(c => c with { Claude = ClaudeSwitch.IsOn });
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
