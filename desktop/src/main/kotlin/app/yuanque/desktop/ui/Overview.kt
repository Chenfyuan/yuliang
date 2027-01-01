package app.yuanque.desktop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.yuanque.desktop.D
import app.yuliang.forecast.StretchKind
import app.yuliang.forecast.Tick
import app.yuliang.forecast.Timeline
import app.yuliang.words.W
import kotlin.time.Instant

@Composable
fun OverviewPage(ui: Ui, board: Board, now: Instant) {
    val w = words
    T(board.headline.title, 28.sp, weight = 600, line = 1.3f)
    T(board.headline.detail, 14.sp, look.text2, m = Modifier.padding(top = 4.dp))
    Spacer(Modifier.height(20.dp))
    if (ui.sample) Banner(w[W.SAMPLE_TITLE], w[W.SAMPLE_DETAIL], warn = false, m = Modifier.padding(bottom = 12.dp), button = w[W.BUTTON_LEAVE_SAMPLE]) { ui.showSample(false) }
    for (t in board.troubles) TroubleBanner(ui, t, Modifier.padding(bottom = 12.dp))
    if (board.timeline.lanes.isNotEmpty()) Card(Modifier.fillMaxWidth(), PaddingValues(16.dp, 14.dp, 20.dp, 12.dp)) { Ahead(board.timeline, now) }
    Spacer(Modifier.height(12.dp))
    BoxWithConstraints {
        val columns = if (maxWidth < 560.dp) 1 else 2
        val tiles: List<@Composable (Modifier) -> Unit> = board.tools.map { a -> @Composable { m: Modifier -> Tile(ui, a, m) } } +
            if (board.balances.isEmpty()) emptyList() else listOf(@Composable { m: Modifier -> Money(ui, board.balances, m) })
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (row in tiles.chunked(columns)) Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(12.dp)) {
                for (tile in row) tile(Modifier.weight(1f).fillMaxHeight())
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    if (board.shown.isEmpty()) Push(w[W.PAGE_ADD_ACCOUNT], main = true) { ui.go(Page.Add) }
}

@Composable
fun TroubleBanner(ui: Ui, t: TroubleView, m: Modifier = Modifier) = Banner(
    t.title, t.detail, m = m, button = when { !t.here -> null; t.fix != null -> buttonOf(t.fix); else -> words[W.TROUBLE_ASK_AGAIN] }, says = null,
) { ui.repair(t.fix, ui.engine.state.value.local(t.account)) }

@Composable
fun Gauge(a: AccountView, size: Dp, stroke: Dp = 2.6.dp) = Box(contentAlignment = Alignment.Center) {
    if (a.main != null || a.provider.metered) Ring(a.main?.left?.div(100)?.toFloat(), look.of(a.level), size, stroke)
    else Box(Modifier.size(size).border(1.2.dp, look.track, CircleShape))
    Icon(a.glyph, if (a.level == Level.OLD) look.text2 else look.text, size * .43f)
}

/** 一个账户的卡片：最先卡住你的额度放大，其余的一行一个。点一下看详情。 */
@Composable
private fun Tile(ui: Ui, a: AccountView, m: Modifier) = Card(m, says = a.title, onClick = { ui.go(Page.Of(a.account)) }) {
    val old = a.level == Level.OLD
    Row(verticalAlignment = Alignment.CenterVertically) {
        Gauge(a, 32.dp)
        Column(Modifier.padding(horizontal = 12.dp).weight(1f)) { T(a.title, weight = 600, lines = 1); if (a.updated.isNotEmpty()) T(a.updated, 12.sp, look.text2, lines = 1) }
        a.plan?.let { Tag(it) }
    }
    val q = a.main
    if (q == null) {
        T(a.note, 13.sp, look.text2, m = Modifier.padding(top = 12.dp))
        a.fix?.let { fix -> Spacer(Modifier.height(12.dp)); Push(buttonOf(fix), main = true) { ui.repair(fix, a.here) } }
        return@Card
    }
    Row(Modifier.padding(top = 10.dp).semantics(mergeDescendants = true) { contentDescription = q.spoken }, verticalAlignment = Alignment.Bottom) {
        T(q.leftText, 36.sp, if (old) look.text2 else look.text, 600, line = 1.15f, lines = 1)
        T(q.name, 14.sp, look.text2, m = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 4.dp).weight(1f), lines = 2)
        Hint(q, Modifier.padding(bottom = 5.dp))
    }
    Meter(q.left, look.of(q.level), 4.dp, Modifier.padding(top = 6.dp).fillMaxWidth())
    Spacer(Modifier.height(12.dp))
    for (o in a.others) Row(Modifier.padding(bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        T(o.label, 12.sp, look.text2, m = Modifier.widthIn(min = 44.dp).padding(end = 6.dp), lines = 1)
        T(o.leftText, 12.sp, weight = 600, m = Modifier.width(38.dp), lines = 1)
        Meter(o.left, look.of(o.level), 2.dp, Modifier.weight(1f))
        Hint(o, Modifier.padding(start = 12.dp))
    }
    if (a.others.isEmpty() && a.amount.isNotEmpty()) T(a.amount, 12.sp, look.text2, lines = 1)
}

/** 快用完时说几点用完，不然说几点重置。 */
@Composable
fun Hint(q: QuotaView, m: Modifier = Modifier, full: Boolean = false) {
    val warn = q.level == Level.LOW || q.level == Level.OUT
    T(if (full) q.detail else q.hint, if (full) 13.sp else 12.sp, if (warn) look.of(q.level) else look.text2, if (warn) 600 else 400, m, lines = if (full) 3 else 1)
}

/** 余额合成一张。 */
@Composable
private fun Money(ui: Ui, all: List<AccountView>, m: Modifier) = Card(m, PaddingValues(0.dp)) {
    all.forEachIndexed { i, a ->
        if (i > 0) Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(1.dp).background(look.divider))
        Row(Modifier.weight(1f).fillMaxWidth().clickable { ui.go(Page.Of(a.account)) }.padding(16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Gauge(a, 32.dp)
            Column(Modifier.padding(horizontal = 12.dp).weight(1f)) {
                T(a.title, weight = 600, lines = 1)
                T(if (a.hasData) moneyNote(a) else a.note, 12.sp, look.text2, lines = 2)
            }
            if (a.hasData) T(a.money, 20.sp, if (a.level == Level.OLD) look.text2 else look.text, 600, lines = 1)
            else a.fix?.let { fix -> Push(buttonOf(fix)) { ui.repair(fix, a.here) } }
        }
    }
}

@Composable
fun moneyNote(a: AccountView): String = words.let { it[D.ACCOUNT_BALANCE, "updated" to it.inside(a.updated)] }

/** 接下来 6 小时：能用的画实线，用完到重置之间是虚线。 */
@Composable
fun Ahead(timeline: Timeline, now: Instant) {
    val look = look
    val w = words
    Row {
        Column(Modifier.widthIn(max = 190.dp).padding(end = 20.dp), Arrangement.spacedBy(6.dp)) {
            T(w[W.TIMELINE_TITLE], 12.sp, look.text2, m = Modifier.height(17.dp), lines = 1)
            for (lane in timeline.lanes) T(w.title(lane.owner), 12.sp, m = Modifier.height(18.dp).clearAndSetSemantics { contentDescription = w.lane(lane, now) }, lines = 1)
        }
        Column(Modifier.weight(1f)) {
            Axis(timeline.ticks.map { it to look.text3 }, first = w[W.TIMELINE_NOW], m = Modifier.height(18.dp))
            Canvas(Modifier.fillMaxWidth().padding(top = 4.dp).height((timeline.lanes.size * 24 - 2).dp)) {
                val d = 1.dp.toPx()
                for (t in timeline.ticks) (size.width * t.at.toFloat()).let { x -> drawLine(look.divider, Offset(x, 0f), Offset(x, size.height), d) }
                drawLine(look.text3, Offset(0f, 0f), Offset(0f, size.height), d)
                timeline.lanes.forEachIndexed { i, lane ->
                    val y = (i * 24 + 9) * d
                    for (s in lane.stretches) {
                        val (from, to) = s.from.toFloat() * size.width to s.to.toFloat() * size.width
                        if (s.kind == StretchKind.GONE) { if (to - from > 8 * d) drawLine(look.track, Offset(from + 3 * d, y), Offset(to - 3 * d, y), d, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2 * d, 3 * d))) }
                        else drawLine(if (s.kind == StretchKind.TIGHT) look.caution else look.accent, Offset(from + 1.5f * d, y), Offset((to - 1.5f * d).coerceAtLeast(from + 1.5f * d), y), 3 * d, StrokeCap.Round)
                    }
                }
            }
        }
    }
}

/** 横轴上的字，居中对着刻度，不超出两头，挤在一起的后一个不写。 */
@Composable
fun Axis(ticks: List<Pair<Tick, Color>>, m: Modifier = Modifier, first: String? = null, last: String? = null) {
    val w = words
    Layout({
        for ((t, color) in ticks) T(w.tick(t), 12.sp, color, lines = 1)
        if (first != null) T(first, 12.sp, look.text2, lines = 1)
        if (last != null) T(last, 12.sp, look.text2, lines = 1)
    }, m.fillMaxWidth()) { items, box ->
        val placed = items.map { it.measure(box.copy(minWidth = 0, minHeight = 0)) }
        layout(box.maxWidth, maxOf(box.minHeight, placed.maxOfOrNull { it.height } ?: 0)) {
            val gap = 8.dp.roundToPx()
            val head = if (first != null) placed[ticks.size] else null
            val tail = if (last != null) placed.last() else null
            head?.place(0, 0)
            tail?.place(box.maxWidth - tail.width, 0)
            var free = head?.let { it.width + gap } ?: 0
            val end = tail?.let { box.maxWidth - it.width - gap } ?: box.maxWidth
            ticks.forEachIndexed { i, (t, _) ->
                val p = placed[i]
                val x = (box.maxWidth * t.at - p.width / 2.0).toInt().coerceAtLeast(0)
                if (x >= free && x + p.width <= end) { p.place(x, 0); free = x + p.width + gap }
            }
        }
    }
}
