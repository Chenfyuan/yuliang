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

    private async void OnConnect(object sender, RoutedEventArgs e)
    {
        if (Tool is not { } tool) return;
        tool.Idle = false;
        await App.Current.ConnectClaude(tool.Distro);
        tool.Idle = true;
    }

    private void OnHide(object sender, RoutedEventArgs e) => App.Current.HideClaude();
}
