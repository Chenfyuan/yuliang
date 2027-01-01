using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Yuliang.Shell;

namespace Yuliang.Controls;

/// <summary>一个工具的卡片，里面是它的各个额度窗口，或者为什么还没有额度。</summary>
public sealed partial class ToolCard : UserControl
{
    public static readonly DependencyProperty ToolProperty = DependencyProperty.Register(nameof(Tool), typeof(ToolView), typeof(ToolCard), new(null));

    public ToolCard() => InitializeComponent();

    public ToolView? Tool
    {
        get => (ToolView?)GetValue(ToolProperty);
        set => SetValue(ToolProperty, value);
    }

    private async void OnFix(object sender, RoutedEventArgs e)
    {
        if (Tool?.Fix is { } fix) await FixDialog.Ask(fix, XamlRoot);
    }

    private void OnHide(object sender, RoutedEventArgs e)
    {
        if (Tool is { } tool) App.Current.Engine.Configure(c => c.Show(tool.Provider, false));
    }
}
