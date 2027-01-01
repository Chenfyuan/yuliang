using Microsoft.UI.Dispatching;
using Microsoft.UI.Xaml;
using Yuanque.Host;
using Yuanque.Model;
using Yuanque.Net;
using Yuanque.Pages;
using Yuanque.Shell;

namespace Yuanque;

public sealed partial class App : Application
{
    private readonly bool _hidden;
    private readonly Home _home = new();
    private readonly DispatcherQueue _queue = DispatcherQueue.GetForCurrentThread();
    private DispatcherQueueTimer? _timer;
    private MainWindow? _main;
    private TrayIcon? _tray;
    private TrayPanel? _panel;
    private TrayMenu? _menu;
    private bool _refreshing, _quitting;

    public App(bool hidden)
    {
        _hidden = hidden;
        // 界面是中文的，控件自带的文字也要跟着用中文
        Microsoft.Windows.Globalization.ApplicationLanguages.PrimaryLanguageOverride = "zh-CN";
        if (Environment.GetEnvironmentVariable("YUANQUE_TRACE") is { Length: > 0 } trace)
        {
            AppDomain.CurrentDomain.FirstChanceException += (_, e) => { try { File.AppendAllText(trace, $"{e.Exception.GetType()} {e.Exception.HResult:X8} {e.Exception.Message}\n{new System.Diagnostics.StackTrace(1)}\n\n"); } catch (IOException) { } };
            DebugSettings.LayoutCycleTracingLevel = LayoutCycleTracingLevel.High;
            DebugSettings.IsXamlResourceReferenceTracingEnabled = true;
            DebugSettings.XamlResourceReferenceFailed += (_, e) => File.AppendAllText(trace, $"缺资源 {e.Message}\n");
        }
        UnhandledException += (_, e) => _home.Write("last-error.txt", $"{DateTimeOffset.Now:O}\n{e.Message}\n{e.Exception}");
        // 关掉窗口后还要留在托盘里
        DispatcherShutdownMode = DispatcherShutdownMode.OnExplicitShutdown;
        InitializeComponent();
        Settings = WindowSettings.Load(_home);
        Engine = new(_home, Http.Create(), (title, text) => _tray?.Notify(title, text));
    }

    public static new App Current => (App)Application.Current;

    public Engine Engine { get; }

    public Dashboard Dashboard { get; } = new();

    public WindowSettings Settings { get; }

    /// <summary>正在看示例数据。</summary>
    public bool IsSample { get; private set; }

    /// <summary>界面上显示的那份状态：真的，或者示例。</summary>
    public AppState Shown => IsSample ? Sample.State(DateTimeOffset.UtcNow, Engine.State.Config) : Engine.State;

    /// <summary>数据或设置变了，在界面线程上触发。</summary>
    public event Action? Refreshed;

    protected override void OnLaunched(LaunchActivatedEventArgs args)
    {
        _tray = new(OnTrayClick, OnTrayMenu, ShowMain);
        Engine.Changed += () =>
        {
            // 一次采集会连着变好几下，合在一起刷新
            if (Interlocked.Exchange(ref _refreshing, true)) return;
            _queue.TryEnqueue(Refresh);
        };
        _timer = _queue.CreateTimer();
        _timer.Interval = TimeSpan.FromSeconds(15);
        _timer.Tick += (_, _) => Refresh();
        _timer.Start();
        Refresh();
        Engine.Start();
        if (!_hidden) ShowMain();
    }

    private void Refresh()
    {
        Volatile.Write(ref _refreshing, false);
        if (_quitting) return;
        Dashboard.Update(Shown, IsSample, DateTimeOffset.UtcNow);
        _tray?.Update(Dashboard.Tooltip, Dashboard.TightestLeft);
        Refreshed?.Invoke();
    }

    public void OnAnotherLaunch() => _queue.TryEnqueue(ShowMain);

    /// <summary>看看示例数据，或者回到真的。</summary>
    public void ShowSample(bool on)
    {
        IsSample = on;
        Refresh();
        _main?.GoHome();
    }

    public void Welcomed()
    {
        Settings.Welcomed = true;
        Settings.Save();
        _main?.GoHome();
    }

    public void ShowMain() => ShowMain(null);

    public void ShowAccount(Provider provider) => ShowMain(typeof(AccountPage), provider.ToString());

    /// <param name="which">页面要看哪一个，比如哪个账户。</param>
    public void ShowMain(Type? page, string? which = null)
    {
        if (_quitting) return;
        _panel?.Hide();
        if (_main is null)
        {
            _main = new();
            _main.Closed += (_, _) =>
            {
                _main = null;
                if (_quitting || Settings.ToldAboutTray) return;
                Settings.ToldAboutTray = true;
                Settings.Save();
                _tray?.Notify("圆缺还在运行", "它在任务栏右侧的托盘里。要退出，右键点托盘图标。");
            };
        }
        if (page is not null) _main.GoTo(page, which);
        _main.BringToFront();
    }

    public void ApplyLook() => _main?.ApplyLook();

    private void OnTrayClick()
    {
        _panel ??= new();
        _panel.Toggle(_tray!.Bounds);
    }

    private void OnTrayMenu(int x, int y)
    {
        _menu ??= new();
        _menu.Show(x, y);
    }

    public void Quit()
    {
        if (_quitting) return;
        _quitting = true;
        _timer?.Stop();
        Engine.Dispose();
        // 先把窗口都关好再结束，不然 WinUI 会在退出时报错
        _main?.Close();
        _panel?.Close();
        _menu?.Close();
        _tray?.Dispose();
        _tray = null;
        _queue.TryEnqueue(DispatcherQueuePriority.Low, Exit);
    }
}
