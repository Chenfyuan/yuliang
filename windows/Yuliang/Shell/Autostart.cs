using Microsoft.Win32;

namespace Yuliang.Shell;

/// <summary>开机启动。用户也可能在任务管理器里关掉它，那边的开关记在 StartupApproved 里。</summary>
public static class Autostart
{
    private const string Name = "Yuliang";
    private const string Run = @"Software\Microsoft\Windows\CurrentVersion\Run";
    private const string Approved = @"Software\Microsoft\Windows\CurrentVersion\Explorer\StartupApproved\Run";

    public static bool Enabled
    {
        get
        {
            using var run = Registry.CurrentUser.OpenSubKey(Run);
            using var approved = Registry.CurrentUser.OpenSubKey(Approved);
            // 第一个字节是奇数表示被关掉了
            return run?.GetValue(Name) is string && !(approved?.GetValue(Name) is byte[] { Length: > 0 } flags && flags[0] % 2 == 1);
        }
        set
        {
            using var run = Registry.CurrentUser.CreateSubKey(Run);
            using var approved = Registry.CurrentUser.OpenSubKey(Approved, writable: true);
            approved?.DeleteValue(Name, throwOnMissingValue: false);
            if (value) run.SetValue(Name, $"\"{Environment.ProcessPath}\" --hidden");
            else run.DeleteValue(Name, throwOnMissingValue: false);
        }
    }
}
