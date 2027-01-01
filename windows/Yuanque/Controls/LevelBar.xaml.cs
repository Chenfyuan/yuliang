using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Yuanque.Shell;

namespace Yuanque.Controls;

/// <summary>剩余额度的进度条，快用完时变色。</summary>
public sealed partial class LevelBar : UserControl
{
    public static readonly DependencyProperty ValueProperty = DependencyProperty.Register(nameof(Value), typeof(double), typeof(LevelBar), new(0.0));
    public static readonly DependencyProperty LevelProperty = DependencyProperty.Register(nameof(Level), typeof(Level), typeof(LevelBar), new(Level.Normal, (d, e) => VisualStateManager.GoToState((LevelBar)d, e.NewValue.ToString(), false)));
    public static readonly DependencyProperty SpokenProperty = DependencyProperty.Register(nameof(Spoken), typeof(string), typeof(LevelBar), new(""));

    public LevelBar() => InitializeComponent();

    public double Value { get => (double)GetValue(ValueProperty); set => SetValue(ValueProperty, value); }

    public Level Level { get => (Level)GetValue(LevelProperty); set => SetValue(LevelProperty, value); }

    /// <summary>给读屏软件念的。</summary>
    public string Spoken { get => (string)GetValue(SpokenProperty); set => SetValue(SpokenProperty, value); }
}
