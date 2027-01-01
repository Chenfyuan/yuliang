using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Yuanque.Host;
using Yuanque.Model;

namespace Yuanque.Controls;

/// <summary>填一个服务的 API Key。给已有的账户换 Key 时，名字不在这里改。</summary>
public sealed partial class KeyDialog : ContentDialog
{
    private readonly Provider _provider;
    private readonly Tracked? _account;

    private KeyDialog(Provider provider, Tracked? account)
    {
        InitializeComponent();
        (_provider, _account) = (provider, account);
        Title = account is null ? $"添加 {provider.Name()}" : $"{account.Who.Full} 的 Key";
        Label.Visibility = account is null && App.Current.Engine.State.Config.First(provider) is not null ? Visibility.Visible : Visibility.Collapsed;
        Region.Visibility = provider.HasRegions() ? Visibility.Visible : Visibility.Collapsed;
        Region.SelectedIndex = account?.Global == true ? 1 : 0;
        var what = provider switch
        {
            Provider.MiniMax => "要填套餐的订阅 Key，按量付费的普通 Key 查不到套餐额度。",
            Provider.Moonshot => "查的是开放平台的余额，不是 Kimi 会员的额度。",
            _ => "",
        };
        Hint.Text = what + $"Key 加密后存在这台电脑上，只发给它自己的服务商，用来查{(provider.IsPrepaid() ? "余额" : "额度")}。";
    }

    /// <param name="account">换哪个账户的 Key，新加时是 null。</param>
    public static async Task Ask(Provider provider, XamlRoot root, Tracked? account = null) =>
        await new KeyDialog(provider, account) { XamlRoot = root, RequestedTheme = ((FrameworkElement)root.Content).ActualTheme }.ShowAsync();

    private void OnKeyChanged(object sender, RoutedEventArgs e) => IsPrimaryButtonEnabled = Key.Password.Trim() != "";

    private void OnSave(ContentDialog sender, ContentDialogButtonClickEventArgs args)
    {
        if (App.Current.Engine.SaveKey(_provider, Key.Password, Region.SelectedIndex == 1, Label.Text, _account?.Id) is not { } error) return;
        args.Cancel = true;
        Problem.Message = error;
        Problem.IsOpen = true;
    }
}
