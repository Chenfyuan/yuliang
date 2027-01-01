package app.yuanque.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.yuanque.desktop.D
import app.yuanque.desktop.host.AppState
import app.yuanque.desktop.host.Fix
import app.yuanque.desktop.host.FixKind
import app.yuanque.desktop.host.Problem
import app.yuanque.desktop.host.keyed
import app.yuanque.desktop.host.single
import app.yuliang.model.Format
import app.yuliang.model.Provider
import app.yuliang.words.Language
import app.yuliang.words.W
import app.yuliang.words.Wording

@Composable
fun buttonOf(fix: Fix): String = words[when (fix.kind) { FixKind.INSTALL -> W.BUTTON_INSTALL_SIGN_IN; FixKind.LOGIN -> W.BUTTON_SIGN_IN; FixKind.UPDATE -> W.BUTTON_UPDATE; FixKind.KEY -> W.BUTTON_CHANGE_KEY }]

/** 支持哪些服务，哪些已经加了，没加的差哪一步，还能不能再加一个。 */
@Composable
fun AddPage(ui: Ui, state: AppState) {
    val w = words
    when (val j = ui.joining) {
        is Joining.Waiting -> Banner(w[D.JOIN_WAITING, "name" to j.account.name.orEmpty()], w[D.JOIN_WAITING_DETAIL], warn = false, m = Modifier.padding(bottom = 16.dp), button = w[W.BUTTON_CANCEL]) { ui.stopJoining() }
        is Joining.Done -> Banner(w[D.JOIN_DONE, "name" to w.title(j.account)], w[D.JOIN_DONE_DETAIL], warn = false, m = Modifier.padding(bottom = 16.dp), button = w[W.PAGE_OVERVIEW]) { ui.joining = null; ui.go(Page.Overview) }
        Joining.Failed -> Banner(w[D.JOIN_FAILED], w[D.JOIN_FAILED_DETAIL], m = Modifier.padding(bottom = 16.dp), button = w[D.APP_CLOSE]) { ui.joining = null }
        null -> {}
    }
    Head(w[D.ADD_HERE], top = 4.dp)
    Group(Provider.entries.filter { !it.keyed }.flatMap { p ->
        listOfNotNull<@Composable () -> Unit>({ Program(ui, state, p) }, if (!p.single && state.config.of(p).any { state.links[it.id].let { l -> l != null && l.problem != Problem.MISSING } }) ({
            Line(Glyph.PLUS, w[W.ACCOUNT_SIGN_IN_ANOTHER, "provider" to w.name(p)], w[W.ACCOUNT_SIGN_IN_ANOTHER_NOTE]) {
                Push(w[W.BUTTON_SIGN_IN], enabled = ui.joining !is Joining.Waiting, says = w[W.ACCOUNT_SIGN_IN_ANOTHER, "provider" to w.name(p)]) { ui.sheet = Sheet.Join(p) }
            }
        }) else null)
    })
    Head(w[D.ADD_KEYS])
    Group(Provider.entries.filter { it.keyed }.map { p -> { Keyed(ui, state, p) } })
    T(w[if (ui.engine.secrets.encrypted) W.ACCOUNT_KEY_STORED else D.ADD_STORED_FILE], 12.sp, look.text2, m = Modifier.padding(top = 10.dp))
}

/** 靠官方程序读的。 */
@Composable
private fun Program(ui: Ui, state: AppState, p: Provider) {
    val w = words
    val first = state.config.of(p).firstOrNull { it.dir == null }
    val link = first?.let { state.links[it.id] }
    val fix = link?.fix
    val (done, text) = when {
        first == null -> false to w[D.ADD_REMOVED]
        link == null -> false to w[D.ADD_LOOKING]
        link.problem == null -> true to (link.plan?.let { w[D.ADD_PLAN, "plan" to it] } ?: w[D.ADD_READING])
        link.problem == Problem.MISSING -> false to w[if (fix == null) D.ADD_MISSING else D.ADD_NEEDS_TERMINAL]
        else -> (link.problem == Problem.LOGS_ONLY) to w.say(link.problem, first.account)
    }
    Line(Glyph.of(p), w.name(p), text) {
        when {
            first == null -> Push(w[W.BUTTON_ADD], says = "${w[W.BUTTON_ADD]} ${w.name(p)}") { ui.engine.track(p) }
            fix != null -> Push(buttonOf(fix), says = "${buttonOf(fix)} ${w.name(p)}") { ui.repair(fix, first) }
            done -> Done(w[W.STATE_ADDED])
        }
    }
}

/** 填 Key 就能查的。 */
@Composable
private fun Keyed(ui: Ui, state: AppState, p: Provider) {
    val w = words
    val accounts = state.config.of(p)
    val what = when (p) { Provider.MINIMAX -> w[D.ADD_MINIMAX]; Provider.MOONSHOT -> w[D.ADD_MOONSHOT]; else -> w[W.QUOTA_BALANCE] }
    val stuck = accounts.firstNotNullOfOrNull { a -> state.links[a.id]?.problem?.let { a to w.say(it, a.account) } }
    val text = when {
        stuck != null && accounts.size > 1 -> w[D.ADD_ONE_PROBLEM, "name" to (stuck.first.name ?: w.name(p)), "problem" to stuck.second]
        stuck != null -> stuck.second
        accounts.size > 1 -> w.count(D.ADD_SEVERAL, accounts.size)
        else -> what
    }
    Line(Glyph.of(p), w.name(p), text) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            if (accounts.isNotEmpty()) Done(w[W.STATE_ADDED])
            Push(w[if (accounts.isEmpty()) W.BUTTON_ADD_KEY else W.BUTTON_ADD_ANOTHER], says = "${w[if (accounts.isEmpty()) W.BUTTON_ADD_KEY else W.BUTTON_ADD_ANOTHER]} ${w.name(p)}") { ui.sheet = Sheet.Key(p) }
        }
    }
}

/** 第一次打开：找到了什么，还差哪一步，还能加什么。 */
@Composable
fun WelcomePage(ui: Ui, state: AppState, board: Board) {
    val w = words
    val found = board.accounts.filter { !it.provider.keyed || it.hasData }
    val programs = found.count { !it.provider.keyed }
    val looking = Provider.entries.any { p -> !p.keyed && state.config.of(p).any { it.dir == null && it.id !in state.links } }
    Spacer(Modifier.height(20.dp))
    T(w[W.APP_TAGLINE], 28.sp, weight = 600, line = 1.3f)
    val said = if (programs > 0) w.count(D.WELCOME_FOUND, programs).let { if (w.language == Language.ZH) w[D.WELCOME_FOUND, "n" to chinese(programs)] else it } else w[if (looking) D.WELCOME_LOOKING else D.WELCOME_NONE]
    T(w.sentences(said, w[D.WELCOME_PRIVACY]), 14.sp, look.text2, m = Modifier.padding(top = 4.dp, bottom = 24.dp))
    for (a in found) Card(Modifier.fillMaxWidth().padding(bottom = 8.dp), PaddingValues(16.dp, 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Gauge(a, 36.dp)
            val q = a.main
            Column(Modifier.padding(horizontal = 14.dp).weight(1f)) {
                T(a.title, weight = 600, lines = 1)
                T(if (q != null) w[D.WELCOME_READ, "quota" to w.inside(q.name), "left" to Format.percent(q.left)] else if (a.hasData) moneyNote(a) else if (a.fix?.kind == FixKind.LOGIN) w[D.WELCOME_SIGN_IN, "provider" to w.name(a.provider)] else a.note, 12.sp, look.text2)
            }
            if (a.hasData) Done(w[D.WELCOME_READY]) else a.fix?.let { fix -> Push(buttonOf(fix), main = true, says = "${buttonOf(fix)} ${a.title}") { ui.repair(fix, a.here) } }
        }
    }
    T(w[W.PAGE_MORE], weight = 600, m = Modifier.padding(top = 20.dp, bottom = 10.dp))
    val rest = Provider.entries.filter { p -> found.none { it.provider == p } }
    BoxWithConstraints {
        val columns = if (maxWidth < 560.dp) 2 else 3
        // 格子放得下就全列出来，最后一格总是“全部服务”
        val tiles: List<Triple<Glyph, String, Pair<String, () -> Unit>>> = rest.take(columns * 3 - 1).map { p ->
            val fix = state.config.of(p).firstOrNull()?.let { state.links[it.id]?.fix }
            val detail = if (p.keyed) w[W.BUTTON_ADD_KEY] else if (fix != null) buttonOf(fix) else w[D.WELCOME_AUTO]
            Triple(Glyph.of(p), w.name(p), detail to { if (p.keyed) ui.sheet = Sheet.Key(p) else if (fix != null) ui.repair(fix) else ui.go(Page.Add) })
        } + Triple(Glyph.PLUS, w[D.WELCOME_ALL], w[D.WELCOME_ALL_DETAIL] to { ui.go(Page.Add) })
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (row in tiles.chunked(columns)) Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
                for ((glyph, name, rest2) in row) Card(Modifier.weight(1f).fillMaxHeight(), PaddingValues(16.dp, 12.dp), onClick = rest2.second) {
                    Row(verticalAlignment = Alignment.CenterVertically) { Icon(glyph, look.text, 18.dp); Column(Modifier.padding(start = 14.dp)) { T(name, lines = 1); T(rest2.first, 12.sp, look.text2) } }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    Row(Modifier.padding(top = 20.dp), Arrangement.spacedBy(8.dp)) {
        if (board.accounts.any { it.hasData }) Push(w[W.BUTTON_ENTER], main = true) { ui.welcomed() }
        Push(w[W.BUTTON_TRY_SAMPLE]) { ui.showSample(true) }
    }
}

/** 一个、两个、三个。 */
private fun chinese(n: Int) = if (n < 10) "一两三四五六七八九"[n - 1].toString() else " $n "
