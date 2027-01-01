using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;

namespace Yuanque.Controls;

/// <summary>给账户起名字、改名字。名字不行就留在原地说明，不关掉。</summary>
public sealed partial class NameDialog : ContentDialog
{
    private readonly Func<string, Task<string?>> _save;
    private bool _saved;

    private NameDialog(string title, string button, string name, string hint, Func<string, Task<string?>> save)
    {
        InitializeComponent();
        _save = save;
        (Title, PrimaryButtonText, Label.Text, Hint.Text) = (title, button, name, hint);
        Label.SelectAll();
    }

    /// <param name="save">返回错误说明，null 表示可以了。</param>
    /// <returns>存好了没有。</returns>
    public static async Task<bool> Ask(string title, string button, string name, string hint, Func<string, Task<string?>> save, XamlRoot root)
    {
        var dialog = new NameDialog(title, button, name, hint, save) { XamlRoot = root, RequestedTheme = ((FrameworkElement)root.Content).ActualTheme };
        await dialog.ShowAsync();
        return dialog._saved;
    }

    private async void OnSave(ContentDialog sender, ContentDialogButtonClickEventArgs args)
    {
        var wait = args.GetDeferral();
        IsPrimaryButtonEnabled = false;
        var error = await _save(Label.Text);
        IsPrimaryButtonEnabled = true;
        _saved = error is null;
        args.Cancel = !_saved;
        Problem.Message = error ?? "";
        Problem.IsOpen = error is not null;
        wait.Complete();
    }
}
