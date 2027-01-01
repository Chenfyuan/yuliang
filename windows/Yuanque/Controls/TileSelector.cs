using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Yuanque.Shell;

namespace Yuanque.Controls;

/// <summary>概览里两种卡片：一个工具一张，所有余额合成一张。</summary>
public sealed partial class TileSelector : DataTemplateSelector
{
    public DataTemplate? Tool { get; set; }
    public DataTemplate? Balances { get; set; }

    protected override DataTemplate? SelectTemplateCore(object item) => item is AccountView ? Tool : Balances;

    protected override DataTemplate? SelectTemplateCore(object item, DependencyObject container) => SelectTemplateCore(item);
}
