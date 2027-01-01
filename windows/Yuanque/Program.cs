using Microsoft.UI.Dispatching;
using Microsoft.UI.Xaml;
using Microsoft.Windows.AppLifecycle;
using Yuanque.Host;
using Yuanque.Shell;

namespace Yuanque;

public static class Program
{
    [STAThread]
    private static int Main(string[] args)
    {
        WinRT.ComWrappersSupport.InitializeComWrappers();
        if (args.Contains("--uninstall"))
        {
            CleanUp().GetAwaiter().GetResult();
            return 0;
        }

        // 已经开着一个时，让它把窗口显示出来，自己退出
        var first = AppInstance.FindOrRegisterForKey("app.yuanque");
        if (!first.IsCurrent)
        {
            Native.AllowSetForegroundWindow(first.ProcessId);
            var activation = AppInstance.GetCurrent().GetActivatedEventArgs();
            Task.Run(() => first.RedirectActivationToAsync(activation).AsTask()).Wait(TimeSpan.FromSeconds(10));
            return 0;
        }

        first.Activated += (_, _) => (Application.Current as App)?.OnAnotherLaunch();
        Application.Start(p =>
        {
            SynchronizationContext.SetSynchronizationContext(new DispatcherQueueSynchronizationContext(DispatcherQueue.GetForCurrentThread()));
            _ = new App(args.Contains("--hidden"), args.Contains("--settings") ? typeof(Pages.SettingsPage) : null);
        });
        if (App.Reopening)
        {
            // 先让出位置，不然新开的会以为已经开着一个了
            AppInstance.GetCurrent().UnregisterKey();
            System.Diagnostics.Process.Start(Environment.ProcessPath!, "--settings").Dispose();
        }
        return 0;
    }

    /// <summary>卸载时把改过的东西还原：Claude Code 的状态栏和开机启动。</summary>
    private static async Task CleanUp()
    {
        var home = new Home();
        var wsl = new Wsl();
        var setups = new List<ClaudeSetup> { new LocalClaudeSetup(home) };
        foreach (var distro in await wsl.Running()) setups.Add(new WslClaudeSetup(home, wsl, distro));
        foreach (var setup in setups)
        {
            try { if (await setup.State() == ClaudeState.Connected) await setup.Disconnect(); }
            catch (Exception e) when (e is InvalidOperationException or IOException or UnauthorizedAccessException) { /* 还原不了也不能挡住卸载 */ }
        }
        Autostart.Enabled = false;
    }
}
