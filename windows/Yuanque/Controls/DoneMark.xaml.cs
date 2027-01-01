using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;

namespace Yuanque.Controls;

/// <summary>一个勾，后面跟着“已添加”这样的字。</summary>
public sealed partial class DoneMark : UserControl
{
    public static readonly DependencyProperty TextProperty = DependencyProperty.Register(nameof(Text), typeof(string), typeof(DoneMark), new(""));

    public DoneMark() => InitializeComponent();

    public string Text { get => (string)GetValue(TextProperty); set => SetValue(TextProperty, value); }
}
