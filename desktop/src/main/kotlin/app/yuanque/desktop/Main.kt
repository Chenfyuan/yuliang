package app.yuanque.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.loadImageBitmap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ApplicationScope
import androidx.compose.ui.window.Window
import androidx.compose.ui.awt.SwingWindow
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import app.yuanque.desktop.host.Engine
import app.yuanque.desktop.host.Fix
import app.yuanque.desktop.host.Home
import app.yuanque.desktop.host.Shade
import app.yuanque.desktop.host.Terminal
import app.yuanque.desktop.host.Tongue
import app.yuanque.desktop.shell.APP_ID
import app.yuanque.desktop.shell.Autostart
import app.yuanque.desktop.shell.Bus
import app.yuanque.desktop.shell.Shell
import app.yuanque.desktop.shell.SingleInstance
import app.yuanque.desktop.shell.TrayIcon
import app.yuanque.desktop.shell.X11
import app.yuanque.desktop.shell.iconName
import app.yuanque.desktop.shell.systemLanguage
import app.yuanque.desktop.shell.zoomed
import app.yuanque.desktop.ui.Board
import app.yuanque.desktop.ui.Desk
import app.yuanque.desktop.ui.Frame
import app.yuanque.desktop.ui.Level
import app.yuanque.desktop.ui.Look
import app.yuanque.desktop.ui.Page
import app.yuanque.desktop.ui.Sheet
import app.yuanque.desktop.ui.Themed
import app.yuanque.desktop.ui.TrayPanel
import app.yuanque.desktop.ui.Ui
import app.yuanque.desktop.ui.shortcut
import app.yuanque.desktop.ui.watchKey
import app.yuliang.forecast.Alert
import app.yuliang.forecast.Overview
import app.yuliang.net.yuliangHttp
import app.yuliang.words.Language
import app.yuliang.words.W
import app.yuliang.words.Wording
import io.ktor.client.HttpClient
import io.ktor.client.engine.java.Java
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.awt.Dimension
import java.awt.GraphicsEnvironment
import java.awt.MouseInfo
import java.awt.Point
import java.awt.Rectangle
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.roundToInt
import kotlin.system.exitProcess
import kotlin.time.Clock

fun main(args: Array<String>) {
    X11.scale()
    val home = Home()
    val single = SingleInstance(home)
    if (!single.acquire()) exitProcess(0)
    X11.name(APP_ID)
    Autostart.upgrade()
    val bus = Bus.open()
    // 先等一下系统的深浅色，免得窗口先白后黑。系统答得慢就先打开，答了再换
    val style = CompletableFuture.supplyAsync { bus?.style() ?: NO_STYLE }
    val first = runCatching { style.get(700, TimeUnit.MILLISECONDS) }.getOrDefault(NO_STYLE)
    application(exitProcessOnExit = true) { App(home, single, bus, first, style, "--hidden" in args) }
}

@Composable
private fun ApplicationScope.App(home: Home, single: SingleInstance, bus: Bus?, first: Bus.Style, asking: CompletableFuture<Bus.Style>, hidden: Boolean) {
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(!hidden) }
    // 每次要叫到最前面就加一
    var front by remember { mutableStateOf(0) }
    var panel by remember { mutableStateOf<Point?>(null) }
    var panelClosed by remember { mutableStateOf(0L) }
    var hasTray by remember { mutableStateOf(false) }
    val system = remember { Language.of(systemLanguage()) }

    val picture = remember { iconName(home) }

    fun show() { panel = null; open = true; front++ }

    lateinit var ui: Ui
    val engine = remember {
        lateinit var made: Engine
        made = Engine(scope, home, yuliangHttp(HttpClient(Java)), { alert: Alert, overview: Overview ->
            val words = wordsOf(made.state.value.config.language, system)
            val notice = words.alert(alert, overview, Clock.System.now())
            bus?.notify(words[W.APP_NAME], picture, notice.title, notice.text, words[D.APP_OPEN]) { ui.go(Page.Of(alert.owner)); show() }
        })
        made
    }
    val desk = remember {
        object : Desk {
            override val hasTray get() = hasTray
            override val startup get() = if (Autostart.available) Autostart.on else null
            override fun setStartup(on: Boolean) { Autostart.on = on }
            override fun run(fix: Fix) = wordsOf(engine.state.value.config.language, system).let { Terminal.open(home, fix.command, it[D.TERMINAL_DONE], it[D.TERMINAL_FAILED]) }
            override fun copy(text: String) = Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
            override fun browse(address: String) = app.yuanque.desktop.shell.browse(address)
            override fun openFolder() = app.yuanque.desktop.shell.browse(home.dir.toString())
            override fun quit() = leave(bus)
        }
    }
    ui = remember { Ui(engine, desk, scope).also { if (System.getenv("YUANQUE_SAMPLE") == "1") it.showSample(true) } }

    val live by engine.state.collectAsState()
    val tick by produceState(0) { while (true) { delay(10_000); value++ } }
    // 来了新数据马上按现在算一遍，不等下一次
    val now = remember(tick, live) { Clock.System.now() }
    // 看示例的时候，首选项里的手机和后端还是真的
    val state = if (ui.sample) remember(now, live) { Ui.sample(now, live.config).copy(serving = live.serving, syncedAt = live.syncedAt, offline = live.offline) } else live
    val words = wordsOf(live.config.language, system)
    val board = remember(state, now, words) { Board.of(state, now, words) }
    val style by produceState(first) { asking.thenAccept { value = it }; bus?.onStyle { value = bus.style() } }
    val prefersDark = style.dark == true
    val dark = when (live.config.look) { Shade.SYSTEM -> prefersDark; Shade.LIGHT -> false; Shade.DARK -> true }

    val tray = remember {
        bus?.Tray({ panel = null }) { x, y ->
            // 面板开着时点图标，面板会先因为失去焦点关掉，这时不要又把它打开
            if (panel == null && System.currentTimeMillis() - panelClosed > 250) panel = where(x, y) else panel = null
        }
    }
    LaunchedEffect(Unit) {
        engine.start()
        launch(Dispatchers.IO) { tray?.show { hasTray = it }; hasTray = tray?.hosted == true }
        while (true) {
            when (single.asked()) { SingleInstance.Asked.SHOW -> show(); SingleInstance.Asked.MAKE_WAY -> leave(bus); null -> {} }
            delay(300)
        }
    }
    LaunchedEffect(tray, board.tightest, board.level, prefersDark) {
        val look = if (darkPanel(prefersDark)) Look.DARK else Look.LIGHT
        tray?.icon(TrayIcon.draw(board.tightest, look.dark, if (board.level == Level.LOW || board.level == Level.OUT) look.of(board.level).toArgb() else null))
    }
    LaunchedEffect(tray, board.headline, words, ui.sample) {
        val title = if (ui.sample) words.sentences(words[W.SAMPLE_TITLE]) else words[W.APP_NAME]
        tray?.update(title, board.headline.title + "\n" + board.headline.detail, listOf(
            Bus.Row(board.headline.title, false), null,
            Bus.Row(words[D.APP_OPEN]) { show() }, Bus.Row(words[W.BUTTON_REFRESH]) { engine.refresh() }, Bus.Row(words[D.PREFS_TITLE]) { ui.sheet = Sheet.Preferences; show() }, null,
            Bus.Row(words[W.BUTTON_QUIT]) { leave(bus) },
        ))
    }

    val icon = remember { BitmapPainter(loadImageBitmap(Home::class.java.getResourceAsStream("/icon.png")!!)) }
    val size = rememberWindowState(size = firstSize(), position = WindowPosition(Alignment.Center))
    if (open) {
        val close = rememberUpdatedState {
            open = false
            ui.sheet = null
            if (!engine.state.value.config.toldBackground) {
                engine.configure { it.copy(toldBackground = true) }
                bus?.notify(words[W.APP_NAME], picture, words[D.BACKGROUND_TITLE], words[if (hasTray) D.BACKGROUND_TRAY else D.BACKGROUND_PLAIN], words[D.APP_OPEN]) { show() }
            }
        }
        var chassis by remember { mutableStateOf<Shell?>(null) }
        Window(
            { close.value() }, size, title = words[W.APP_NAME], icon = icon, undecorated = true, transparent = X11.shadows,
            onPreviewKeyEvent = ::watchKey, onKeyEvent = { e -> chassis?.let { shortcut(e, ui, it) } == true },
        ) {
            val shell = remember { Shell(window, { style.buttons }) { close.value() }.also { chassis = it } }
            DisposableEffect(window) {
                window.minimumSize = Dimension((360 + 2 * shell.margin).zoomed, (420 + 2 * shell.margin).zoomed)
                if (!window.isDisplayable) window.addNotify()
                shell.attach()
                onDispose {}
            }
            LaunchedEffect(front) { if (front > 0) { size.isMinimized = false; window.toFront(); X11.toFront(window) } }
            Zoomed(dark, words) { Frame(ui, state, board, now, shell) }
        }
    }
    panel?.let { at ->
        Panel(at, words[W.APP_NAME], icon, { panel = null; panelClosed = System.currentTimeMillis() }) { modifier ->
            Zoomed(dark, words) { TrayPanel(ui, board, modifier, { page -> page?.let(ui::go); show() }) { ui.sheet = Sheet.Preferences; show() } }
        }
    }
}

/** 马上退出。后台可能正等着官方程序回答，不等它。数据都是先写临时文件再改名，停在哪一步都不会坏。 */
private fun leave(bus: Bus?) { thread { bus?.close(); exitProcess(0) } }

@Composable
private fun Zoomed(dark: Boolean, words: Wording, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density * X11.zoom, density.fontScale)) { Themed(dark, words, content) }
}

private fun wordsOf(tongue: Tongue, system: Language): Wording = Wording.of(when (tongue) { Tongue.SYSTEM -> system; Tongue.ZH -> Language.ZH; Tongue.EN -> Language.EN })

/** GNOME、Ubuntu 和 Cinnamon 的面板一直是深色的，别的桌面跟着系统的深浅走。 */
private fun darkPanel(prefersDark: Boolean) = prefersDark || System.getenv("XDG_CURRENT_DESKTOP").orEmpty().split(':').any { it.equals("GNOME", true) || it.equals("Unity", true) || it.equals("X-Cinnamon", true) }

/** 设计图的大小，屏幕小时缩到放得下。 */
private fun firstSize(): DpSize {
    val edge = if (X11.shadows) 2 * Shell.SHADOW else 0
    val room = workArea(null)
    return DpSize((1104 + edge).zoomed.coerceAtMost(room.width).dp, (732 + edge).zoomed.coerceAtMost(room.height).dp)
}

/** 点图标的位置。Wayland 上问不到鼠标在哪，用桌面告诉我们的。 */
private fun where(x: Int, y: Int): Point = MouseInfo.getPointerInfo()?.location?.takeIf { System.getenv("XDG_SESSION_TYPE") != "wayland" || x == 0 && y == 0 } ?: Point(x, y)

/** [at] 所在那块屏幕除去面板的地方。 */
private fun workArea(at: Point?): Rectangle {
    val all = GraphicsEnvironment.getLocalGraphicsEnvironment()
    val screen = all.screenDevices.map { it.defaultConfiguration }.firstOrNull { at != null && at in it.bounds } ?: all.defaultScreenDevice.defaultConfiguration
    val cut = Toolkit.getDefaultToolkit().getScreenInsets(screen)
    return screen.bounds.let { Rectangle(it.x + cut.left, it.y + cut.top, it.width - cut.left - cut.right, it.height - cut.top - cut.bottom) }
}

/** 托盘面板：置顶，不进任务栏，点别处就关。先量好内容高度再摆到图标旁边。 */
@Composable
private fun Panel(at: Point, name: String, icon: BitmapPainter, onClose: () -> Unit, content: @Composable (Modifier) -> Unit) {
    val area = remember { workArea(at) }
    val density = LocalDensity.current
    SwingWindow(
        create = {
            ComposeWindow().apply {
                type = java.awt.Window.Type.UTILITY
                title = name
                iconImage = icon.toAwtImage(density, LayoutDirection.Ltr)
                isUndecorated = true
                isTransparent = X11.shadows
                isResizable = false
                isAlwaysOnTop = true
                bounds = Rectangle(TrayIcon.place(at.x, at.y, WIDTH.zoomed, 420.zoomed, area), Dimension(WIDTH.zoomed, 420.zoomed))
                addWindowFocusListener(object : WindowAdapter() { override fun windowLostFocus(e: WindowEvent) = onClose() })
                addWindowListener(object : WindowAdapter() { override fun windowOpened(e: WindowEvent) { X11.skipTaskbar(this@apply) } })
            }
        },
        dispose = { it.dispose() },
    ) {
        LaunchedEffect(window) { window.toFront(); X11.toFront(window); window.requestFocus() }
        val inside = LocalDensity.current
        Box(Modifier.fillMaxSize(), Alignment.TopStart) {
            content(Modifier.onSizeChanged { s ->
                val height = with(inside) { s.height.toDp() }.value.roundToInt().coerceAtMost(area.height - 16)
                if (height != window.height) window.bounds = Rectangle(TrayIcon.place(at.x, at.y, WIDTH.zoomed, height, area), Dimension(WIDTH.zoomed, height))
            })
        }
    }
}

private const val WIDTH = 360
private val NO_STYLE = Bus.Style(null, null)
