package app.yuanque.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.yuanque.desktop.D
import app.yuanque.desktop.host.AppState
import app.yuliang.words.W
import java.awt.Cursor
import kotlin.time.Instant

/** 标题栏上的窗口按钮。 */
enum class Chrome { MINIMIZE, MAXIMIZE, CLOSE }

/** 往哪边拉。数字是 _NET_WM_MOVERESIZE 里的。 */
enum class Edge(val code: Int, val cursor: Int) {
    TOP_LEFT(0, Cursor.NW_RESIZE_CURSOR), TOP(1, Cursor.N_RESIZE_CURSOR), TOP_RIGHT(2, Cursor.NE_RESIZE_CURSOR), RIGHT(3, Cursor.E_RESIZE_CURSOR),
    BOTTOM_RIGHT(4, Cursor.SE_RESIZE_CURSOR), BOTTOM(5, Cursor.S_RESIZE_CURSOR), BOTTOM_LEFT(6, Cursor.SW_RESIZE_CURSOR), LEFT(7, Cursor.W_RESIZE_CURSOR),
}

/** 窗口自己能做的事。标题栏是我们画的，移动和缩放交给窗口管理器，贴边、分屏才和别的程序一样。 */
interface Chassis {
    /** 左边和右边各有哪些按钮，跟着系统的设置走。 */
    val buttons: Pair<List<Chrome>, List<Chrome>>
    /** 占满屏幕或者贴着边，这时没有圆角和阴影。 */
    val flat: Boolean
    /** 窗口四周留给阴影的空。 */
    val margin: Int
    fun press(button: Chrome)
    fun move()
    fun resize(edge: Edge)
}

@Composable
fun Frame(ui: Ui, state: AppState, board: Board, now: Instant, chassis: Chassis) {
    val w = words
    val look = look
    val shape = RoundedCornerShape(if (chassis.flat) 0.dp else 15.dp)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Box(Modifier.fillMaxSize().watchKeyboard().focusRequester(focus).focusable().onKeyEvent { e ->
        if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
        when {
            e.key == Key.Escape && ui.sheet != null -> ui.dismiss()
            e.key == Key.Escape && ui.drawer -> ui.drawer = false
            e.key == Key.F5 || e.isCtrlPressed && e.key == Key.R -> ui.engine.refresh()
            e.isCtrlPressed && e.key == Key.Comma -> ui.sheet = Sheet.Preferences
            e.isCtrlPressed && e.key == Key.W -> chassis.press(Chrome.CLOSE)
            e.isCtrlPressed && e.key == Key.Q -> ui.desk.quit()
            else -> return@onKeyEvent false
        }
        true
    }) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(chassis.margin.dp).then(if (chassis.margin > 0) Modifier.shadow(14.dp, shape, ambientColor = Color(0x99000000), spotColor = Color(0x99000000)) else Modifier).clip(shape).background(look.layer)) {
            val narrow = maxWidth < 760.dp
            Row(Modifier.fillMaxSize()) {
                if (!narrow) { Sidebar(ui, board, chassis, Modifier.width(246.dp)); Box(Modifier.width(1.dp).fillMaxHeight().background(look.divider)) }
                Column(Modifier.fillMaxSize()) {
                    val title = when (val p = ui.page) { Page.Overview -> w[W.PAGE_OVERVIEW]; Page.Usage -> w[W.PAGE_USAGE]; Page.Add -> w[W.PAGE_ADD_ACCOUNT]; is Page.Of -> w.title(p.account) }
                    HeaderBar(chassis, title, left = {
                        if (narrow) { Buttons(chassis, chassis.buttons.first); IconPush(Glyph.SIDEBAR, w[D.APP_MENU]) { ui.drawer = true } }
                        IconPush(Glyph.REFRESH, w[D.APP_REFRESH]) { ui.engine.refresh() }
                    }) { Buttons(chassis, chassis.buttons.second) }
                    key(ui.page, ui.sample) {
                        Scroll(PaddingValues(if (narrow) 16.dp else 24.dp, 12.dp, if (narrow) 16.dp else 24.dp, 28.dp), Modifier.fillMaxSize()) { PageBody(ui, state, board, now) }
                    }
                }
            }
            if (narrow && ui.drawer) {
                Box(Modifier.fillMaxSize().background(Color(0x66000006)).clickable(remember { MutableInteractionSource() }, null) { ui.drawer = false })
                Sidebar(ui, board, chassis, Modifier.width(260.dp).shadow(12.dp), drawer = true)
            }
            Sheets(ui, state, now)
            if (!chassis.flat) Box(Modifier.fillMaxSize().border(1.dp, if (look.dark) Color(0x1FFFFFFF) else Color(0x1F000000), shape))
        }
        if (!chassis.flat) Edges(chassis)
    }
}

@Composable
private fun PageBody(ui: Ui, state: AppState, board: Board, now: Instant) {
    when (val p = ui.page) {
        Page.Overview -> if (!state.config.welcomed && !ui.sample) WelcomePage(ui, state, board) else OverviewPage(ui, board, now)
        Page.Usage -> UsagePage(ui, state, now)
        Page.Add -> AddPage(ui, state)
        is Page.Of -> {
            val a = board.find(p.account)
            // 刚被移除，或者别的电脑不再报它了
            if (a == null) LaunchedEffect(p) { ui.go(Page.Overview) } else DetailPage(ui, state, board, a, now)
        }
    }
}

@Composable
private fun HeaderBar(chassis: Chassis, title: String, left: @Composable () -> Unit, right: @Composable () -> Unit) = Box(Modifier.fillMaxWidth().height(47.dp).handle(chassis).padding(horizontal = 6.dp)) {
    Row(Modifier.align(Alignment.CenterStart), Arrangement.spacedBy(2.dp), Alignment.CenterVertically) { left() }
    T(title, 14.sp, weight = 700, m = Modifier.align(Alignment.Center).padding(horizontal = 84.dp), align = TextAlign.Center, lines = 1)
    Row(Modifier.align(Alignment.CenterEnd), verticalAlignment = Alignment.CenterVertically) { right() }
}

@Composable
private fun Buttons(chassis: Chassis, which: List<Chrome>) {
    val w = words
    for (b in which) Box(Modifier.size(34.dp), Alignment.Center) {
        val (glyph, says) = when (b) { Chrome.MINIMIZE -> Glyph.MINIMIZE to D.APP_MINIMIZE; Chrome.MAXIMIZE -> Glyph.MAXIMIZE to D.APP_MAXIMIZE; Chrome.CLOSE -> Glyph.CLOSE to D.APP_CLOSE }
        IconPush(glyph, w[says], 24.dp, 11.dp, look.control, CircleShape) { chassis.press(b) }
    }
}

/** 按住空的地方拖动窗口，双击占满屏幕。 */
private fun Modifier.handle(chassis: Chassis) = pointerInput(chassis) {
    var last = 0L
    awaitEachGesture {
        val down = awaitFirstDown()
        if (!currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
        val twice = down.uptimeMillis - last < 350
        last = if (twice) 0 else down.uptimeMillis
        if (twice) { chassis.press(Chrome.MAXIMIZE); return@awaitEachGesture }
        while (true) {
            val change = awaitPointerEvent().changes.firstOrNull() ?: break
            if (!change.pressed || change.isConsumed) break
            if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop / 2) { last = 0; chassis.move(); break }
        }
    }
}

@Composable
private fun BoxScope.Edges(chassis: Chassis) {
    val out = (chassis.margin - 6).coerceAtLeast(0).dp
    val thick = if (chassis.margin > 0) 8.dp else 5.dp
    val corner = 16.dp
    @Composable fun Grip(edge: Edge, m: Modifier) = Box(m.pointerHoverIcon(PointerIcon(Cursor(edge.cursor))).pointerInput(edge) { awaitEachGesture { awaitFirstDown(); chassis.resize(edge) } })
    Box(Modifier.fillMaxSize().padding(out)) {
        Grip(Edge.TOP, Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(horizontal = corner).height(thick))
        Grip(Edge.BOTTOM, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = corner).height(thick))
        Grip(Edge.LEFT, Modifier.align(Alignment.CenterStart).fillMaxHeight().padding(vertical = corner).width(thick))
        Grip(Edge.RIGHT, Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = corner).width(thick))
        Grip(Edge.TOP_LEFT, Modifier.align(Alignment.TopStart).size(thick + 2.dp))
        Grip(Edge.TOP_RIGHT, Modifier.align(Alignment.TopEnd).size(thick + 2.dp))
        Grip(Edge.BOTTOM_LEFT, Modifier.align(Alignment.BottomStart).size(thick + 4.dp))
        Grip(Edge.BOTTOM_RIGHT, Modifier.align(Alignment.BottomEnd).size(thick + 4.dp))
    }
}

@Composable
private fun Sidebar(ui: Ui, board: Board, chassis: Chassis, m: Modifier, drawer: Boolean = false) {
    val w = words
    var menu by remember { mutableStateOf(false) }
    Column(m.fillMaxHeight().background(look.side)) {
        HeaderBar(chassis, w[W.APP_NAME], left = {
            if (!drawer) Buttons(chassis, chassis.buttons.first)
            IconPush(Glyph.PLUS, w[W.PAGE_ADD_ACCOUNT]) { ui.go(Page.Add) }
        }) {
            Box {
                IconPush(Glyph.MENU, w[D.APP_MENU]) { menu = true }
                if (menu) Menu({ menu = false }, Alignment.TopEnd, 34) {
                    MenuItem(w[W.BUTTON_REFRESH]) { menu = false; ui.engine.refresh() }
                    MenuItem(w[D.PREFS_TITLE]) { menu = false; ui.drawer = false; ui.sheet = Sheet.Preferences }
                    MenuLine()
                    MenuItem(w[W.BUTTON_QUIT]) { ui.desk.quit() }
                }
            }
        }
        val state = rememberScrollState()
        Box(Modifier.weight(1f)) {
            Column(Modifier.fillMaxSize().verticalScroll(state).padding(vertical = 2.dp)) {
                Item(w[W.PAGE_OVERVIEW], ui.page == Page.Overview, onClick = { ui.go(Page.Overview) }) { Icon(Glyph.HOME, look.text, 17.dp) }
                Item(w[W.PAGE_USAGE], ui.page == Page.Usage, onClick = { ui.go(Page.Usage) }) { Icon(Glyph.CHART, look.text, 17.dp) }
                if (board.accounts.isNotEmpty()) T(w[W.PAGE_ACCOUNTS], 12.sp, look.text2, 600, Modifier.padding(start = 18.dp, top = 16.dp, bottom = 6.dp))
                for (a in board.accounts) Item(a.short, ui.page == Page.Of(a.account), a.brief, if (a.level == Level.LOW || a.level == Level.OUT) look.of(a.level) else look.text2, { ui.go(Page.Of(a.account)) }) {
                    if (a.provider.metered) Ring(a.main?.left?.div(100)?.toFloat(), look.of(a.level), 17.dp, 2.2.dp) else Icon(a.glyph, look.text2, 16.dp)
                }
            }
            Bar(state)
        }
    }
}

@Composable
private fun Item(text: String, on: Boolean, right: String = "", tint: Color = look.text2, onClick: () -> Unit, icon: @Composable () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    val over by touch.collectIsHoveredAsState()
    val focused by touch.ringed()
    val shape = RoundedCornerShape(9.dp)
    Row(
        Modifier.padding(horizontal = 6.dp, vertical = 1.dp).fillMaxWidth().height(38.dp).clip(shape).background(if (on) look.select else if (over) look.hover else Color.Transparent)
            .then(if (focused) Modifier.border(2.dp, look.primary.copy(alpha = .8f), shape) else Modifier)
            .semantics(mergeDescendants = true) { if (right.isNotEmpty()) contentDescription = "$text $right" }
            .selectable(on, touch, null, role = Role.Tab, onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(20.dp), Alignment.Center) { icon() }
        T(text, 13.5.sp, m = Modifier.padding(start = 10.dp).weight(1f), lines = 1)
        if (right.isNotEmpty()) T(right, 12.sp, tint, m = Modifier.padding(start = 8.dp), lines = 1)
    }
}

/** KDE 这类有托盘的桌面上，点图标弹出来的面板。 */
@Composable
fun TrayPanel(ui: Ui, board: Board, m: Modifier = Modifier, onOpen: (Page?) -> Unit, onPrefs: () -> Unit) {
    val w = words
    val shape = RoundedCornerShape(10.dp)
    Column(m.width(360.dp).clip(shape).background(if (look.dark) Color(0xFF2A2E32) else Color(0xFFF7F8F9)).border(1.dp, if (look.dark) Color(0x30FFFFFF) else Color(0x22000000), shape)) {
        Column(Modifier.padding(16.dp, 16.dp, 16.dp, 14.dp)) {
            T(board.headline.title, 18.sp, weight = 600)
            T(board.headline.detail, 12.sp, look.text2, m = Modifier.padding(top = 2.dp))
            if (ui.sample) T(w[W.SAMPLE_TITLE], 12.sp, look.caution, 600, Modifier.padding(top = 4.dp))
        }
        val state = rememberScrollState()
        Box(Modifier.weight(1f, fill = false)) {
            Column(Modifier.verticalScroll(state)) {
                for (a in board.tools) {
                    Box(Modifier.fillMaxWidth().height(1.dp).background(look.divider))
                    Row(Modifier.fillMaxWidth().clickable { onOpen(Page.Of(a.account)) }.padding(16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Gauge(a, 36.dp)
                        val q = a.main
                        Column(Modifier.padding(horizontal = 14.dp).weight(1f)) {
                            T(a.title, weight = 600, lines = 1)
                            val rest = board.overview.tool(a.account)?.windows.orEmpty().filter { it.kind != q?.kind }
                            T(if (q == null) a.note else if (a.level == Level.OLD) a.updated else if (rest.isNotEmpty()) w.windowsLeft(rest) else a.amount.ifEmpty { q.name }, 12.sp, look.text2, lines = 2)
                        }
                        if (q != null) Column(horizontalAlignment = Alignment.End) {
                            T(q.leftText, 20.sp, if (a.level == Level.OLD) look.text2 else look.text, 600, line = 1.2f, lines = 1)
                            T(q.hint, 12.sp, if (q.level == Level.LOW || q.level == Level.OUT) look.of(q.level) else look.text2, lines = 1)
                        }
                    }
                }
                if (board.balances.isNotEmpty()) {
                    Box(Modifier.fillMaxWidth().height(1.dp).background(look.divider))
                    Column(Modifier.padding(16.dp, 11.dp), Arrangement.spacedBy(4.dp)) {
                        for (pair in board.balances.chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            for (a in pair) Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) { T(a.short, 12.sp, look.text2, m = Modifier.weight(1f, fill = false), lines = 1); T(a.money, 12.sp, weight = 600, m = Modifier.padding(start = 8.dp), lines = 1) }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            Box(Modifier.matchParentSize()) { Bar(state) }
        }
        Row(Modifier.fillMaxWidth().background(if (look.dark) Color(0x1F000000) else Color(0x0A000000)).padding(8.dp, 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val touch = remember { MutableInteractionSource() }
            T(w[D.APP_OPEN], color = look.accent, m = Modifier.clip(RoundedCornerShape(7.dp)).clickable(touch, null, role = Role.Button) { onOpen(null) }.padding(8.dp, 6.dp))
            Spacer(Modifier.weight(1f))
            IconPush(Glyph.REFRESH, w[W.BUTTON_REFRESH]) { ui.engine.refresh() }
            IconPush(Glyph.GEAR, w[D.PREFS_TITLE], icon = 16.dp) { onPrefs() }
        }
    }
}
