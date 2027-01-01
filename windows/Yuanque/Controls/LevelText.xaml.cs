using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Yuanque.Shell;

namespace Yuanque.Controls;

/// <summary>额度旁边的小字。快用完时和圆环一个颜色，并且加粗，不只靠颜色区分。</summary>
public sealed partial class LevelText : UserControl
{
    public static readonly DependencyProperty TextProperty = DependencyProperty.Register(nameof(Text), typeof(string), typeof(LevelText), new(""));
    public static readonly DependencyProperty LevelProperty = DependencyProperty.Register(nameof(Level), typeof(Level), typeof(LevelText), new(Level.Normal, (d, e) => VisualStateManager.GoToState((LevelText)d, e.NewValue.ToString(), false)));

    public LevelText() => InitializeComponent();

    public string Text { get => (string)GetValue(TextProperty); set => SetValue(TextProperty, value); }

    public Level Level { get => (Level)GetValue(LevelProperty); set => SetValue(LevelProperty, value); }
}
