using System.ComponentModel;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Yuliang.Shell;

namespace Yuliang.Controls;

/// <summary>一个额度窗口：名字、剩余、进度条和几点重置。</summary>
public sealed partial class QuotaBar : UserControl
{
    public static readonly DependencyProperty QuotaProperty =
        DependencyProperty.Register(nameof(Quota), typeof(QuotaView), typeof(QuotaBar), new(null, (d, e) => ((QuotaBar)d).OnQuotaChanged(e.OldValue as QuotaView)));

    public QuotaBar() => InitializeComponent();

    public QuotaView? Quota
    {
        get => (QuotaView?)GetValue(QuotaProperty);
        set => SetValue(QuotaProperty, value);
    }

    private void OnQuotaChanged(QuotaView? old)
    {
        if (old is not null) old.PropertyChanged -= OnPropertyChanged;
        if (Quota is null) return;
        Quota.PropertyChanged += OnPropertyChanged;
        ShowLevel();
    }

    private void OnPropertyChanged(object? sender, PropertyChangedEventArgs e)
    {
        if (e.PropertyName == nameof(QuotaView.Level)) ShowLevel();
    }

    private void ShowLevel() => VisualStateManager.GoToState(this, Quota!.Level.ToString(), useTransitions: false);
}
