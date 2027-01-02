package app.yuanque.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.yuanque.R
import app.yuanque.view.Lane
import app.yuanque.view.Mark
import app.yuanque.view.Stretch
import app.yuanque.words.A
import app.yuanque.words.say

/** 字放在它所指的那个位置上，居中对齐，不会伸出两头。 */
@Composable
fun Marks(marks: List<Mark>, size: TextUnit, color: Color, modifier: Modifier = Modifier, first: String? = null, last: String? = null, edge: Color = color, strong: Int = -1) = Layout(
    content = {
        if (first != null) T(first, size, color = edge, maxLines = 1)
        if (last != null) T(last, size, color = edge, maxLines = 1)
        marks.forEachIndexed { i, m -> T(m.text, size, color = if (i == strong) edge else color, maxLines = 1) }
    },
    modifier = modifier.fillMaxWidth(),
) { items, c ->
    val all = items.map { it.measure(Constraints()) }
    val fixed = (if (first != null) 1 else 0) + (if (last != null) 1 else 0)
    // 中文和数字的行高不一样，按基线对齐
    val line = all.maxOfOrNull { it[FirstBaseline] } ?: 0
    layout(c.maxWidth, all.maxOfOrNull { line - it[FirstBaseline] + it.height } ?: 0, mapOf(FirstBaseline to line)) {
        val gap = 6.dp.roundToPx()
        val taken = mutableListOf<IntRange>()
        fun put(p: Placeable, x: Int) {
            // 放不下的刻度不写，不和旁边的字叠在一起
            if (taken.any { x - gap < it.last && x + p.width + gap > it.first }) return
            taken += x..x + p.width
            p.place(x, line - p[FirstBaseline])
        }
        if (first != null) put(all[0], 0)
        if (last != null) all[fixed - 1].let { put(it, c.maxWidth - it.width) }
        marks.indices.sortedByDescending { it == strong }.forEach { i ->
            val p = all[fixed + i]
            put(p, (c.maxWidth * marks[i].at - p.width / 2f).toInt().coerceIn(0, maxOf(0, c.maxWidth - p.width)))
        }
    }
}

/** 一条额度线：细底线上压一段实的。 */
@Composable
fun Level(left: Int, color: Color, modifier: Modifier = Modifier, high: Dp = 4.dp) {
    val track = tones.track
    Canvas(modifier.fillMaxWidth().height(high)) {
        drawRect(track, Offset(0f, size.height / 2 - .5.dp.toPx()), Size(size.width, 1.dp.toPx()))
        if (left > 0) drawRoundRect(color, Offset.Zero, Size(maxOf(size.height, size.width * left / 100f), size.height), CornerRadius(size.height / 2))
    }
}


/** 一条走势线，横坐标 0 到 1，纵坐标是剩余百分比。 */
@Immutable
data class TrendLine(val name: String, val points: List<Pair<Float, Float>>, val color: Int)

@Composable
fun Curve(lines: List<TrendLine>, marks: List<Mark>, high: Dp, spoken: String) {
    val t = tones
    Column(Modifier.clearAndSetSemantics { contentDescription = spoken }) {
        Canvas(Modifier.fillMaxWidth().height(high)) {
            val d = 1.dp.toPx()
            val top = 4 * d
            val h = size.height - 8 * d
            val w = size.width - 5 * d
            for (i in 0..2) drawLine(t.divider, Offset(0f, top + h * i / 2), Offset(size.width, top + h * i / 2), d)
            lines.asReversed().forEach { line ->
                val c = if (lines.size == 1) t.accent else t.series[line.color % t.series.size]
                fun at(p: Pair<Float, Float>) = Offset(w * p.first, top + h * (100 - p.second) / 100f)
                val path = Path().apply { line.points.forEachIndexed { i, p -> at(p).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } } }
                drawPath(path, c, style = Stroke(2 * d, cap = StrokeCap.Round, join = StrokeJoin.Round))
                line.points.lastOrNull()?.let { drawCircle(c, 4 * d, at(it)) }
            }
        }
        Marks(marks, 12.sp, t.text2, Modifier.padding(top = 6.dp), last = say(A.NOW))
    }
}

/** 柱子的一格：几种工具叠在一起。 */
@Immutable
data class Bar(val label: String, val parts: List<Long>, val now: Boolean = false)

@Composable
fun Bars(bars: List<Bar>, top: Long, topText: String, high: Dp, spoken: String) {
    val t = tones
    Column(Modifier.clearAndSetSemantics { contentDescription = spoken }) {
        Box {
            Canvas(Modifier.fillMaxWidth().height(high)) {
                val d = 1.dp.toPx()
                val head = 19 * d
                val h = size.height - head
                for (i in 0..2) drawLine(t.divider, Offset(0f, head + h * i / 2f), Offset(size.width, head + h * i / 2f), d)
                val slot = size.width / bars.size
                val w = minOf(20 * d, slot * .62f)
                bars.forEachIndexed { i, bar ->
                    val x = slot * (i + .5f)
                    var y = head + h
                    val last = bar.parts.indexOfLast { it > 0 }
                    bar.parts.forEachIndexed { j, n ->
                        if (n <= 0) return@forEachIndexed
                        val bh = (h * n / top).coerceAtLeast(2 * d)
                        val r = if (j == last) CornerRadius(minOf(4 * d, w / 2, bh)) else CornerRadius.Zero
                        // 叠在上面的一段底下留一条缝，分得清两种工具
                        val base = if (y < head + h) y - 2 * d else y
                        if (base - (y - bh) > .5f) drawPath(Path().apply { addRoundRect(RoundRect(Rect(x - w / 2, y - bh, x + w / 2, base), topLeft = r, topRight = r)) }, t.series[j % t.series.size])
                        y -= bh
                    }
                }
            }
            T(topText, 11.sp, color = t.text3, line = 1f)
        }
        Box(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            val named = bars.withIndex().filter { it.value.label.isNotEmpty() }
            Marks(named.map { Mark((it.index + .5f) / bars.size, it.value.label) }, 12.sp, t.text2, edge = t.text, strong = named.indexOfFirst { it.value.now })
        }
    }
}

@Composable
fun KeyDot(color: Color, name: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(10.dp).clip(RoundedCornerShape(2.dp)).background(color))
    T(name, 12.sp, Modifier.padding(start = 6.dp), tones.text2)
}
