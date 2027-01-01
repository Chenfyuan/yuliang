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
        Title = account is null ? Words.Say("key.add", ("provider", provider.Name())) : Words.Say("key.title", ("name", account.Who.Full));
        Label.Visibility = account is null && App.Current.Engine.State.Config.First(provider) is not null ? Visibility.Visible : Visibility.Collapsed;
        Region.Visibility = provider.HasRegions() ? Visibility.Visible : Visibility.Collapsed;
        Region.SelectedIndex = account?.Global == true ? 1 : 0;
        var what = provider switch
        {
            Provider.MiniMax => Words.Say("account.key.minimax"),
            Provider.Moonshot => Words.Say("account.key.moonshot"),
            _ => "",
        };
        Hint.Text = Words.Sentences(what, Words.Say("account.key.stored"));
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
