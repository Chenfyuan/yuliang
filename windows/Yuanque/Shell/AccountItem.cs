using System.Runtime.InteropServices.WindowsRuntime;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media.Imaging;
using Yuanque.Model;

namespace Yuanque.Shell;

/// <summary>导航里的一个账户：左边小圆环，中间名字，右边还剩多少。</summary>
internal sealed class AccountItem
{
    private const int Pixels = 64;
    private readonly TextBlock _short = new() { VerticalAlignment = VerticalAlignment.Center, Margin = new(8, 0, 4, 0), TextWrapping = TextWrapping.NoWrap };
    private (int Left, Level Level, bool Dark)? _drawn;

    public AccountItem(Who who)
    {
        Who = who;
        var content = new Grid();
        content.ColumnDefinitions.Add(new() { Width = new(1, GridUnitType.Star) });
        content.ColumnDefinitions.Add(new() { Width = GridLength.Auto });
        content.Children.Add(new TextBlock { Text = who.Short, VerticalAlignment = VerticalAlignment.Center, TextTrimming = TextTrimming.CharacterEllipsis, TextWrapping = TextWrapping.NoWrap });
        Grid.SetColumn(_short, 1);
        content.Children.Add(_short);
        Item = new() { Content = content, HorizontalContentAlignment = HorizontalAlignment.Stretch, Tag = who.ToString() };
        if (who.Provider.IsPrepaid()) Item.Icon = new FontIcon { Glyph = AccountView.GlyphOf(who.Provider) };
    }

    public Who Who { get; }

    public NavigationViewItem Item { get; }

    public void Update(AccountView account, bool dark, bool paneIsOpen)
    {
        _short.Text = account.Short;
        _short.Style = (Style)Application.Current.Resources[account.Level switch { Level.Caution => "CautionCaptionStyle", Level.Critical => "CriticalCaptionStyle", _ => "SecondaryCaptionStyle" }];
        AutomationProperties.SetName(Item, account.Short == "" ? account.Name : Words.Say(account.IsPrepaid ? "item.balance" : "item.left", ("name", account.Name), ("left", account.Short)));
        // 收起来只剩图标时，停上去才说是哪个
        ToolTipService.SetToolTip(Item, paneIsOpen ? null : Words.List(account.Name, account.Short));
        if (!account.IsPrepaid) Draw(account, dark);
    }

    private void Draw(AccountView account, bool dark)
    {
        var left = account.Main is { } main ? (int)Math.Ceiling(main.Left) : -1;
        if (_drawn == (left, account.Level, dark)) return;
        _drawn = (left, account.Level, dark);
        Rgb track = dark ? new(0xFF, 0xFF, 0xFF) : new(0, 0, 0);
        var fill = account.Level switch
        {
            Level.Caution => dark ? new(0xFC, 0xE1, 0x00) : new(0x9D, 0x5D, 0x00),
            Level.Critical => dark ? new(0xFF, 0x99, 0xA4) : new(0xC4, 0x2B, 0x1C),
            Level.Old => dark ? new(0x9A, 0x9A, 0x9A) : new(0x86, 0x86, 0x86),
            _ => Accent(dark),
        };
        var picture = new WriteableBitmap(Pixels, Pixels);
        GaugeIcon.Pixels(Pixels, left < 0 ? null : left, fill, track, 0.28, 0.36).CopyTo(0, picture.PixelBuffer, 0, Pixels * Pixels * 4);
        Item.Icon = new ImageIcon { Source = picture };
    }

    private static Rgb Accent(bool dark)
    {
        var c = (Windows.UI.Color)Application.Current.Resources[dark ? "SystemAccentColorLight2" : "SystemAccentColorDark1"];
        return new(c.R, c.G, c.B);
    }
}
