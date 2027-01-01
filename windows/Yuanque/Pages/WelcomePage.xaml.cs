using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Navigation;
using Yuanque.Controls;
using Yuanque.Host;
using Yuanque.Model;
using Yuanque.Shell;

namespace Yuanque.Pages;

/// <summary>第一次打开：找到了什么，还差哪一步，还能加什么。</summary>
public sealed partial class WelcomePage : Page
{
    private string _offered = "";

    public WelcomePage() => InitializeComponent();

    public Dashboard Board { get; } = App.Current.Dashboard;

    protected override void OnNavigatedTo(NavigationEventArgs e)
    {
        App.Current.Refreshed += Show;
        Show();
    }

    protected override void OnNavigatedFrom(NavigationEventArgs e) => App.Current.Refreshed -= Show;

    private void Show()
    {
        var state = App.Current.Engine.State;
        var found = Board.Accounts.Count(a => !a.Provider.IsKeyed());
        var looking = Kinds.Programs.Any(p => state.Config.First(p) is { } a && !state.Links.ContainsKey(a.Id));
        Found.Text = (found, looking) switch
        {
            (0, true) => "正在找这台电脑上装了哪些工具。圆缺只读用量数字，不碰你的密码和对话。",
            (0, false) => "这台电脑上还没找到支持的工具，装好以后会自动出现。圆缺只读用量数字，不碰你的密码和对话。",
            _ => $"在这台电脑上找到了{(found < 10 ? new[] { "一", "两", "三", "四", "五", "六", "七", "八", "九" }[found - 1] : found.ToString())}个工具。圆缺只读用量数字，不碰你的密码和对话。",
        };
        EnterButton.Visibility = Board.Accounts.Any(a => a.Short != "") ? Visibility.Visible : Visibility.Collapsed;
        Offer(state);
    }

    private void Offer(AppState state)
    {
        var rest = Kinds.All.Where(p => Board.Accounts.All(a => a.Provider != p)).ToList();
        string Say(Provider p) => p.IsKeyed() ? "填 Key" : LinkOf(state, p) is { } link ? link.Fix?.Button ?? "装了就自动读" : "正在找";
        // 没变就不重建，不然正停在上面的焦点会丢
        var now = string.Join("|", rest.Select(p => $"{p} {Say(p)}"));
        if (now == _offered) return;
        _offered = now;
        More.Children.Clear();
        foreach (var p in rest) More.Children.Add(Tile(AccountView.GlyphOf(p), p.Name(), Say(p), () => Open(p)));
        MoreHeader.Visibility = rest.Count > 0 ? Visibility.Visible : Visibility.Collapsed;
    }

    private static Link? LinkOf(AppState state, Provider provider) => state.Config.First(provider) is { } account ? state.Links.GetValueOrDefault(account.Id) : null;

    private static Button Tile(string glyph, string title, string detail, Func<Task> open)
    {
        var words = new StackPanel();
        words.Children.Add(new TextBlock { Text = title, Style = (Style)Application.Current.Resources["BodyTextBlockStyle"] });
        words.Children.Add(new TextBlock { Text = detail, Style = (Style)Application.Current.Resources["SecondaryCaptionStyle"] });
        var row = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 16 };
        row.Children.Add(new FontIcon { Glyph = glyph, FontSize = 16 });
        row.Children.Add(words);
        var tile = new Button { Content = row, HorizontalAlignment = HorizontalAlignment.Stretch, VerticalAlignment = VerticalAlignment.Stretch, HorizontalContentAlignment = HorizontalAlignment.Left, Padding = new(16, 10, 16, 12) };
        AutomationProperties.SetName(tile, $"{title}，{detail}");
        tile.Click += async (_, _) => await open();
        return tile;
    }

    private async Task Open(Provider provider)
    {
        if (provider.IsKeyed()) await KeyDialog.Ask(provider, XamlRoot);
        else if (LinkOf(App.Current.Engine.State, provider)?.Fix is { } fix) await FixDialog.Ask(fix, XamlRoot);
        else App.Current.ShowMain(typeof(AddPage));
    }

    private void OnEnter(object sender, RoutedEventArgs e) => App.Current.Welcomed();

    private void OnSample(object sender, RoutedEventArgs e) => App.Current.ShowSample(true);
}
