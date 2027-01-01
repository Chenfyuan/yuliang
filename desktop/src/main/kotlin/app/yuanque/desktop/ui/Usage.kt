package app.yuanque.desktop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.yuanque.desktop.D
import app.yuanque.desktop.host.AppState
import app.yuliang.forecast.Tick
import app.yuliang.forecast.Trend
import app.yuliang.forecast.TrendPoint
import app.yuliang.forecast.UsageRange
import app.yuliang.forecast.UsageReport
import app.yuliang.model.Account
import app.yuliang.model.Format
import app.yuliang.model.Provider
import app.yuliang.model.WindowKind
import app.yuliang.words.W
import app.yuliang.words.Wording
import kotlinx.coroutines.delay
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** 颜色跟着账户走，不跟着名次走：少了一个账户，剩下的颜色不变。平时用的 Claude 和 Codex 固定是头两个。 */
fun Look.line(state: AppState, account: Account): Color {
    val extra = state.ledger.lines.map { it.account }.filter { it.provider in COUNTED && it.name != null }
    return lines[if (account.name == null) (if (account.provider == Provider.CLAUDE_CODE) 0 else 1) else (2 + extra.indexOf(account)).coerceIn(2, lines.lastIndex)]
}

private val COUNTED = setOf(Provider.CLAUDE_CODE, Provider.CODEX)

/** 用了多少，什么时候用的。 */
@Composable
fun UsagePage(ui: Ui, state: AppState, now: Instant) {
    val w = words
    val range = ui.range
    var counted by remember { mutableStateOf(ui.sample || state.ledger.usage.isNotEmpty()) }
    LaunchedEffect(ui.sample) { while (!ui.sample) { ui.engine.countUsage(); counted = true; delay(1.minutes) } }
    val report = remember(state.ledger, range, now) { UsageReport.of(state.ledger.usage, range, now, order = state.ledger.order) }
    Segments(listOf(w[W.USAGE_TODAY], w[W.USAGE_WEEK], w[W.USAGE_MONTH]), range.ordinal) { ui.range = UsageRange.entries[it] }
    Spacer(Modifier.height(14.dp))
    BoxWithConstraints {
        val today = range == UsageRange.TODAY
        val busy = report.busiest
        val gone = gone(state, range, now, w)
        val cards = listOf<@Composable (Modifier) -> Unit>(
            { m -> Stat(m, w[if (today) W.USAGE_TODAY else if (range == UsageRange.WEEK) W.USAGE_WEEK_TOTAL else W.USAGE_MONTH_TOTAL], w[W.USAGE_TOKENS, "n" to w.tokens(report.total)], if (today) w[W.USAGE_SO_FAR] else w[W.USAGE_AVERAGE, "tokens" to w.tokens(report.dailyAverage)]) },
            { m -> Stat(m, w[W.USAGE_RAN_OUT], w.count(W.USAGE_TIMES, gone.first), gone.second) },
            { m -> if (busy == null) Stat(m, w[W.USAGE_BUSIEST], w[D.USAGE_NOT_YET], w[D.USAGE_NOT_YET_DETAIL]) else Stat(m, w[W.USAGE_BUSIEST], w.hours(busy.from, busy.to), w[if (today) W.USAGE_BUSIEST_TODAY else W.USAGE_BUSIEST_SHARE, "share" to w.share(busy.share)]) },
        )
        if (maxWidth < 560.dp) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { for (card in cards) card(Modifier.fillMaxWidth()) }
        else Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(12.dp)) { for (card in cards) card(Modifier.weight(1f).fillMaxHeight()) }
    }
    Spacer(Modifier.height(12.dp))
    Card(Modifier.fillMaxWidth()) {
        Legend(w[if (range == UsageRange.TODAY) W.USAGE_BY_HOUR else W.USAGE_BY_DAY], if (report.total == 0L) emptyList() else report.accounts.map { w.title(it) to look.line(state, it) })
        Spacer(Modifier.height(12.dp))
        if (report.total > 0) Bars(report, range, report.accounts.map { look.line(state, it) })
        else Box(Modifier.fillMaxWidth().height(150.dp), Alignment.Center) { T(w[if (!counted) D.USAGE_COUNTING else if (range == UsageRange.TODAY) W.USAGE_NONE_TODAY else W.USAGE_NONE], 14.sp, look.text2) }
    }
    val from = now - 12.hours
    val trends = remember(state.ledger, now) { state.ledger.lines.map { it.account }.filter { it.provider in COUNTED }.associateWith { Trend.of(state.ledger.readings(it, WindowKind.FIVE_HOUR), from, now) }.filterValues { it.size > 1 } }
    if (trends.isNotEmpty()) {
        Spacer(Modifier.height(12.dp))
        Card(Modifier.fillMaxWidth()) {
            val title = w[W.TREND_LAST12, "quota" to w.quota(WindowKind.FIVE_HOUR)]
            T(title, weight = 600)
            Spacer(Modifier.height(14.dp))
            TrendChart(trends.map { (a, points) -> TrendLine(points, look.line(state, a), "${w.title(a)} ${Format.percent(points.last().left)}%") }, Trend.ticks(from, now), says = title, scale = true)
        }
    }
    T(w.sentences(w[W.USAGE_NOTE], if (state.ledger.lines.any { it.computers.isNotEmpty() && it.account.provider in COUNTED }) w[D.USAGE_OTHER_DEVICES] else null), 12.sp, look.text2, m = Modifier.padding(top = 12.dp))
}

/** 用完过几次，都是谁的。 */
private fun gone(state: AppState, range: UsageRange, now: Instant, w: Wording): Pair<Int, String> {
    val zone = TimeZone.currentSystemDefault()
    val today = now.toLocalDateTime(zone).date
    val from = today.minus(range.days - 1, DateTimeUnit.DAY).atStartOfDayIn(zone)
    val times = state.ledger.ranOut.filter { it.at >= from }
    val kinds = times.groupBy { it.owner to it.window }.keys
    val since = (state.ledger.readings.map { it.observedAt } + state.ledger.ranOut.map { it.at }).minOrNull() ?: now
    return times.size to when {
        // 装上之前的不知道，要说清楚从哪天数起
        kinds.isEmpty() && since > from + 1.days -> since.toLocalDateTime(zone).date.let { day -> when (day) { today -> w[W.USAGE_SINCE_TODAY]; today.minus(1, DateTimeUnit.DAY) -> w[W.USAGE_SINCE_YESTERDAY]; else -> w[W.USAGE_SINCE_DATE, "date" to w.day(day)] } }
        kinds.isEmpty() -> w[W.USAGE_NEVER_OUT]
        kinds.size == 1 -> kinds.single().let { (who, window) -> w[W.USAGE_ALL_ONE, "name" to w.title(who), "quota" to w.inside(w.quota(window))] }
        else -> times.groupBy { it.owner }.map { (who, some) -> w[W.USAGE_EACH, "name" to w.title(who), "times" to w.inside(w.count(W.USAGE_TIMES, some.size))] }.joinToString(if (w === Wording.ZH) "，" else ", ")
    }
}

@Composable
private fun Stat(m: Modifier, name: String, value: String, note: String) = Card(m.semantics(mergeDescendants = true) {}, PaddingValues(16.dp, 12.dp)) {
    T(name, 12.sp, look.text2); T(value, 20.sp, weight = 600, m = Modifier.padding(top = 2.dp)); T(note, 12.sp, look.text2, m = Modifier.padding(top = 2.dp))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Legend(title: String, items: List<Pair<String, Color>>) = FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Arrangement.spacedBy(6.dp)) {
    T(title, weight = 600, lines = 1)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        for ((name, color) in items) Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(10.dp).clip(RoundedCornerShape(2.dp)).background(color)); T(name, 12.sp, look.text2, m = Modifier.padding(start = 6.dp), lines = 1) }
    }
}

/** 挑一个整数刻度，三到五条线。 */
internal fun steps(most: Long): Pair<Long, Long> {
    if (most <= 0) return 4L to 1L
    val unit = 10.0.pow(maxOf(0.0, floor(log10(most.toDouble())) - 1)).toLong()
    for (n in longArrayOf(5, 10, 20, 25, 50)) if (most <= n * unit * 4) { val step = n * unit; return (most + step - 1) / step * step to step }
    return most to most
}

private val PLOT = 140.dp

/** 左边一列刻度，右边是图，下面一行字。 */
@Composable
private fun Plot(scale: List<String>, height: Dp, below: @Composable () -> Unit, content: @Composable () -> Unit) = Layout({
    Box { }
    for (s in scale) T(s, 12.sp, look.text3, line = 1f, lines = 1)
    Box { content() }
    Box { below() }
}) { items, box ->
    val loose = box.copy(minWidth = 0, minHeight = 0)
    val names = items.subList(1, 1 + scale.size).map { it.measure(loose) }
    val side = (names.maxOfOrNull { it.width } ?: 0) + if (scale.isEmpty()) 0 else 14.dp.roundToPx()
    val tall = height.roundToPx()
    val wide = box.maxWidth - side
    val plot = items[items.size - 2].measure(box.copy(wide, wide, tall, tall))
    val foot = items.last().measure(box.copy(wide, wide, 0))
    val top = (names.firstOrNull()?.height ?: 0) / 2
    val gap = 8.dp.roundToPx()
    layout(box.maxWidth, top + tall + gap + foot.height) {
        names.forEachIndexed { i, n -> n.place(0, top + tall * i / (names.size - 1).coerceAtLeast(1) - n.height / 2) }
        plot.place(side, top)
        foot.place(side, top + tall + gap)
    }
}

/** 每天（或每个钟头）用了多少，几个账户叠在一根上。鼠标停在柱子上看明细。 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Bars(report: UsageReport, range: UsageRange, colors: List<Color>) {
    val look = look
    val w = words
    val (top, step) = steps(report.bars.maxOf { it.total })
    val marks = (top downTo 0 step step).toList()
    var over by remember(range) { mutableStateOf<Int?>(null) }
    Plot(marks.map { if (it == 0L) "0" else w.tokens(it) }, PLOT, {
        Layout({ for (b in report.bars) T(w.barLabel(b, range), 12.sp, if (b.hour == null && b.daysAgo == 0) look.text else look.text2, lines = 1) }) { items, box ->
            val all = items.map { it.measure(box.copy(minWidth = 0, minHeight = 0)) }
            layout(box.maxWidth, all.maxOf { it.height }) { all.forEachIndexed { i, p -> if (p.width > 0) p.place((box.maxWidth * (i + .5) / all.size - p.width / 2.0).toInt().coerceIn(0, (box.maxWidth - p.width).coerceAtLeast(0)), 0) } }
        }
    }) {
        BoxWithConstraints(
            Modifier.fillMaxSize().onPointerEvent(PointerEventType.Move) { e -> over = (e.changes.first().position.x / size.width * report.bars.size).toInt().coerceIn(report.bars.indices) }.onPointerEvent(PointerEventType.Exit) { over = null }
                .semantics { contentDescription = report.bars.filter { it.total > 0 }.joinToString("; ") { b -> "${w.barTitle(b)} ${w.tokens(b.total)}" } },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val d = 1.dp.toPx()
                for (v in marks) (size.height * (1 - v.toFloat() / top)).let { y -> drawLine(look.divider, Offset(0f, y), Offset(size.width, y), d) }
                val slot = size.width / report.bars.size
                val wide = minOf(24 * d, slot * .62f)
                over?.let { drawRoundRect(look.hover, Offset(slot * it, 0f), androidx.compose.ui.geometry.Size(slot, size.height), CornerRadius(4 * d)) }
                report.bars.forEachIndexed { i, bar ->
                    val x = slot * (i + .5f) - wide / 2
                    var y = size.height
                    val last = bar.parts.indexOfLast { it > 0 }
                    bar.parts.forEachIndexed { k, n ->
                        if (n <= 0) return@forEachIndexed
                        val tall = size.height * n / top
                        val round = if (k == last) CornerRadius(minOf(4 * d, wide / 2, tall)) else CornerRadius.Zero
                        val gap = if (k == last) 0f else minOf(2 * d, tall * .5f)
                        drawPath(Path().apply { addRoundRect(RoundRect(Rect(x, y - tall + gap, x + wide, y), topLeft = round, topRight = round)) }, colors[k])
                        y -= tall
                    }
                }
            }
            over?.let { i ->
                val bar = report.bars[i]
                val at = maxWidth * ((i + .5f) / report.bars.size)
                val shape = RoundedCornerShape(9.dp)
                Column(Modifier.align(if (at < maxWidth / 2) Alignment.TopStart else Alignment.TopEnd).offset(x = if (at < maxWidth / 2) at + 18.dp else at - maxWidth - 18.dp, y = 2.dp).shadow(6.dp, shape).clip(shape).background(look.popover).border(1.dp, look.edge, shape).padding(12.dp, 8.dp)) {
                    T(w.barTitle(bar), 12.sp, weight = 600, lines = 1)
                    if (bar.total == 0L) T(w[D.USAGE_NOTHING], 12.sp, look.text2, lines = 1)
                    else report.accounts.forEachIndexed { k, a -> Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(8.dp).clip(RoundedCornerShape(2.dp)).background(colors[k])); T("${w.title(a)}  ${w.tokens(bar.parts[k])}", 12.sp, look.text2, m = Modifier.padding(start = 6.dp), lines = 1) } }
                }
            }
        }
    }
}

/** [name] 是线尾写的字，只有一条线时不用写。 */
class TrendLine(val points: List<TrendPoint>, val color: Color, val name: String = "")

/** 额度过去一段时间怎么走的。 */
@Composable
fun TrendChart(lines: List<TrendLine>, ticks: List<Tick>, says: String, scale: Boolean = true) {
    val look = look
    val w = words
    Layout({
        Plot(if (scale) listOf("100%", "50%", "0") else emptyList(), 104.dp, { Axis(ticks.map { it to look.text2 }, last = w[W.TIMELINE_NOW]) }) {
            Canvas(Modifier.fillMaxSize().semantics { contentDescription = "$says: ${lines.joinToString { it.name.ifEmpty { "${Format.percent(it.points.last().left)}%" } }}" }) {
                val d = 1.dp.toPx()
                for (i in 0..2) drawLine(look.divider, Offset(0f, size.height * i / 2), Offset(size.width, size.height * i / 2), d)
                val wide = size.width - 4 * d
                for (line in lines) {
                    drawPath(Path().apply { line.points.forEachIndexed { i, p -> val at = Offset(wide * p.x.toFloat(), size.height * (1 - p.left.toFloat() / 100)); if (i == 0) moveTo(at.x, at.y) else lineTo(at.x, at.y) } }, line.color, style = Stroke(2 * d, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    drawCircle(line.color, 4 * d, Offset(wide, size.height * (1 - line.points.last().left.toFloat() / 100)))
                }
            }
        }
        for (line in lines) if (line.name.isNotEmpty()) T(line.name, 12.sp, lines = 1)
    }) { items, box ->
        val names = items.drop(1).map { it.measure(box.copy(minWidth = 0, minHeight = 0)) }
        val side = (names.maxOfOrNull { it.width } ?: 0) + if (names.isEmpty()) 0 else 12.dp.roundToPx()
        val plot = items[0].measure(box.copy(box.maxWidth - side, box.maxWidth - side, 0))
        layout(box.maxWidth, plot.height) {
            plot.place(0, 0)
            // 两条线尾巴挨着时，字往下错开，不压在一起
            var free = 0
            val tall = 104.dp.roundToPx()
            val order = lines.filter { it.name.isNotEmpty() }.withIndex().sortedByDescending { it.value.points.last().left }
            order.forEachIndexed { rank, (i, line) ->
                val room = names[i].height
                val y = ((1 - line.points.last().left / 100) * tall).toInt() + 6.dp.roundToPx() - room / 2
                val at = y.coerceIn(free, (tall + 12.dp.roundToPx() - room * (order.size - rank)).coerceAtLeast(free))
                names[i].place(box.maxWidth - side + 12.dp.roundToPx(), at)
                free = at + room
            }
        }
    }
}
