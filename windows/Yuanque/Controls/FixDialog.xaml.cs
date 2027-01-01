using System.Diagnostics;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Windows.ApplicationModel.DataTransfer;
using Yuanque.Host;
using Yuanque.Model;

namespace Yuanque.Controls;

/// <summary>运行官方工具的安装或登录命令之前，先说清楚会发生什么，由用户自己点。</summary>
public sealed partial class FixDialog : ContentDialog
{
    private readonly Fix _fix;
    private bool _copied;

    private FixDialog(Fix fix)
    {
        InitializeComponent();
        _fix = fix;
        Title = fix.Title;
        Explain.Text = fix.Explain;
        Command.Text = fix.Command;
    }

    /// <returns>打开了窗口，或者至少复制了命令。</returns>
    public static async Task<bool> Ask(Fix fix, XamlRoot root)
    {
        var dialog = new FixDialog(fix) { XamlRoot = root, RequestedTheme = ((FrameworkElement)root.Content).ActualTheme };
        return await dialog.ShowAsync() == ContentDialogResult.Primary || dialog._copied;
    }

    private void OnRun(ContentDialog sender, ContentDialogButtonClickEventArgs args)
    {
        // 窗口留着不关，装得怎么样、登录成没成，用户自己看得到
        var info = new ProcessStartInfo("powershell.exe") { UseShellExecute = true, WorkingDirectory = Home.User };
        foreach (var arg in new[] { "-NoLogo", "-NoExit", "-Command", _fix.Command }) info.ArgumentList.Add(arg);
        Commands.Start(info)?.Dispose();
        App.Current.Engine.Expect();
    }

    private void OnCopy(ContentDialog sender, ContentDialogButtonClickEventArgs args)
    {
        args.Cancel = true;
        try
        {
            var data = new DataPackage();
            data.SetText(_fix.Command);
            Clipboard.SetContent(data);
            SecondaryButtonText = Words.Say("button.copied");
            _copied = true;
        }
        // 别的程序正占着剪贴板。命令可以选中，用户还能自己复制
        catch (System.Runtime.InteropServices.COMException) { return; }
        App.Current.Engine.Expect();
    }
}
