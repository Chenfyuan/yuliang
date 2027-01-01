package app.yuliang.desktop

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import app.yuliang.forecast.Headline
import app.yuliang.forecast.Overview
import app.yuliang.model.SampleData
import app.yuliang.net.yuliangHttp
import app.yuliang.ui.OverviewScreen
import app.yuliang.ui.TrayPanel
import app.yuliang.ui.YuliangTheme
import io.ktor.client.HttpClient
import io.ktor.client.engine.java.Java
import kotlinx.coroutines.delay
import java.awt.Dimension
import java.awt.Point
import java.awt.event.WindowEvent
import java.awt.event.WindowFocusListener
import kotlin.system.exitProcess
import kotlin.time.Clock
import kotlin.time.Instant

fun main(args: Array<String>) {
    // 要在碰到任何界面类之前设好
    System.setProperty("apple.awt.enableTemplateImages", "true")
    System.setProperty("apple.awt.application.name", "余量")
    val home = Home()
    val single = SingleInstance(home)
    if (!single.acquire()) exitProcess(0)
    application(exitProcessOnExit = true) {
        val scope = rememberCoroutineScope()
        var windowOpen by remember { mutableStateOf("--hidden" !in args) }
        var settingsOpen by remember { mutableStateOf("--settings" in args) }
        var panelAt by remember { mutableStateOf<Point?>(null) }
        var panelClosedAt by remember { mutableStateOf(0L) }

        val tray = remember {
            Tray { click ->
                // 面板开着时点图标，面板会先因为失去焦点关掉，这时不要又把它打开
                if (panelAt == null && System.currentTimeMillis() - panelClosedAt > 250) panelAt = click else panelAt = null
            }
        }
        val notifier = remember { Notifier { tray.icon } }
        val engine = remember { Engine(scope, home, yuliangHttp(HttpClient(Java)), notifier::show).also { it.start() } }
        val hasTray = remember { tray.show() }
        DisposableEffect(Unit) { onDispose { tray.hide() } }
        LaunchedEffect(Unit) {
            // Mac 上窗口关了以后，点程序坞图标应该能再打开
            if (Os.current == Os.MAC) runCatching {
                java.awt.Desktop.getDesktop().addAppEventListener(java.awt.desktop.AppReopenedListener { windowOpen = true })
            }
        }
        LaunchedEffect(Unit) {
            // 托盘用不了时不能藏起来，否则就没有入口了
            if (!hasTray) windowOpen = true
            while (true) { if (single.asked()) windowOpen = true; delay(500) }
        }

        val state by engine.state.collectAsState()
        val now by ticking()
        val sample = System.getenv("YULIANG_SAMPLE") == "1"
        val overview = if (sample) remember(now) { Overview.from(SampleData.history(now), now) } else remember(state.readings, now) { state.overview(now) }
        LaunchedEffect(overview, now) {
            tray.update(overview.tools.firstOrNull { it.provider == overview.advice.tool }?.tightest?.leftPercent, Headline.of(overview, now).line)
        }

        val icon = remember { appIcon() }
        val dark = when (state.config.look) { Look.SYSTEM -> isSystemInDarkTheme(); Look.LIGHT -> false; Look.DARK -> true }

        if (windowOpen) {
            Window(
                onCloseRequest = { if (hasTray) { windowOpen = false; settingsOpen = false } else exitApplication() },
                title = "余量", icon = icon,
                state = rememberWindowState(size = DpSize(430.dp, 780.dp), position = WindowPosition(Alignment.Center)),
                onKeyEvent = { if (it.type == KeyEventType.KeyUp && it.key == Key.Escape && settingsOpen) { settingsOpen = false; true } else false },
            ) {
                LaunchedEffect(Unit) { window.minimumSize = Dimension(360, 480); window.toFront() }
                YuliangTheme(dark) {
                    if (settingsOpen) {
                        SettingsScreen(state, remember { LiveActions(engine) }, now) { settingsOpen = false }
                    } else {
                        OverviewScreen(overview, now, { settingsOpen = true }, sample = sample, notice = state.links["server"]?.problem?.let { "同步失败：$it" })
                    }
                }
            }
        }

        panelAt?.let { at ->
            Panel(at, icon, { panelAt = null; panelClosedAt = System.currentTimeMillis() }) { modifier ->
                YuliangTheme(dark) {
                    TrayPanel(
                        overview, now,
                        onOpen = { panelAt = null; settingsOpen = false; windowOpen = true },
                        onSettings = { panelAt = null; settingsOpen = true; windowOpen = true },
                        onQuit = ::exitApplication, modifier = modifier, sample = sample,
                    )
                }
            }
        }
    }
}

/** 托盘面板：无边框、置顶，点别处就关。先量好内容高度再摆到图标旁边。 */
@Composable
private fun Panel(at: Point, icon: Painter, onClose: () -> Unit, content: @Composable (Modifier) -> Unit) {
    val first = remember { Tray.place(at, Dimension(360, 300)) }
    val state = rememberWindowState(size = DpSize(360.dp, 300.dp), position = WindowPosition(first.x.dp, first.y.dp))
    Window(onCloseRequest = onClose, state = state, title = "余量", icon = icon, undecorated = true, transparent = true, resizable = false, alwaysOnTop = true) {
        DisposableEffect(window) {
            val listener = object : WindowFocusListener {
                override fun windowGainedFocus(e: WindowEvent) = Unit
                override fun windowLostFocus(e: WindowEvent) = onClose()
            }
            window.addWindowFocusListener(listener)
            window.toFront()
            window.requestFocus()
            onDispose { window.removeWindowFocusListener(listener) }
        }
        val density = androidx.compose.ui.platform.LocalDensity.current
        Box(Modifier.fillMaxSize()) {
            content(
                Modifier.onSizeChanged { size ->
                    val height = with(density) { size.height.toDp() }
                    val spot = Tray.place(at, Dimension(360, height.value.toInt()))
                    state.size = DpSize(360.dp, height)
                    state.position = WindowPosition(spot.x.dp, spot.y.dp)
                },
            )
        }
    }
}

@Composable
private fun ticking() = produceState(Clock.System.now()) {
    while (true) { delay(10_000); value = Clock.System.now() }
}

private class LiveActions(private val engine: Engine) : SettingsActions {
    override fun connectClaude(on: Boolean) = engine.connectClaude(on)
    override fun configure(change: (Config) -> Config) = engine.configure(change)
    override fun hasSecret(name: Secrets.Name) = engine.secrets.get(name) != null
    override fun saveKey(name: Secrets.Name, value: String) = engine.saveKey(name, value)
    override suspend fun saveServer(address: String, token: String) = engine.saveServer(address, token)
    override val autostart: Boolean? get() = if (Autostart.available) Autostart.enabled() else null
    override fun setAutostart(on: Boolean) = Autostart.set(on)
}

private fun appIcon(): Painter =
    androidx.compose.ui.res.loadImageBitmap(Home::class.java.getResourceAsStream("/icon.png")!!).let { androidx.compose.ui.graphics.painter.BitmapPainter(it) }
