package app.yuanque.ui

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.yuanque.R
import app.yuanque.data.Guess
import app.yuanque.view.AccountDetail
import app.yuanque.view.AccountView
import app.yuanque.view.Board
import app.yuanque.view.EndpointView
import app.yuanque.view.LogView
import app.yuanque.view.Mood
import app.yuanque.view.Official
import app.yuanque.view.Range
import app.yuanque.view.Service
import app.yuanque.view.SettingsView
import app.yuanque.view.TodayView
import app.yuanque.view.UsageView
import app.yuanque.words.A
import app.yuanque.words.LocalWording
import app.yuanque.words.say
import app.yuliang.words.W
import kotlinx.coroutines.launch

/** 所有页面共用的版心：左右留 16，平板和横屏上不拉得太宽。 */
@Composable
fun Page(insets: PaddingValues, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Box(modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(insets), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = if (LocalFront.current > 0) 1000.dp else 600.dp).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 24.dp), content = content)
    }
    // 往上滚的时候，字不和状态栏的时间、三个导航按钮叠在一起。手势导航没有按钮，不用挡
    val bar = Modifier.fillMaxWidth().background(tones.page.copy(alpha = .94f))
    if (insets.calculateTopPadding() > 0.dp) Spacer(bar.align(Alignment.TopCenter).windowInsetsTopHeight(WindowInsets.statusBars))
    // 下面有标签栏的页面，标签栏已经把按钮那一块垫好了
    if (insets.calculateBottomPadding() > 0.dp) Spacer(bar.align(Alignment.BottomCenter).windowInsetsBottomHeight(WindowInsets.tappableElement))
}

// ---- 概览 ----

@Composable
fun OverviewPage(board: Board, insets: PaddingValues, onAccount: (String) -> Unit, onAdd: () -> Unit, onLeaveSample: () -> Unit, onBackground: (() -> Unit)? = null, onNoBackground: () -> Unit = {}, onRefresh: () -> Unit = {}, onOrder: () -> Unit = {}, newer: Newest? = null, onDesk: () -> Unit) = Page(insets) {
    Spacer(Modifier.height(14.dp))
    if (board.sample) SampleBar(onLeaveSample)
    val front = LocalFront.current
    if (front == 1) GridFront(board, onAccount, onAdd, onRefresh, onOrder, onDesk)
    else if (front == 2) StackFront(board, onAccount, onAdd, onRefresh, onOrder, onDesk)
    else {
        Box {
            // 标题让出右上角的按钮
            Hero(board.head.first, board.head.second, board.head.detail, aside = 48.dp)
            if (board.accounts.any { it.main != null || it.money != null }) Box(Modifier.align(Alignment.TopEnd).size(44.dp).clickNamed(say(A.DESK_OPEN), onDesk), Alignment.Center) { Glyph(R.drawable.g_desk, tones.text2, 22.dp) }
        }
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
        if (board.read.isNotEmpty() && !board.sample) Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.Center, Alignment.CenterVertically) {
            T(board.read, 13.sp, color = tones.text2)
            TextAct(say(W.BUTTON_REFRESH), onRefresh, size = 13.sp)
            if (board.accounts.size > 1) TextAct(say(A.ORDER), onOrder, size = 13.sp)
        }
    }
    if (newer != null) {
        Spacer(Modifier.height(if (front == 0) 4.dp else 10.dp))
        Card {
            T(say(A.NEWS_TITLE, "version" to newer.version), 16.sp, weight = 600)
            T(say(A.NEWS_MINE, "mine" to newer.mine), 14.sp, Modifier.padding(top = 4.dp), tones.text2)
            Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Act(say(A.NEWS_GET), newer.onGet, main = false); TextAct(say(A.NEWS_PASS), newer.onPass, size = 15.sp, color = tones.text2) }
        }
    }
    // 不急的事放在最下面，答应不答应都只问这一次
    if (onBackground != null) {
        Spacer(Modifier.height(12.dp))
        Card {
            T(say(A.NAP_TITLE), 16.sp, weight = 600)
            T(say(A.NAP_NOTE), 14.sp, Modifier.padding(top = 4.dp), tones.text2)
            Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Act(say(A.NAP_ALLOW), onBackground, main = false); TextAct(say(A.NAP_SKIP), onNoBackground, size = 15.sp, color = tones.text2) }
        }
    }
}

/** 有新版可以下载。只打开下载页，不在圆缺里装。 */
class Newest(val version: String, val mine: String, val onGet: () -> Unit, val onPass: () -> Unit)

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
        onClick = onClick, clickLabel = say(A.OPEN_ACCOUNT, "name" to a.title), below = Alignment.End,
    ) {
        if (a.money != null) Column(horizontalAlignment = Alignment.End) {
            T(a.money, 20.sp, Modifier.covered(a.veiled), if (a.faded) tones.text2 else tones.text, 600, maxLines = 1)
            if (a.moneyFate != null) T(a.moneyFate, 13.sp, color = if (a.moneyMood == Mood.OK) tones.text2 else a.moneyMood.color(), maxLines = 1)
        }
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
    a: AccountView, d: AccountDetail, insets: PaddingValues, onSpan: (Int) -> Unit, loading: Boolean,
    onWatch: (Boolean) -> Unit, onAlerts: (Boolean) -> Unit, onShown: (Boolean) -> Unit, onKey: () -> Unit, onRemove: () -> Unit, onFloor: (Int) -> Unit = {},
    /** 在看真的金额；没开“遮住余额”的是空的。 */
    peeking: Boolean = false, onPeek: () -> Unit = {},
) = Page(insets) {
    var floor by rememberSaveable { mutableStateOf(false) }
    // 关了这个账户的提醒，那条线也就用不上了
    val floors = d.floors.isNotEmpty() && d.alerts && d.alertsAllowed
    if (a.trouble != null) {
        NoticeCard(a.trouble, action = if (a.dead) ({ Act(say(if (a.login) A.LOGIN_AGAIN else A.CHANGE_KEY), onKey, Modifier.padding(top = 12.dp)) }) else null)
        Spacer(Modifier.height(12.dp))
    } else if (a.ending != null) {
        NoticeCard(a.ending) { Act(say(A.LOGIN_AGAIN), onKey, Modifier.padding(top = 12.dp)) }
        Spacer(Modifier.height(12.dp))
    }
    val q = a.main
    if (q != null) Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Gauge(q.left, q.mood, a.glyph, 92.dp, 6.dp, a.faded)
            Column(Modifier.padding(start = 22.dp)) {
                T(q.title, 15.sp, color = tones.text2)
                T(q.percent, 44.sp, color = if (a.faded) tones.text2 else tones.text, weight = 600, line = 1.12f, maxLines = 1)
                T(q.story.byClause(), 15.sp, color = if (q.mood == Mood.OK || a.faded) tones.text2 else q.mood.color(), weight = if (q.mood == Mood.OK || a.faded) 400 else 500)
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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T(a.money, 40.sp, Modifier.covered(a.veiled).weight(1f, false), if (a.faded) tones.text2 else tones.text, 600, line = 1.15f)
                    if (a.veiled || peeking) Eye(peeking, onPeek)
                }
                if (a.moneyStory.isNotEmpty()) T(a.moneyStory.byClause(), 15.sp, color = if (a.moneyMood == Mood.OK) tones.text2 else a.moneyMood.color(), weight = if (a.moneyMood == Mood.OK) 400 else 500)
            }
        }
    }
    a.today?.let { Spacer(Modifier.height(12.dp)); TodayCard(it) }
    a.quotas.drop(1).forEach { w ->
        Spacer(Modifier.height(12.dp))
        Card {
            Sides(left = { T(w.title, 15.sp, color = tones.text2) }) { T(w.fate, 13.sp, color = if (w.mood == Mood.OK || a.faded) tones.text2 else w.mood.color()) }
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                T(w.percent, 24.sp, color = if (a.faded) tones.text2 else tones.text, weight = 600, maxLines = 1)
                Level(w.left ?: 0, if (a.faded) tones.text3 else w.mood.color(), Modifier.padding(start = 16.dp))
            }
        }
    }
    // 刚加的账户还没有走势，整块先不放；换到更长的一段才说明为什么是空的
    if (d.trend != null || d.span > 0) {
        Spacer(Modifier.height(12.dp))
        Card {
            T(d.trendTitle, 15.sp, weight = 600)
            Spacer(Modifier.height(12.dp))
            if (d.trend != null) Curve(listOf(d.trend), d.marks, 92.dp, d.spoken)
            else Box(Modifier.fillMaxWidth().heightIn(min = 110.dp), Alignment.Center) { if (!loading) T(say(A.TREND_EARLY), 14.sp, color = tones.text2, align = TextAlign.Center) }
            Segments(d.spans, d.span, Modifier.padding(top = 14.dp), onSpan)
        }
    }
    Spacer(Modifier.height(12.dp))
    Group(listOfNotNull(
        d.spent?.let { { Entry(say(A.MONEY_SPENT), end = { T(it, 15.sp, color = tones.text2) }) } },
        a.plan?.let { { Entry(say(A.PLAN), end = { T(it, 15.sp, color = tones.text2) }) } },
        { Entry(say(A.DATA_FROM), end = { T(a.from, 15.sp, color = tones.text2) }) },
        d.host?.let { { Entry(say(if (a.token || a.login) A.TOKEN_GOES else A.KEY_GOES), end = { T(it, 15.sp, color = tones.text2) }) } },
        if (a.quotas.isEmpty() && a.money == null) null else ({ SwitchEntry(say(if (a.quotas.isEmpty()) A.ACCOUNT_ALERT_MONEY else A.ACCOUNT_ALERT), d.alerts && d.alertsAllowed, onAlerts, if (d.alertsAllowed) null else say(A.ACCOUNT_ALERT_OFF), d.alertsAllowed) }),
        if (!floors) null else ({ Entry(say(A.FLOOR), onClick = { floor = true }, end = { T(d.floors[d.floor], 15.sp, color = tones.accent, weight = 600) }) }),
        { SwitchEntry(say(W.ACCOUNT_SHOW_IN_OVERVIEW), d.shown, onShown) },
        d.until?.let { { Entry(say(A.LOGIN_UNTIL), end = { T(it, 15.sp, color = tones.text2) }) } },
        if (a.keyed && !a.dead && a.ending == null) ({ Entry(say(if (a.login) A.LOGIN_AGAIN else A.CHANGE_KEY), onClick = onKey, end = { Next() }) }) else null,
    ))
    if (floors) GroupNote(say(A.FLOOR_NOTE))
    if (a.keyed) TextAct(say(W.ACCOUNT_REMOVE), onRemove, Modifier.padding(top = 8.dp), 15.sp, tones.critical)
    if (floor) Choose(say(A.FLOOR), d.floors, d.floor, { floor = false }) { floor = false; onFloor(it) }
}

/** 今天的份额：大字是还能放开用多少，横条是今天这一份还剩多少。 */
@Composable
private fun TodayCard(t: TodayView) = Card {
    T(t.title, 15.sp, color = tones.text2)
    Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        T(t.value, 24.sp, color = if (t.mood == Mood.OK) tones.text else t.mood.color(), weight = 600, maxLines = 1)
        if (t.left != null) Level(t.left, t.mood.color(), Modifier.padding(start = 16.dp))
    }
    T(t.story, 14.sp, Modifier.padding(top = 4.dp), tones.text2)
}

// ---- 用量 ----

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UsagePage(u: UsageView, insets: PaddingValues, onExport: () -> Unit, veiled: Boolean = false, peeking: Boolean = false, onPeek: () -> Unit = {}, onRange: (Range) -> Unit) = Page(insets) {
    PageTitle(say(W.PAGE_USAGE))
    Segments(Range.entries.map { say(it.title) }, u.range.ordinal) { onRange(Range.entries[it]) }
    Spacer(Modifier.height(14.dp))
    // 没连电脑就没有 token 数。有花费或者走势可看时，不用空卡片占地方
    if (u.total != null || u.spent.isEmpty() && u.trends.isEmpty()) Card {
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
    if (u.spent.isNotEmpty()) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            GroupTitle(say(A.USAGE_SPENT), if (u.total != null) 18.dp else 4.dp)
            if (veiled) Eye(peeking, onPeek)
        }
        Group(u.spent.map { (name, amount) -> @Composable { Entry(name, end = { T(amount, 16.sp, Modifier.covered(veiled && !peeking), tones.text2) }) } })
        u.spentNote?.let { GroupNote(it) }
    }
    if (u.trends.isNotEmpty()) {
        if (u.total != null || u.spent.isNotEmpty()) Spacer(Modifier.height(12.dp))
        Card {
            T(u.trendTitle, 15.sp, weight = 600)
            Spacer(Modifier.height(12.dp))
            Curve(u.trends, u.marks, 84.dp, u.trendSpoken)
            if (u.trends.size > 1 && (u.total == null || u.trends.any { it.name !in u.names }))
                FlowRow(Modifier.padding(top = 12.dp), Arrangement.spacedBy(18.dp), Arrangement.spacedBy(4.dp)) { u.trends.forEach { KeyDot(tones.series[it.color % tones.series.size], it.name) } }
        }
    }
    if (u.metered) Spacer(Modifier.height(12.dp))
    if (u.metered) Group(listOfNotNull(
        { Entry(say(W.USAGE_RAN_OUT), u.ranOutNote, end = { T(u.ranOut, 16.sp, color = tones.text2) }) },
        u.busiest?.let { { Entry(say(W.USAGE_BUSIEST), u.busiestNote, end = { T(it, 16.sp, color = tones.text2) }) } },
    ))
    if (u.total != null) GroupNote(say(A.USAGE_FROM))
    if (u.exports) {
        Spacer(Modifier.height(12.dp))
        Group(listOf({ Entry(say(A.EXPORT), say(A.EXPORT_NOTE), onClick = onExport, end = { Next() }) }))
    }
}

// ---- 添加账户 ----

@Composable
fun AddPage(services: List<Service>, official: List<Official>, insets: PaddingValues, onKey: (String) -> Unit, onOfficial: (String) -> Unit, onPaste: (String) -> Unit) = Page(insets) { ServiceList(services, official, onKey, onOfficial, onPaste) }

/** 手机能直接查的分成几组，常用的在前，一组太多就先收起来；只能去官方用量页看的两家在最下面。搜名字时不分组。 */
@Composable
private fun ServiceList(services: List<Service>, official: List<Official>, onKey: (String) -> Unit, onOfficial: (String) -> Unit, onPaste: (String) -> Unit) {
    var words by rememberSaveable { mutableStateOf("") }
    var open by rememberSaveable { mutableStateOf("") }
    @Composable fun Row(s: Service) = Entry(s.name, s.note, lead = Lead(s.glyph), onClick = { onKey(s.id) }) { if (s.added > 0) Added() else Next() }
    @Composable fun Row(o: Official) = Entry(o.name, say(A.OFFICIAL_ENTRY), lead = Lead(o.glyph), onClick = { onOfficial(o.id) }) { Next() }
    Field(null, words, { words = it }, say(A.SEARCH), lead = R.drawable.g_search)
    if (words.isNotBlank()) {
        val found = services.filter { it.matches(words) }
        val other = official.filter { it.matches(words) }
        Spacer(Modifier.height(14.dp))
        if (found.isEmpty() && other.isEmpty()) Card { T(say(A.SEARCH_NONE, "words" to words.trim()), 16.sp, weight = 600); T(say(A.SEARCH_NONE_NOTE), 14.sp, Modifier.padding(top = 4.dp), tones.text2) }
        else Group(found.map { s -> @Composable { Row(s) } } + other.map { o -> @Composable { Row(o) } })
        return
    }
    PasteKey(services, onKey, onPaste)
    services.groupBy { it.group }.forEach { (title, some) ->
        // 只多出一家就不收了，收起来的那一行也占一行
        val few = if (title in open || some.size <= FEW + 1) some else some.take(FEW)
        GroupTitle(title)
        Group(few.map { s -> @Composable { Row(s) } } + if (few.size == some.size) emptyList() else listOf<@Composable () -> Unit>({ Entry(say(A.AISLE_MORE, "n" to some.size - few.size), lead = { Glyph(R.drawable.g_plus, tones.accent, 18.dp) }, onClick = { open += title }) }))
    }
    GroupNote(say(A.ADD_DIRECT_NOTE))
    GroupTitle(say(A.AISLE_OFFICIAL), 22.dp)
    Group(official.map { o -> @Composable { Row(o) } })
}

/**
 * 先复制了 Key 的，点一下就认出是哪家，直接到填 Key 那一页。认不准的让用户选，一概不拿去试。
 * [onPaste] 把 Key 交给下一页，只放在内存里。
 */
@Composable
private fun PasteKey(services: List<Service>, onKey: (String) -> Unit, onPaste: (String) -> Unit) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val say = LocalWording.current
    var told by remember { mutableStateOf<String?>(null) }
    var some by remember { mutableStateOf<List<Service>>(emptyList()) }
    fun look(text: String) {
        val guess = Guess.of(text)
        val like = guess?.some.orEmpty().mapNotNull { p -> services.firstOrNull { it.id == p.name } }
        told = when { guess == null -> say[A.KEY_PASTE_EMPTY]; guess.other != null -> say[A.GUESS_OTHER, "name" to guess.other]; like.isEmpty() -> say[A.GUESS_NONE]; else -> null }
        if (guess == null || guess.other != null) return
        onPaste(guess.key)
        if (guess.sure && like.isNotEmpty()) onKey(like.first().id) else some = like
    }
    Spacer(Modifier.height(12.dp))
    Group(listOf { Entry(say(A.GUESS_PASTE), told ?: say(A.GUESS_NOTE), lead = { Glyph(R.drawable.g_key, tones.accent, 20.dp) }, onClick = { scope.launch { look(clipboard.text()) } }) })
    if (some.isNotEmpty()) Choose(say(A.GUESS_WHICH), some.map { it.name } + say(A.GUESS_REST), -1, { some = emptyList(); onPaste("") }) { i -> val picked = some.getOrNull(i); some = emptyList(); if (picked != null) onKey(picked.id) else told = say[A.GUESS_NONE] }
}

/** 一组先列几家。 */
private const val FEW = 4

@Composable
private fun Added() = Glyph(R.drawable.g_check, tones.accent, 17.dp)

/** 手机没有官方办法查的服务：说清为什么，去官方用量页看。从电脑直传默认关着，打开了才说怎么连。 */
@Composable
fun OfficialPage(o: Official, ends: List<EndpointView>, insets: PaddingValues, onOpen: (String) -> Unit, onScan: () -> Unit, onEnd: (String) -> Unit) = Page(insets) {
    var direct by rememberSaveable { mutableStateOf(false) }
    T(o.why, 16.sp, Modifier.padding(start = 4.dp, end = 4.dp, bottom = 20.dp), tones.text2, line = 1.5f)
    Act(say(A.OFFICIAL_OPEN), { onOpen(o.page) }, wide = true)
    Spacer(Modifier.height(28.dp))
    if (ends.isNotEmpty()) Group(ends.map { e -> @Composable { Entry(say(A.DIRECT), say(A.DIRECT_ON, "computer" to e.name), lead = Lead(R.drawable.g_laptop), onClick = { onEnd(e.id) }) { Next() } } })
    else Group(listOf { SwitchEntry(say(A.DIRECT), direct, { direct = it }, say(A.DIRECT_NOTE), lead = Lead(R.drawable.g_laptop)) })
    // 打开之前就写清楚。自己的后端走的是 https，不用提醒
    if (ends.isEmpty() || ends.any { !it.server }) GroupNote(say(A.DIRECT_WARN))
    if (direct && ends.isEmpty()) {
        Spacer(Modifier.height(18.dp))
        Steps()
        Spacer(Modifier.height(20.dp))
        Act(say(A.SCAN), onScan, main = false, wide = true, glyph = R.drawable.g_qr)
    }
}

// ---- 设置 ----

@Composable
fun SettingsPage(
    s: SettingsView, insets: PaddingValues,
    onAlerts: () -> Unit, onWorkdays: (Boolean) -> Unit, onDesk: () -> Unit, onDream: () -> Unit, onUnblock: () -> Unit, onBackground: () -> Unit, onLook: () -> Unit, onWallpaper: (Boolean) -> Unit, onFace: () -> Unit, onLanguage: () -> Unit,
    onEndpoint: (String) -> Unit, onPair: () -> Unit, onLog: () -> Unit, onAbout: () -> Unit,
    onLock: (Boolean) -> Unit, onSecure: () -> Unit, onVeil: (Boolean) -> Unit, onBackup: () -> Unit, onRestore: () -> Unit, onNews: (Boolean) -> Unit,
) = Page(insets) {
    T(say(W.PAGE_SETTINGS), 32.sp, Modifier.padding(start = 4.dp, top = 12.dp).semantics { heading() }, weight = 500)
    GroupTitle(say(W.SETTINGS_ALERTS))
    Group(listOfNotNull(
        if (s.blocked) ({ Entry(say(A.BLOCKED_TITLE), say(A.BLOCKED_NOTE), lead = { Glyph(R.drawable.g_warn, tones.caution, 21.dp) }, onClick = onUnblock) { Next() } }) else null,
        if (s.napping) ({ Entry(say(A.NAP_TITLE), say(A.NAP_ENTRY), lead = Lead(R.drawable.g_cloud), onClick = onBackground) { Next() } }) else null,
        { Entry(say(A.ALERTS_ENTRY), s.rules.brief, lead = Lead(R.drawable.g_bell), onClick = onAlerts) { Next() } },
        { SwitchEntry(say(A.WORKDAYS), s.workdays, onWorkdays, say(A.WORKDAYS_NOTE), lead = Lead(R.drawable.g_chart)) },
    ))
    GroupTitle(say(A.SETTINGS_LOOK))
    Group(listOfNotNull(
        { Entry(say(W.SETTINGS_THEME), say(s.look.title), lead = Lead(R.drawable.g_theme), onClick = onLook) },
        // 安卓 12 才有跟着壁纸走的配色
        if (Build.VERSION.SDK_INT >= 31) ({ SwitchEntry(say(A.SETTINGS_WALLPAPER), s.wallpaper, onWallpaper, lead = Lead(R.drawable.g_moon)) }) else null,
        { Entry(say(A.SETTINGS_FACE), say(s.face.title), lead = Lead(R.drawable.g_widget), onClick = onFace) },
        { Entry(say(W.SETTINGS_LANGUAGE), say(s.language.title), lead = Lead(R.drawable.g_globe), onClick = onLanguage) },
    ))
    GroupTitle(say(A.DESK))
    Group(listOf(
        { Entry(say(A.DESK_OPEN), say(A.DESK_NOTE), lead = Lead(R.drawable.g_desk), onClick = onDesk) { Next() } },
        { Entry(say(A.DESK_DREAM), say(A.DESK_DREAM_NOTE), lead = Lead(R.drawable.g_bolt), onClick = onDream) { Next() } },
    ))
    GroupTitle(say(A.PRIVACY))
    Group(listOf(
        // 手机自己没设锁屏密码，就没有东西可验
        if (s.secure) ({ SwitchEntry(say(A.LOCK), s.lock, onLock, say(A.LOCK_NOTE), lead = Lead(R.drawable.g_lock)) })
        else ({ Entry(say(A.LOCK), say(if (s.lock) A.LOCK_GONE else A.LOCK_NONE), lead = Lead(R.drawable.g_lock), onClick = onSecure) { Next() } }),
        { SwitchEntry(say(A.VEIL), s.veil, onVeil, say(A.VEIL_NOTE), lead = Lead(R.drawable.g_veil)) },
        { Entry(say(A.LOG), say(A.LOG_ENTRY), lead = Lead(R.drawable.g_globe), onClick = onLog) { Next() } },
    ))
    GroupTitle(say(A.MOVE))
    Group(listOf(
        { Entry(say(A.BACKUP), say(A.BACKUP_NOTE), lead = Lead(R.drawable.g_box), onClick = onBackup) { Next() } },
        { Entry(say(A.RESTORE), say(A.RESTORE_NOTE), lead = Lead(R.drawable.g_unbox), onClick = onRestore) { Next() } },
    ))
    if (s.endpoints.isNotEmpty()) GroupTitle(say(A.SETTINGS_CONNECTIONS))
    if (s.endpoints.isNotEmpty()) Group(
        s.endpoints.map { e -> @Composable { Entry(e.name, e.problem ?: e.note, lead = Lead(if (e.server) R.drawable.g_cloud else R.drawable.g_laptop), onClick = { onEndpoint(e.id) }) { Next() } } } +
            @Composable { Entry(say(A.ADD_COMPUTER_MORE), say(A.ADD_COMPUTER_NOTE), lead = Lead(R.drawable.g_qr), onClick = onPair) { Next() } },
    )
    GroupTitle(say(W.SETTINGS_ABOUT))
    Group(listOf<@Composable () -> Unit>({ SwitchEntry(say(A.NEWS), s.news, onNews, say(A.NEWS_NOTE), lead = Lead(R.drawable.g_refresh)) }, { Entry(say(W.APP_NAME), say(A.ABOUT_LINE, "version" to s.version), lead = { Logo(34.dp) }, onClick = onAbout, clickLabel = say(W.SETTINGS_SOURCE)) { Next() } }))
}

/** 什么时候提醒、提醒哪几种、夜里几点到几点不响。 */
@Composable
fun AlertsPage(s: SettingsView, insets: PaddingValues, deeds: Deeds) = Page(insets) {
    var choosing by rememberSaveable { mutableStateOf<String?>(null) }
    val r = s.rules
    @Composable fun Value(text: String) = T(text, 15.sp, color = tones.accent, weight = 600)
    Group(listOfNotNull(
        { SwitchEntry(say(W.SETTINGS_ALERTS_SOON), s.alerts, deeds::alerts, say(W.SETTINGS_ALERTS_SOON_NOTE)) },
        if (s.alerts) ({ Entry(say(A.LINE), say(A.LINE_NOTE), onClick = { choosing = "line" }) { Value(r.lines[r.line]) } }) else null,
        { SwitchEntry(say(W.SETTINGS_ALERTS_BACK), s.back, deeds::back, say(W.SETTINGS_ALERTS_BACK_NOTE)) },
        { SwitchEntry(say(A.ALERT_TODAY), r.today, deeds::today, say(A.ALERT_TODAY_NOTE)) },
        { SwitchEntry(say(A.ALERT_SPARE), r.spare, deeds::spare, say(A.ALERT_SPARE_NOTE)) },
        { SwitchEntry(say(A.ALERT_MONEY), r.money, deeds::money, say(A.ALERT_MONEY_NOTE)) },
    ))
    Spacer(Modifier.height(20.dp))
    Group(listOfNotNull(
        { SwitchEntry(say(A.QUIET), r.quiet, deeds::quiet, say(A.QUIET_HOURS_NOTE)) },
        if (r.quiet) ({ Entry(say(A.QUIET_FROM), onClick = { choosing = "from" }) { Value(r.froms[r.from]) } }) else null,
        if (r.quiet) ({ Entry(say(A.QUIET_TO), onClick = { choosing = "to" }) { Value(r.tos[r.to]) } }) else null,
    ))
    GroupNote(say(A.ALERTS_EACH))
    val no = { choosing = null }
    when (choosing) {
        "line" -> Choose(say(A.LINE), r.lines, r.line, no) { no(); deeds.line(it) }
        "from" -> Choose(say(A.QUIET_FROM), r.froms, r.from, no) { no(); deeds.quietFrom(it) }
        "to" -> Choose(say(A.QUIET_TO), r.tos, r.to, no) { no(); deeds.quietTo(it) }
    }
}

/** 联网记录：连过谁、几次、最近一次是什么时候，下面是最近的几十次。 */
@Composable
fun LogPage(l: LogView, insets: PaddingValues, onClear: () -> Unit) = Page(insets) {
    T(say(A.LOG_NOTE), 15.sp, Modifier.padding(start = 4.dp, end = 4.dp, bottom = 18.dp), tones.text2, line = 1.5f)
    if (l.hosts.isEmpty()) { Card { T(say(A.LOG_EMPTY), 16.sp, weight = 600); T(say(A.LOG_EMPTY_NOTE), 14.sp, Modifier.padding(top = 4.dp), tones.text2) }; return@Page }
    GroupTitle(l.title, 0.dp)
    Group(l.hosts.map { h -> @Composable { Entry(h.host, listOf(h.name, h.note).filter { it.isNotEmpty() }.joinToString(" · ")) } })
    GroupTitle(say(A.LOG_RECENT))
    Card {
        l.recent.forEachIndexed { i, r ->
            if (i > 0) Spacer(Modifier.height(9.dp))
            Row {
                T(r.time, 13.sp, Modifier.widthIn(min = 44.dp).alignByBaseline(), tones.text2)
                T(r.host, 13.sp, Modifier.weight(1f).padding(horizontal = 10.dp).alignByBaseline())
                T(r.result, 13.sp, Modifier.alignByBaseline(), color = if (r.fine) tones.text2 else tones.caution)
            }
        }
    }
    TextAct(say(A.LOG_CLEAR), onClear, Modifier.padding(top = 8.dp), 15.sp, tones.critical)
}

// ---- 第一次打开 ----

@Composable
fun FirstPage(services: List<Service>, official: List<Official>, insets: PaddingValues, onKey: (String) -> Unit, onOfficial: (String) -> Unit, onPaste: (String) -> Unit, onRestore: () -> Unit, onSample: () -> Unit) = Page(insets) {
    Spacer(Modifier.height(28.dp))
    // 换手机来的放在最上面，不用翻过一整张服务列表去找
    Row(Modifier.fillMaxWidth().padding(start = 4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Logo(56.dp, dark = !tones.dark)
        Box(Modifier.weight(1f), Alignment.CenterEnd) { TextAct(say(A.RESTORE), onRestore, size = 15.sp) }
    }
    Spacer(Modifier.height(20.dp))
    Hero(say(A.FIRST_TITLE_A), say(A.FIRST_TITLE_B), say(A.FIRST_DETAIL))
    ServiceList(services, official, onKey, onOfficial, onPaste)
    Column(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) { TextAct(say(W.BUTTON_TRY_SAMPLE), onSample, color = tones.text2) }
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
