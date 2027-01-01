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
    private readonly Type? _first;
    private readonly Home _home = new();
    private readonly DispatcherQueue _queue = DispatcherQueue.GetForCurrentThread();
    private DispatcherQueueTimer? _timer;
    private MainWindow? _main;
    private TrayIcon? _tray;
    private TrayPanel? _panel;
    private TrayMenu? _menu;
    private bool _refreshing, _quitting;

    /// <param name="page">打开后先看哪一页。</param>
    public App(bool hidden, Type? page)
    {
        (_hidden, _first) = (hidden, page);
        Settings = WindowSettings.Load(_home);
        Words.Use(Settings.Language, Windows.System.UserProfile.GlobalizationPreferences.Languages.FirstOrDefault() ?? "");
        // 控件自带的文字也要用同一种语言
        Microsoft.Windows.Globalization.ApplicationLanguages.PrimaryLanguageOverride = Words.Tag;
        UnhandledException += (_, e) => _home.Write("last-error.txt", $"{DateTimeOffset.Now:O}\n{e.Message}\n{e.Exception}");
        // 关掉窗口后还要留在托盘里
        DispatcherShutdownMode = DispatcherShutdownMode.OnExplicitShutdown;
        InitializeComponent();
        Engine = new(_home, Http.Create(), (title, text) => _tray?.Notify(title, text));
    }

    public static new App Current => (App)Application.Current;

    public Engine Engine { get; }

    public Dashboard Dashboard { get; } = new();

    public WindowSettings Settings { get; }

    /// <summary>正在看示例数据。</summary>
    public bool IsSample { get; private set; }

    /// <summary>界面上显示的那份状态：真的，或者示例。</summary>
    public AppState Shown => IsSample ? Sample.State(Now, Engine.State.Config) : Engine.State;

    /// <summary>界面上的现在。检查界面时可以把示例固定在一天里的某个时刻，刻度挤不挤跟钟点有关。</summary>
    public DateTimeOffset Now => IsSample && TimeOnly.TryParse(Environment.GetEnvironmentVariable("YUANQUE_CLOCK"), System.Globalization.CultureInfo.InvariantCulture, out var clock)
        ? new DateTimeOffset(DateTime.Today.Add(clock.ToTimeSpan())).ToUniversalTime() : DateTimeOffset.UtcNow;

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
        if (!_hidden) ShowMain(_first);
    }

    private void Refresh()
    {
        Volatile.Write(ref _refreshing, false);
        if (_quitting) return;
        Dashboard.Update(Shown, IsSample, Now);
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

    public void ShowAccount(Who who) => ShowMain(typeof(AccountPage), who.ToString());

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
                _tray?.Notify(Words.Say("tray.stillHere"), Words.Say("tray.stillHere.text"));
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

    /// <summary>退出后要马上再开一次，换语言时用。</summary>
    public static bool Reopening { get; private set; }

    public void Reopen()
    {
        Reopening = true;
        Quit();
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
