using Microsoft.UI.Xaml.Markup;
using Yuanque.Model;

namespace Yuanque.Shell;

/// <summary>XAML 里取一句话：Text="{w:Say Key=page.overview}"。</summary>
[MarkupExtensionReturnType(ReturnType = typeof(string))]
public sealed partial class Say : MarkupExtension
{
    public string Key { get; set; } = "";

    protected override object ProvideValue() => Words.Cap(Words.Say(Key));
}
