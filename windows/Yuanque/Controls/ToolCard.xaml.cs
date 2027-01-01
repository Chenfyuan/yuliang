using System.ComponentModel;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Yuanque.Shell;

namespace Yuanque.Controls;

/// <summary>概览里一个工具的卡片：最先卡住你的额度放大，其余的一行一个。点一下看详情。</summary>
public sealed partial class ToolCard : UserControl
{
    public static readonly DependencyProperty AccountProperty =
        DependencyProperty.Register(nameof(Account), typeof(AccountView), typeof(ToolCard), new(null, (d, e) => ((ToolCard)d).OnAccountChanged(e.OldValue as AccountView)));

    public ToolCard() => InitializeComponent();

    public AccountView? Account { get => (AccountView?)GetValue(AccountProperty); set => SetValue(AccountProperty, value); }

    private Visibility Has(string? text) => string.IsNullOrEmpty(text) ? Visibility.Collapsed : Visibility.Visible;

    private Visibility Not(bool value) => value ? Visibility.Collapsed : Visibility.Visible;

    private string FixName(string? text) => $"{text} {Account?.Name}";

    private void OnAccountChanged(AccountView? old)
    {
        if (old is not null) old.PropertyChanged -= OnPropertyChanged;
        if (Account is null) return;
        Account.PropertyChanged += OnPropertyChanged;
        ShowLevel();
    }

    private void OnPropertyChanged(object? sender, PropertyChangedEventArgs e)
    {
        if (e.PropertyName == nameof(AccountView.Level)) ShowLevel();
    }

    private void ShowLevel() => VisualStateManager.GoToState(this, Account!.Level.ToString(), false);

    private void OnOver(object sender, PointerRoutedEventArgs e) => VisualStateManager.GoToState(this, "Over", false);

    private void OnOut(object sender, PointerRoutedEventArgs e) => VisualStateManager.GoToState(this, "Out", false);

    private void OnTapped(object sender, TappedRoutedEventArgs e)
    {
        if (Account is { HasQuota: true } account) App.Current.ShowAccount(account.Provider);
    }

    private async void OnFix(object sender, RoutedEventArgs e)
    {
        if (Account?.Fix is { } fix) await FixDialog.Ask(fix, XamlRoot);
    }
}
