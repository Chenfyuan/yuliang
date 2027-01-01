using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Yuliang.Shell;

namespace Yuliang.Pages;

public sealed partial class OverviewPage : Page
{
    public OverviewPage() => InitializeComponent();

    public Dashboard Board { get; } = App.Current.Dashboard;

    private static Visibility Not(bool value) => value ? Visibility.Collapsed : Visibility.Visible;

    private void OnRefresh(object sender, RoutedEventArgs e) => App.Current.Engine.Refresh();

    private void OnConnect(object sender, RoutedEventArgs e) => Frame.Navigate(typeof(SourcesPage));
}
