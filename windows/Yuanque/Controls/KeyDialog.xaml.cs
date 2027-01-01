using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Yuanque.Host;
using Yuanque.Model;

namespace Yuanque.Controls;

/// <summary>填一个服务的 API Key。</summary>
public sealed partial class KeyDialog : ContentDialog
{
    private readonly SecretName _name;

    private KeyDialog(Provider provider)
    {
        InitializeComponent();
        Title = $"{provider.Name()} 的 Key";
        _name = NameOf(provider);
    }

    public static SecretName NameOf(Provider provider) => provider == Provider.OpenRouter ? SecretName.OpenRouter : SecretName.DeepSeek;

    /// <returns>存好了没有。</returns>
    public static async Task<bool> Ask(Provider provider, XamlRoot root) =>
        await new KeyDialog(provider) { XamlRoot = root, RequestedTheme = ((FrameworkElement)root.Content).ActualTheme }.ShowAsync() == ContentDialogResult.Primary;

    private void OnKeyChanged(object sender, RoutedEventArgs e) => IsPrimaryButtonEnabled = Key.Password.Trim() != "";

    private void OnSave(ContentDialog sender, ContentDialogButtonClickEventArgs args)
    {
        if (App.Current.Engine.SaveKey(_name, Key.Password) is not { } error) return;
        args.Cancel = true;
        Problem.Message = error;
        Problem.IsOpen = true;
    }
}
