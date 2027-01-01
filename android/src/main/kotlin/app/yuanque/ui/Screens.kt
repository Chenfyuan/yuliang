package app.yuanque.ui

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.yuanque.R
import app.yuanque.view.AccountDetail
import app.yuanque.view.AccountView
import app.yuanque.view.Board
import app.yuanque.view.Mood
import app.yuanque.view.Range
import app.yuanque.view.Service
import app.yuanque.view.SettingsView
import app.yuanque.view.UsageView
import app.yuanque.words.A
import app.yuanque.words.say
import app.yuliang.words.W

/** 所有页面共用的版心：左右留 16，平板和横屏上不拉得太宽。 */
@Composable
fun Page(insets: PaddingValues, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(insets), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 600.dp).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 24.dp), content = content)
    }

// ---- 概览 ----

@Composable
fun OverviewPage(board: Board, insets: PaddingValues, onAccount: (String) -> Unit, onAdd: () -> Unit, onLeaveSample: () -> Unit) = Page(insets) {
    Spacer(Modifier.height(14.dp))
    if (board.sample) SampleBar(onLeaveSample)
    Hero(board.head.first, board.head.second, board.head.detail)
    if (board.notice != null) { NoticeCard(board.notice); Spacer(Modifier.height(12.dp)) }
    if (board.lanes.isNotEmpty()) {
        Card {
            Ahead(board.lanes, board.ticks)
            if (board.more != null) T(board.more, 13.sp, Modifier.padding(top = 8.dp), tones.text2)
        }
        Spacer(Modifier.height(12.dp))
    }
    Group(
        board.accounts.map { a -> @Composable { AccountRow(a) { onAccount(a.id) } } } +
            @Composable { Entry(say(W.PAGE_ADD_ACCOUNT), lead = { Glyph(R.drawable.g_plus, tones.accent, 20.dp) }, onClick = onAdd) },
    )
}

@Composable
private fun SampleBar(onLeave: () -> Unit) = Row(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    T(say(W.SAMPLE_TITLE), 14.sp, Modifier.weight(1f), tones.caution, 600)
    TextAct(say(W.BUTTON_LEAVE_SAMPLE), onLeave, size = 14.sp)
}

@Composable
fun AccountRow(a: AccountView, onClick: () -> Unit) {
    val q = a.main
    Entry(
        a.title, a.note, a.faded,
        lead = { Gauge(q?.left, q?.mood ?: Mood.OK, a.glyph, faded = a.faded) },
        onClick = onClick, clickLabel = say(A.OPEN_ACCOUNT, "name" to a.title),
    ) {
        if (a.money != null) T(a.money, 20.sp, color = if (a.faded) tones.text2 else tones.text, weight = 600, maxLines = 1)
        else if (q != null) Column(horizontalAlignment = Alignment.End) {
            val calm = q.mood == Mood.OK || a.faded
            T(q.percent, 22.sp, color = if (a.faded) tones.text2 else tones.text, weight = 600, line = 1.2f, maxLines = 1)
            T(if (a.faded) q.resets else q.fate, 13.sp, color = if (calm) tones.text2 else q.mood.color(), maxLines = 1)
        }
    }
}

// ---- 账户 ----

@Composable
fun AccountPage(
    a: AccountView, d: AccountDetail, insets: PaddingValues,
    onWatch: (Boolean) -> Unit, onAlerts: (Boolean) -> Unit, onShown: (Boolean) -> Unit, onKey: () -> Unit, onRemove: () -> Unit,
) = Page(insets) {
    if (a.trouble != null) { NoticeCard(a.trouble); Spacer(Modifier.height(12.dp)) }
    val q = a.main
    if (q != null) Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Gauge(q.left, q.mood, a.glyph, 92.dp, 6.dp, a.faded)
            Column(Modifier.padding(start = 22.dp)) {
                T(q.title, 15.sp, color = tones.text2)
                T(q.percent, 44.sp, color = if (a.faded) tones.text2 else tones.text, weight = 600, line = 1.12f, maxLines = 1)
                T(q.story, 15.sp, color = if (q.mood == Mood.OK || a.faded) tones.text2 else q.mood.color(), weight = if (q.mood == Mood.OK || a.faded) 400 else 500)
            }
        }
        if (d.watch != null) {
            Spacer(Modifier.height(16.dp))
            Act(say(if (d.watch.on) A.WATCH_STOP else A.WATCH_START), { onWatch(!d.watch.on) }, main = !d.watch.on, wide = true, glyph = R.drawable.g_bell)
            T(d.watch.note, 13.sp, Modifier.fillMaxWidth().padding(top = 9.dp), tones.text2, align = TextAlign.Center)
        }
    }
    if (a.money != null) Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Gauge(null, Mood.OK, a.glyph, 92.dp, 6.dp, a.faded)
            Column(Modifier.padding(start = 22.dp)) {
                T(say(A.SERVICE_BALANCE), 15.sp, color = tones.text2)
                T(a.money, 40.sp, weight = 600, line = 1.15f)
            }
        }
    }
    a.quotas.drop(1).forEach { w ->
        Spacer(Modifier.height(12.dp))
        Card {
            Row(verticalAlignment = Alignment.Bottom) {
                T(w.title, 15.sp, Modifier.weight(1f), tones.text2)
                T(w.fate, 13.sp, color = if (w.mood == Mood.OK || a.faded) tones.text2 else w.mood.color())
            }
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                T(w.percent, 24.sp, color = if (a.faded) tones.text2 else tones.text, weight = 600, maxLines = 1)
                Level(w.left ?: 0, if (a.faded) tones.text3 else w.mood.color(), Modifier.padding(start = 16.dp))
            }
        }
    }
    if (d.trend != null) {
        Spacer(Modifier.height(12.dp))
        Card {
            T(d.trendTitle, 15.sp, weight = 600)
            Spacer(Modifier.height(12.dp))
            Curve(listOf(d.trend), d.marks, 92.dp, d.spoken)
        }
    }
    Spacer(Modifier.height(12.dp))
    Group(listOfNotNull(
        a.plan?.let { { Entry(say(A.PLAN), end = { T(it, 15.sp, color = tones.text2) }) } },
        { Entry(say(A.DATA_FROM), end = { T(a.from, 15.sp, Modifier.widthIn(max = 220.dp), tones.text2, align = TextAlign.End) }) },
        if (a.quotas.isEmpty()) null else ({ SwitchEntry(say(A.ACCOUNT_ALERT), d.alerts && d.alertsAllowed, onAlerts, if (d.alertsAllowed) null else say(A.ACCOUNT_ALERT_OFF), d.alertsAllowed) }),
        { SwitchEntry(say(W.ACCOUNT_SHOW_IN_OVERVIEW), d.shown, onShown) },
        if (a.keyed) ({ Entry(say(A.CHANGE_KEY), onClick = onKey, end = { Next() }) }) else null,
    ))
    if (a.keyed) TextAct(say(W.ACCOUNT_REMOVE), onRemove, Modifier.padding(top = 8.dp), 15.sp, tones.critical)
}

// ---- 用量 ----

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UsagePage(u: UsageView, insets: PaddingValues, onRange: (Range) -> Unit) = Page(insets) {
    PageTitle(say(W.PAGE_USAGE))
    Segments(Range.entries.map { say(it.title) }, u.range.ordinal) { onRange(Range.entries[it]) }
    Spacer(Modifier.height(14.dp))
    Card {
        if (u.total != null) {
            T(u.totalTitle, 14.sp, color = tones.text2)
            T(u.total, 28.sp, weight = 600, line = 1.25f)
            T(u.totalNote, 14.sp, color = tones.text2)
            if (u.bars.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Bars(u.bars, u.top, u.topText, 128.dp, u.barsSpoken)
            }
            if (u.names.size > 1) FlowRow(Modifier.padding(top = 12.dp), Arrangement.spacedBy(18.dp), Arrangement.spacedBy(4.dp)) { u.names.forEachIndexed { i, n -> KeyDot(tones.series[i % tones.series.size], n) } }
        } else {
            T(u.totalTitle, 16.sp, weight = 600)
            T(u.totalNote, 14.sp, Modifier.padding(top = 4.dp), tones.text2)
        }
    }
    if (u.trends.isNotEmpty()) {
        Spacer(Modifier.height(12.dp))
        Card {
            T(u.trendTitle, 15.sp, weight = 600)
            Spacer(Modifier.height(12.dp))
            Curve(u.trends, u.marks, 84.dp, u.trendSpoken)
            if (u.trends.size > 1 && (u.total == null || u.trends.any { it.name !in u.names }))
                FlowRow(Modifier.padding(top = 12.dp), Arrangement.spacedBy(18.dp), Arrangement.spacedBy(4.dp)) { u.trends.forEach { KeyDot(tones.series[it.color % tones.series.size], it.name) } }
        }
    }
    Spacer(Modifier.height(12.dp))
    Group(listOfNotNull(
        { Entry(say(W.USAGE_RAN_OUT), u.ranOutNote, end = { T(u.ranOut, 16.sp, color = tones.text2) }) },
        u.busiest?.let { { Entry(say(W.USAGE_BUSIEST), u.busiestNote, end = { T(it, 16.sp, color = tones.text2) }) } },
    ))
    if (u.total != null) GroupNote(say(A.USAGE_FROM))
}

// ---- 添加账户 ----

@Composable
fun AddPage(board: Board, services: List<Service>, insets: PaddingValues, onAccount: (String) -> Unit, onPair: () -> Unit, onKey: (String) -> Unit) = Page(insets) {
    val synced = board.all.filter { !it.keyed }
    GroupTitle(say(A.ADD_SYNCED), 4.dp)
    Group(
        synced.map { a -> @Composable { Entry(a.title, a.origin, lead = Lead(a.glyph), onClick = { onAccount(a.id) }) { Added() } } } +
            @Composable { Entry(say(if (synced.isEmpty()) A.ADD_COMPUTER else A.ADD_COMPUTER_MORE), say(A.ADD_COMPUTER_NOTE), lead = Lead(R.drawable.g_qr), onClick = onPair) { Next() } },
    )
    GroupNote(say(A.ADD_SYNCED_NOTE))
    GroupTitle(say(A.ADD_KEYS))
    Group(services.map { s ->
        @Composable {
            Entry(s.name, s.note, lead = Lead(s.glyph)) {
                Act(say(if (s.added > 0) W.BUTTON_ADD_ANOTHER else W.BUTTON_ADD_KEY), { onKey(s.id) }, main = false)
            }
        }
    })
    GroupNote(say(W.ACCOUNT_KEY_STORED))
}

@Composable
private fun Added() = Row(verticalAlignment = Alignment.CenterVertically) {
    Glyph(R.drawable.g_check, tones.accent, 15.dp)
    T(say(W.STATE_ADDED), 14.sp, Modifier.padding(start = 6.dp), tones.text2)
}

// ---- 设置 ----

@Composable
fun SettingsPage(
    s: SettingsView, insets: PaddingValues,
    onAlerts: (Boolean) -> Unit, onBack: (Boolean) -> Unit, onUnblock: () -> Unit, onLook: () -> Unit, onWallpaper: (Boolean) -> Unit, onFace: () -> Unit, onLanguage: () -> Unit,
    onEndpoint: (String) -> Unit, onPair: () -> Unit, onAbout: () -> Unit,
) = Page(insets) {
    T(say(W.PAGE_SETTINGS), 32.sp, Modifier.padding(start = 4.dp, top = 12.dp).semantics { heading() }, weight = 500)
    GroupTitle(say(W.SETTINGS_ALERTS))
    Group(listOfNotNull(
        if (s.blocked) ({ Entry(say(A.BLOCKED_TITLE), say(A.BLOCKED_NOTE), lead = { Glyph(R.drawable.g_warn, tones.caution, 21.dp) }, onClick = onUnblock) { Next() } }) else null,
        { SwitchEntry(say(W.SETTINGS_ALERTS_SOON), s.alerts, onAlerts, say(W.SETTINGS_ALERTS_SOON_NOTE), lead = Lead(R.drawable.g_bell)) },
        { SwitchEntry(say(W.SETTINGS_ALERTS_BACK), s.back, onBack, say(W.SETTINGS_ALERTS_BACK_NOTE), lead = Lead(R.drawable.g_refresh)) },
    ))
    GroupTitle(say(A.SETTINGS_LOOK))
    Group(listOfNotNull(
        { Entry(say(W.SETTINGS_THEME), say(s.look.title), lead = Lead(R.drawable.g_theme), onClick = onLook) },
        // 安卓 12 才有跟着壁纸走的配色
        if (Build.VERSION.SDK_INT >= 31) ({ SwitchEntry(say(A.SETTINGS_WALLPAPER), s.wallpaper, onWallpaper, lead = Lead(R.drawable.g_moon)) }) else null,
        { Entry(say(A.SETTINGS_FACE), say(s.face.title), lead = Lead(R.drawable.g_widget), onClick = onFace) },
        { Entry(say(W.SETTINGS_LANGUAGE), say(s.language.title), lead = Lead(R.drawable.g_globe), onClick = onLanguage) },
    ))
    GroupTitle(say(A.SETTINGS_CONNECTIONS))
    Group(
        s.endpoints.map { e -> @Composable { Entry(e.name, e.problem ?: e.note, lead = Lead(if (e.server) R.drawable.g_cloud else R.drawable.g_laptop), onClick = { onEndpoint(e.id) }) { Next() } } } +
            @Composable { Entry(say(if (s.endpoints.isEmpty()) A.ADD_COMPUTER else A.ADD_COMPUTER_MORE), say(A.ADD_COMPUTER_NOTE), lead = Lead(R.drawable.g_qr), onClick = onPair) { Next() } },
    )
    GroupTitle(say(W.SETTINGS_ABOUT))
    Group(listOf { Entry(say(W.APP_NAME), say(A.ABOUT_LINE, "version" to s.version), lead = { Logo(34.dp) }, onClick = onAbout, clickLabel = say(W.SETTINGS_SOURCE)) { Next() } })
}

// ---- 第一次打开 ----

@Composable
fun FirstPage(insets: PaddingValues, onScan: () -> Unit, onKeys: () -> Unit, onSample: () -> Unit) = Page(insets) {
    Spacer(Modifier.height(36.dp))
    Box(Modifier.padding(horizontal = 4.dp)) { Logo(72.dp, dark = !tones.dark) }
    Spacer(Modifier.height(26.dp))
    Hero(say(A.FIRST_TITLE_A), say(A.FIRST_TITLE_B), say(A.FIRST_DETAIL))
    Spacer(Modifier.height(4.dp))
    Steps()
    Spacer(Modifier.height(32.dp))
    Act(say(A.SCAN), onScan, wide = true, glyph = R.drawable.g_qr)
    Spacer(Modifier.height(10.dp))
    Act(say(A.FIRST_KEYS), onKeys, main = false, wide = true)
    Box(Modifier.fillMaxWidth().padding(top = 6.dp), Alignment.Center) { TextAct(say(W.BUTTON_TRY_SAMPLE), onSample) }
}

@Composable
fun Steps() = Group(
    listOf(A.STEP_1 to A.STEP_1_NOTE, A.STEP_2 to A.STEP_2_NOTE, A.STEP_3 to A.STEP_3_NOTE).mapIndexed { i, (a, b) ->
        @Composable {
            Entry(say(a), say(b), lead = {
                val t = tones
                Box(Modifier.size(34.dp).clipCircle(t.tonal), Alignment.Center) { T("${i + 1}", 16.sp, color = t.onTonal, weight = 600) }
            })
        }
    },
)
