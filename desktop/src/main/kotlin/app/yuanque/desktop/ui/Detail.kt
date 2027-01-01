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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.yuanque.desktop.D
import app.yuanque.desktop.host.AppState
import app.yuanque.desktop.host.ClaudeSetup
import app.yuanque.desktop.host.Problem
import app.yuanque.desktop.host.keyed
import app.yuanque.desktop.host.single
import app.yuliang.forecast.Trend
import app.yuliang.model.Provider
import app.yuliang.model.WindowKind
import app.yuliang.words.Language
import app.yuliang.words.W
import app.yuliang.words.Wording
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

/** 一个账户的详情：每个额度、怎么用掉的，和只管这个账户的设置。 */
@Composable
fun DetailPage(ui: Ui, state: AppState, board: Board, a: AccountView, now: Instant) {
    val w = words
    T(if (a.plan == null) a.updated else if (a.updated.isEmpty()) w[W.QUOTA_PLAN, "plan" to a.plan] else w[D.ACCOUNT_ABOUT, "plan" to a.plan, "updated" to w.inside(a.updated)], 14.sp, look.text2)
    Spacer(Modifier.height(16.dp))
    val trouble = board.troubles.firstOrNull { it.account == a.account }
    if (trouble != null) TroubleBanner(ui, trouble, Modifier.padding(bottom = 12.dp))
    else if (a.here != null && a.provider == Provider.CLAUDE_CODE && a.here.dir == null && state.elsewhere && a.hasData) Banner(w[D.ELSEWHERE_TITLE], w[D.ELSEWHERE_DETAIL], warn = false, m = Modifier.padding(bottom = 12.dp))
    if (!a.hasData) Card(Modifier.fillMaxWidth().padding(bottom = 12.dp), PaddingValues(20.dp, 18.dp)) {
        T(a.note.ifEmpty { w[D.WAITING_FIRST] }, 14.sp)
        a.fix?.let { fix -> Spacer(Modifier.height(12.dp)); Push(buttonOf(fix), main = true) { ui.repair(fix, a.here) } }
    }
    BoxWithConstraints {
        val columns = if (maxWidth < 560.dp) 1 else 2
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (row in a.quotas.chunked(columns)) Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(12.dp)) {
                for (q in row) Big(q, Modifier.weight(1f).fillMaxHeight())
            }
            if (a.money.isNotEmpty()) Card(Modifier.fillMaxWidth(), PaddingValues(20.dp, 18.dp)) { T(w[W.QUOTA_BALANCE], 13.sp, look.text2); T(a.money, 36.sp, weight = 600, line = 1.2f) }
        }
    }
    Path(state, a, now)
    if (!ui.sample) Settings(ui, state, a)
}

@Composable
private fun Big(q: QuotaView, m: Modifier) = Card(m, PaddingValues(20.dp, 18.dp)) {
    Row(Modifier.semantics(mergeDescendants = true) { contentDescription = q.spoken }, verticalAlignment = Alignment.CenterVertically) {
        Ring((q.left / 100).toFloat(), look.of(q.level), 84.dp, 5.5.dp)
        Column(Modifier.padding(start = 22.dp).weight(1f)) {
            T(q.name, 13.sp, look.text2)
            T(q.leftText, 36.sp, if (q.level == Level.OLD) look.text2 else look.text, 600, line = 1.15f)
            Hint(q, full = true)
        }
    }
}

/** 5 小时的额度看半天，更长的看一周。 */
@Composable
private fun Path(state: AppState, a: AccountView, now: Instant) {
    val w = words
    val kind = if (a.quotas.any { it.kind == WindowKind.FIVE_HOUR }) WindowKind.FIVE_HOUR else a.main?.kind ?: return
    val short = kind == WindowKind.FIVE_HOUR
    val from = now - if (short) 12.hours else 7.days
    val points = remember(state.ledger, now, a.account) { Trend.of(state.ledger.readings(a.account, kind), from, now) }
    if (points.size < 3) return
    Spacer(Modifier.height(12.dp))
    Card(Modifier.fillMaxWidth(), PaddingValues(20.dp, 16.dp)) {
        val title = w[if (short) D.ACCOUNT_TREND else D.ACCOUNT_TREND_WEEK, "quota" to w.quota(kind)]
        T(title, weight = 600)
        Spacer(Modifier.height(12.dp))
        TrendChart(listOf(TrendLine(points, look.accent)), Trend.ticks(from, now), says = title)
    }
}

@Composable
private fun Settings(ui: Ui, state: AppState, a: AccountView) {
    val w = words
    val here = a.here
    val config = state.config
    val computers = a.computers.map { if (w.language == Language.ZH) "“$it”" else "“$it”" }.let { w.list(it) }
    Head(w[D.ACCOUNT_SECTION])
    Group(buildList {
        add { Line(Glyph.EYE, w[W.ACCOUNT_SHOW_IN_OVERVIEW]) { Toggle(a.account !in config.hidden, w[W.ACCOUNT_SHOW_IN_OVERVIEW]) { on -> ui.configure { it.show(a.account, on) } } } }
        if (a.provider.metered) add {
            Line(Glyph.BELL, w[W.SETTINGS_ALERTS_SOON], if (config.alerts) null else w[D.ACCOUNT_ALERTS_OFF]) {
                Toggle(config.alerts && a.account !in config.muted, w[W.SETTINGS_ALERTS_SOON], enabled = config.alerts) { on -> ui.configure { it.mute(a.account, !on) } }
            }
        }
        if (here != null && here.provider == Provider.CLAUDE_CODE && here.dir == null && state.setup != ClaudeSetup.State.NOT_FOUND && state.links[here.id]?.problem != Problem.MISSING) add { StatusLine(ui, state) }
        if (here != null && (!a.provider.single)) add {
            val name = a.account.name
            Line(Glyph.TAG, w[W.ACCOUNT_NAME], if (name == null) w[D.ACCOUNT_NAME_NONE] else if (a.computers.isEmpty()) name else w[D.ACCOUNT_NAME_ALSO, "name" to name, "computers" to computers]) {
                Push(w[W.BUTTON_RENAME], says = w[D.ACCOUNT_NAME_CHANGE]) { ui.sheet = Sheet.Name(here) }
            }
        }
        if (here != null && a.provider.keyed) add {
            val region = here.region?.let(w::region)
            Line(Glyph.KEY, w[D.KEY_LABEL], if (!ui.engine.secrets.encrypted) w[D.ACCOUNT_KEY_FILE] else if (region == null) w[D.ACCOUNT_KEY_LOCAL_PLAIN] else w[D.ACCOUNT_KEY_LOCAL, "region" to region]) {
                Push(w[W.BUTTON_CHANGE_KEY], says = w[D.ACCOUNT_KEY_CHANGE]) { ui.sheet = Sheet.Key(a.provider, here) }
            }
        }
        if (here != null) add {
            Line(Glyph.TRASH, w[W.ACCOUNT_REMOVE], w[when { a.provider.keyed -> D.ACCOUNT_REMOVE_KEY_NOTE; here.dir == null -> D.ACCOUNT_REMOVE_FIRST_NOTE; here.owned -> D.ACCOUNT_REMOVE_EXTRA_NOTE; else -> D.ACCOUNT_REMOVE_FOLDER_NOTE }]) {
                Push(w[W.BUTTON_REMOVE], danger = true) { ui.sheet = Sheet.Remove(here) }
            }
        }
    })
    if (here == null && computers.isNotEmpty()) T(w[D.ACCOUNT_FROM, "computers" to computers], 12.sp, look.text2, m = Modifier.padding(top = 10.dp))
}

@Composable
private fun StatusLine(ui: Ui, state: AppState) {
    val w = words
    var broken by remember { mutableStateOf(false) }
    val connected = state.setup == ClaudeSetup.State.CONNECTED
    val said = when {
        broken || state.setup == ClaudeSetup.State.BROKEN -> D.LINE_BROKEN
        !connected -> D.LINE_READY
        state.heard == ClaudeSetup.Heard.WORKING -> D.LINE_WORKING
        state.heard == ClaudeSetup.Heard.NO_LIMITS -> D.LINE_NO_LIMITS
        else -> D.LINE_NEVER
    }
    Line(Glyph.PROMPT, w[D.LINE_TITLE], w[said]) {
        if (state.setup != ClaudeSetup.State.BROKEN) Push(w[if (connected) W.BUTTON_DISCONNECT else W.BUTTON_CONNECT], says = "${w[if (connected) W.BUTTON_DISCONNECT else W.BUTTON_CONNECT]} ${w[D.LINE_TITLE]}") { broken = !ui.engine.connectLine(!connected, w) }
    }
}

/** A、B 和 C，中文用顿号。 */
fun Wording.list(items: List<String>): String = if (language == Language.ZH) items.joinToString("、") else if (items.size < 2) items.joinToString() else items.dropLast(1).joinToString(", ") + " and " + items.last()
