using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Yuanque.Controls;
using Yuanque.Shell;

namespace Yuanque.Pages;

public sealed partial class OverviewPage : Page
{
    public OverviewPage() => InitializeComponent();

    public Dashboard Board { get; } = App.Current.Dashboard;

    private void OnRefresh(object sender, RoutedEventArgs e) => App.Current.Engine.Refresh();

    private void OnAdd(object sender, RoutedEventArgs e) => App.Current.ShowMain(typeof(AddPage));

    private void OnLeaveSample(object sender, RoutedEventArgs e) => App.Current.ShowSample(false);

    private void OnBalance(object sender, TappedRoutedEventArgs e) => App.Current.ShowAccount(((AccountView)((FrameworkElement)sender).Tag).Provider);

    private async void OnTrouble(object sender, RoutedEventArgs e)
    {
        if (((TroubleView)((FrameworkElement)sender).Tag).Fix is { } fix) await FixDialog.Ask(fix, XamlRoot);
        else App.Current.Engine.Refresh();
    }
}
