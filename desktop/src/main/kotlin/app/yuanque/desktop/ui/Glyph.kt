package app.yuanque.desktop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.yuliang.model.Provider

/** 画在 16×16 格子里的线条图标，全是自己画的，不用各家的标志。 */
class Pen(private val scope: DrawScope, private val color: Color) {
    private val u = scope.size.width / 16f
    private val stroke = Stroke(1.15f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)

    fun line(vararg p: Float, close: Boolean = false) = scope.drawPath(Path().apply { moveTo(p[0] * u, p[1] * u); for (i in 2 until p.size step 2) lineTo(p[i] * u, p[i + 1] * u); if (close) close() }, color, style = stroke)
    fun circle(x: Float, y: Float, r: Float, fill: Boolean = false) = if (fill) scope.drawCircle(color, r * u, Offset(x * u, y * u)) else scope.drawCircle(color, r * u, Offset(x * u, y * u), style = stroke)
    fun arc(x: Float, y: Float, d: Float, from: Float, sweep: Float) = scope.drawArc(color, from, sweep, false, Offset(x * u, y * u), Size(d * u, d * u), style = stroke)
    fun half(x: Float, y: Float, d: Float) = scope.drawArc(color, 90f, 180f, true, Offset(x * u, y * u), Size(d * u, d * u))
    fun box(x: Float, y: Float, w: Float, h: Float, r: Float) = scope.drawRoundRect(color, Offset(x * u, y * u), Size(w * u, h * u), CornerRadius(r * u), stroke)

    /** 起点，再每六个数一段三次曲线，两个数一段直线。 */
    fun curve(x: Float, y: Float, vararg parts: FloatArray, close: Boolean = true) = scope.drawPath(Path().apply {
        moveTo(x * u, y * u)
        for (p in parts) if (p.size == 2) lineTo(p[0] * u, p[1] * u) else cubicTo(p[0] * u, p[1] * u, p[2] * u, p[3] * u, p[4] * u, p[5] * u)
        if (close) close()
    }, color, style = stroke)
}

private fun f(vararg v: Float) = v

enum class Glyph(val draw: Pen.() -> Unit) {
    MENU({ line(2f, 4f, 14f, 4f); line(2f, 8f, 14f, 8f); line(2f, 12f, 14f, 12f) }),
    SIDEBAR({ box(2f, 3f, 12f, 10f, 1.6f); line(6.2f, 3.2f, 6.2f, 12.8f) }),
    HOME({ line(2.5f, 7.2f, 8f, 2.2f, 13.5f, 7.2f, 13.5f, 13.5f, 9.8f, 13.5f, 9.8f, 9.4f, 6.2f, 9.4f, 6.2f, 13.5f, 2.5f, 13.5f, close = true) }),
    CHART({ line(2f, 2.5f, 2f, 13.5f, 14f, 13.5f); line(4.2f, 10f, 7f, 6.6f, 9.4f, 8.6f, 13.4f, 3.8f) }),
    PLUS({ line(8f, 2.5f, 8f, 13.5f); line(2.5f, 8f, 13.5f, 8f) }),
    GEAR({ line(2f, 4.6f, 8.5f, 4.6f); line(12.3f, 4.6f, 14f, 4.6f); line(2f, 11.4f, 3.7f, 11.4f); line(7.5f, 11.4f, 14f, 11.4f); circle(10.4f, 4.6f, 1.9f); circle(5.6f, 11.4f, 1.9f) }),
    REFRESH({ arc(2f, 2f, 12f, -30f, 300f); line(13.6f, 1.8f, 13.4f, 5.2f, 10f, 5f) }),
    KEY({ circle(5.4f, 10.4f, 2.9f); line(7.5f, 8.3f, 13.2f, 2.6f); line(11f, 4.8f, 13f, 6.8f) }),
    CHECK({ line(3f, 8.4f, 6.6f, 12f, 13.2f, 4.4f) }),
    MINIMIZE({ line(3.5f, 11f, 12.5f, 11f) }),
    MAXIMIZE({ box(3.5f, 3.5f, 9f, 9f, 1.4f) }),
    CLOSE({ line(3.8f, 3.8f, 12.2f, 12.2f); line(12.2f, 3.8f, 3.8f, 12.2f) }),
    PROMPT({ line(3.2f, 4.4f, 7f, 8f, 3.2f, 11.6f); line(8.6f, 11.8f, 13f, 11.8f) }),
    CODE({ line(5.2f, 4.2f, 1.8f, 8f, 5.2f, 11.8f); line(10.8f, 4.2f, 14.2f, 8f, 10.8f, 11.8f); line(9f, 3.4f, 7f, 12.6f) }),
    BOLT({ line(9.2f, 1.8f, 3.6f, 9f, 7.6f, 9f, 6.8f, 14.2f, 12.4f, 7f, 8.4f, 7f, close = true) }),
    SPARK({ curve(8f, 2f, f(8.5f, 5.8f, 10.2f, 7.5f, 14f, 8f), f(10.2f, 8.5f, 8.5f, 10.2f, 8f, 14f), f(7.5f, 10.2f, 5.8f, 8.5f, 2f, 8f), f(5.8f, 7.5f, 7.5f, 5.8f, 8f, 2f)) }),
    LIST({ line(2.6f, 4.2f, 3.6f, 5.2f, 5.4f, 3f); line(7.6f, 4.2f, 13.6f, 4.2f); line(2.6f, 10.8f, 3.6f, 11.8f, 5.4f, 9.6f); line(7.6f, 10.8f, 13.6f, 10.8f) }),
    WAVE({ line(2f, 8f, 4f, 8f); line(4f, 8f, 5.6f, 3.4f, 8f, 12.6f, 10.4f, 5.4f, 11.6f, 8f, 14f, 8f) }),
    MOON({ curve(9.6f, 2.4f, f(5.4f, 4.8f, 6.4f, 11.4f, 13.2f, 10.8f), f(9.6f, 15.6f, 2.4f, 12.8f, 2.6f, 7.6f), f(2.8f, 4.4f, 6.2f, 1.8f, 9.6f, 2.4f)) }),
    CHIP({ box(4f, 4f, 8f, 8f, 1.4f); for (x in listOf(6.2f, 9.8f)) { line(x, 1.8f, x, 4f); line(x, 12f, x, 14.2f); line(1.8f, x, 4f, x); line(12f, x, 14.2f, x) } }),
    ROUTE({ circle(3.6f, 8f, 1.7f); line(5.4f, 8f, 7.4f, 8f, 10f, 4f, 13.6f, 4f); line(7.4f, 8f, 10f, 12f, 13.6f, 12f) }),
    COIN({ circle(8f, 8f, 5.6f); line(8f, 5.2f, 8f, 10.8f); line(6f, 8f, 10f, 8f) }),
    DOWN({ line(3.6f, 6f, 8f, 10.4f, 12.4f, 6f) }),
    NEXT({ line(6.2f, 3.4f, 10.8f, 8f, 6.2f, 12.6f) }),
    BELL({ curve(3f, 11.6f, f(4.2f, 9.8f), f(4.2f, 7f), f(4.2f, 1.6f, 11.8f, 1.6f, 11.8f, 7f), f(11.8f, 9.8f), f(13f, 11.6f)); line(6.6f, 13.6f, 9.4f, 13.6f) }),
    LAPTOP({ box(3f, 3.2f, 10f, 7f, 1.2f); line(1.6f, 12.8f, 14.4f, 12.8f) }),
    QR({ for ((x, y) in listOf(2.2f to 2.2f, 9.4f to 2.2f, 2.2f to 9.4f)) box(x, y, 4.4f, 4.4f, 1f); line(9.4f, 9.4f, 9.4f, 11.2f); line(13.8f, 9.4f, 11.8f, 9.4f, 11.8f, 11.6f); line(9.4f, 13.8f, 11.4f, 13.8f); line(13.8f, 11.8f, 13.8f, 13.8f) }),
    PHONE({ box(4.4f, 1.8f, 7.2f, 12.4f, 1.6f); line(7.2f, 11.8f, 8.8f, 11.8f) }),
    CLOUD({ curve(4.6f, 12.2f, f(.6f, 12.2f, 1f, 7.4f, 4.4f, 7.4f), f(4.8f, 2.6f, 11.2f, 2.8f, 11.4f, 7.2f), f(15.2f, 7.2f, 15f, 12.2f, 11.8f, 12.2f)) }),
    THEME({ circle(8f, 8f, 5.4f); half(2.6f, 2.6f, 10.8f) }),
    GLOBE({ circle(8f, 8f, 5.8f); line(2.4f, 8f, 13.6f, 8f); curve(8f, 2.2f, f(4.6f, 5.6f, 4.6f, 10.4f, 8f, 13.8f), f(11.4f, 10.4f, 11.4f, 5.6f, 8f, 2.2f)) }),
    EYE({ curve(1.6f, 8f, f(4.4f, 3f, 11.6f, 3f, 14.4f, 8f), f(11.6f, 13f, 4.4f, 13f, 1.6f, 8f)); circle(8f, 8f, 2f) }),
    INFO({ circle(8f, 8f, 5.8f); line(8f, 7.4f, 8f, 11f); circle(8f, 5f, .8f, fill = true) }),
    FOLDER({ line(2f, 12.8f, 2f, 3.6f, 6f, 3.6f, 7.6f, 5.4f, 14f, 5.4f, 14f, 12.8f, close = true) }),
    TAG({ line(2.4f, 2.6f, 7.8f, 2.6f, 13.6f, 8.4f, 8.2f, 13.8f, 2.4f, 8f, close = true); circle(5.2f, 5.4f, .9f) }),
    TRASH({ line(2.8f, 4.4f, 13.2f, 4.4f); line(6f, 4.4f, 6.4f, 2.4f, 9.6f, 2.4f, 10f, 4.4f); line(4.2f, 4.4f, 4.8f, 13.6f, 11.2f, 13.6f, 11.8f, 4.4f) });

    companion object {
        fun of(provider: Provider) = when (provider) {
            Provider.CLAUDE_CODE -> PROMPT
            Provider.CODEX -> CODE
            Provider.GROK -> BOLT
            Provider.COPILOT -> SPARK
            Provider.KIRO -> LIST
            Provider.MINIMAX -> WAVE
            // 这三家电脑版还加不了，图标借用现成的
            Provider.GLM -> CLOUD
            Provider.KIMI_CODE -> MOON
            Provider.MIMO -> GLOBE
            Provider.MOONSHOT -> MOON
            Provider.SILICONFLOW -> CHIP
            Provider.OPENROUTER -> ROUTE
            Provider.DEEPSEEK -> COIN
        }
    }
}

@Composable
fun Icon(glyph: Glyph, color: Color = look.text, size: Dp = 16.dp, m: Modifier = Modifier, says: String? = null) =
    Canvas(m.size(size).then(if (says == null) Modifier else Modifier.semantics { contentDescription = says })) { glyph.draw(Pen(this, color)) }

/** 细圆环：剩多少画多少。侧栏、卡片和托盘用的是同一个。[left] 是 0 到 1。 */
@Composable
fun Ring(left: Float?, color: Color, size: Dp, stroke: Dp, m: Modifier = Modifier) {
    val track = look.track
    Canvas(m.size(size)) {
        val w = stroke.toPx()
        val at = Offset(w / 2, w / 2)
        val box = Size(this.size.width - w, this.size.height - w)
        drawArc(track.copy(alpha = track.alpha * .7f), 0f, 360f, false, at, box, style = Stroke(w * .55f))
        if (left != null && left > 0) drawArc(color, -90f, 360f * left.coerceAtMost(1f), false, at, box, style = Stroke(w, cap = StrokeCap.Round))
    }
}

/** 细横条：剩多少画多少。[left] 是 0 到 100。 */
@Composable
fun Meter(left: Double, color: Color, height: Dp, m: Modifier = Modifier) {
    val track = look.track
    Canvas(m.height(height)) {
        drawRect(track, Offset(0f, size.height / 2 - .5.dp.toPx()), Size(size.width, 1.dp.toPx()))
        if (left > 0) drawRoundRect(color, Offset.Zero, Size((size.width * left / 100).toFloat().coerceAtLeast(size.height), size.height), CornerRadius(size.height / 2))
    }
}

/** 提示条里的感叹号。 */
@Composable
fun Warn(size: Dp) {
    val look = look
    Canvas(Modifier.size(size)) {
        val u = this.size.width / 16
        val c = if (look.dark) Color.Black else Color.White
        drawCircle(look.caution)
        drawLine(c, Offset(8 * u, 4 * u), Offset(8 * u, 8.8f * u), 1.7f * u, StrokeCap.Round)
        drawCircle(c, 1.05f * u, Offset(8 * u, 11.7f * u))
    }
}

/** 圆缺自己的图标：一个缺了一角的圆环。 */
@Composable
fun Logo(size: Dp) {
    val dark = !look.dark
    Canvas(Modifier.size(size)) { logo(dark) }
}

fun DrawScope.logo(dark: Boolean) {
    val (back, ring) = if (dark) Color(0xFF16181B) to Color.White else Color.White to Color(0xFF16181B)
    val whole = size.width
    drawRoundRect(back, cornerRadius = CornerRadius(whole * .24f))
    val d = whole * .56f
    val w = d * .17f
    val at = Offset((whole - d + w) / 2, (whole - d + w) / 2)
    val box = Size(d - w, d - w)
    drawArc(ring.copy(alpha = .28f), 0f, 360f, false, at, box, style = Stroke(w * .5f))
    drawArc(ring, -90f, 255f, false, at, box, style = Stroke(w, cap = StrokeCap.Round))
}
