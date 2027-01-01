using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Yuanque.Model;
using Yuanque.Shell;

namespace Yuanque.Controls;

/// <summary>第一次打开时，找到的一个工具：能用了，或者还差哪一步。</summary>
public sealed partial class FoundCard : UserControl
{
    public static readonly DependencyProperty AccountProperty = DependencyProperty.Register(nameof(Account), typeof(AccountView), typeof(FoundCard), new(null));

    public FoundCard() => InitializeComponent();

    public AccountView? Account { get => (AccountView?)GetValue(AccountProperty); set => SetValue(AccountProperty, value); }

    private Visibility Has(string? text) => string.IsNullOrEmpty(text) ? Visibility.Collapsed : Visibility.Visible;

    private string Say(string? left, string? note) => string.IsNullOrEmpty(left) ? note ?? "" : Account!.Main is { } main ? Words.Say("found.left", ("quota", main.Name), ("left", left)) : Words.Say("found.balance", ("left", left));

    private async void OnFix(object sender, RoutedEventArgs e)
    {
        if (Account?.Fix is { } fix) await FixDialog.Ask(fix, XamlRoot);
    }
}
