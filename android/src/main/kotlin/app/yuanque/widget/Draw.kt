package app.yuanque.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Typeface
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import app.yuanque.R
import app.yuanque.view.AccountView
import app.yuanque.view.Lane
import app.yuanque.view.Mark
import app.yuanque.view.Mood
import app.yuanque.view.Stretch
import android.graphics.Paint as Pen

/** 小组件的一套颜色。写的是资源号，深浅色和壁纸变了由系统自己换，不用等圆缺醒过来。 */
class Paint(val card: ColorProvider, val text: ColorProvider, val text2: ColorProvider, val text3: ColorProvider, val accent: ColorProvider, val track: ColorProvider, val caution: ColorProvider, val critical: ColorProvider, /** 垫在几张卡片后面的底、都好好的那张大卡片、快用完和用完了的卡片。 */ val page: ColorProvider, val calm: ColorProvider, val notice: ColorProvider, val alarm: ColorProvider) {
    /** 卡片的底色，和首页一样：快用完、用完了、Key 不能用了才变。 */
    fun ground(mood: Mood): ColorProvider = when (mood) { Mood.OK -> card; Mood.LOW -> notice; Mood.OUT -> alarm }
    fun star(a: AccountView?): ColorProvider = if (a == null || a.mood == Mood.OK) calm else ground(a.mood)
    fun of(mood: Mood, faded: Boolean): ColorProvider = if (faded) text3 else when (mood) { Mood.OK -> accent; Mood.LOW -> caution; Mood.OUT -> critical }
}

private val Wall = Paint(ColorProvider(R.color.wall_card), ColorProvider(R.color.wall_text), ColorProvider(R.color.wall_text2), ColorProvider(R.color.wall_text3), ColorProvider(R.color.wall_accent), ColorProvider(R.color.wall_track), ColorProvider(R.color.wall_caution), ColorProvider(R.color.wall_critical), ColorProvider(R.color.wall_page), ColorProvider(R.color.wall_calm), ColorProvider(R.color.wall_notice), ColorProvider(R.color.wall_alarm))
private val Plain = Paint(ColorProvider(R.color.plain_card), ColorProvider(R.color.plain_text), ColorProvider(R.color.plain_text2), ColorProvider(R.color.plain_text3), ColorProvider(R.color.plain_accent), ColorProvider(R.color.plain_track), ColorProvider(R.color.plain_caution), ColorProvider(R.color.plain_critical), ColorProvider(R.color.plain_page), ColorProvider(R.color.plain_calm), ColorProvider(R.color.plain_notice), ColorProvider(R.color.plain_alarm))

internal fun paint(wall: Boolean): Paint = if (wall && Build.VERSION.SDK_INT >= 31) Wall else Plain

/** 圆角的底。安卓 12 以前的系统不会替小组件裁圆角，就垫一张画好圆角的图。[radius] 只有 26 和 18 两种。 */
internal fun GlanceModifier.plate(color: ColorProvider, radius: Int = 26): GlanceModifier =
    if (Build.VERSION.SDK_INT >= 31) cornerRadius(radius.dp).background(color) else background(ImageProvider(if (radius == 26) R.drawable.plate_26 else R.drawable.plate_18), colorFilter = ColorFilter.tint(color))

/** 小组件的格子不会跟着系统字号变大，字最多放大到这么多，再大就要被切掉了。 */
private const val LARGEST = 1.15f

@Composable
private fun zoom(): Float = LocalContext.current.resources.configuration.fontScale.coerceAtMost(LARGEST)

@Composable
internal fun Say(text: String, size: Int, color: ColorProvider, weight: FontWeight = FontWeight.Normal, modifier: GlanceModifier = GlanceModifier, lines: Int = 1, center: Boolean = false) =
    Text(text, modifier, TextStyle(color = color, fontSize = (size * zoom() / LocalContext.current.resources.configuration.fontScale).sp, fontWeight = weight, textAlign = if (center) TextAlign.Center else TextAlign.Start), maxLines = lines)

/** 这行字有多宽，单位是 dp。 */
@Composable
internal fun wide(text: String, size: Int): Float = Pen().apply { textSize = size * 10f; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }.measureText(text) / 10 * zoom()

/** 从 [size] 往小里试，直到一行放得下。 */
@Composable
internal fun fit(text: String, size: Int, room: Float, least: Int): Int = (size * room / wide(text, size)).toInt().coerceIn(least, size)

@Composable
internal fun Glyph(@DrawableRes id: Int, size: Int, color: ColorProvider) = Image(ImageProvider(id), null, GlanceModifier.size(size.dp), colorFilter = ColorFilter.tint(color))

/** 小组件里不能直接画图：每种颜色先画成一张透明底的白图，再各自上色叠起来。 */
private fun draw(width: Int, height: Int, density: Float, block: (Canvas, Pen) -> Unit): ImageProvider {
    val bitmap = Bitmap.createBitmap((width * density).toInt().coerceAtLeast(1), (height * density).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap).apply { scale(density, density) }
    block(canvas, Pen(Pen.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Pen.Style.STROKE; strokeCap = Pen.Cap.ROUND })
    return ImageProvider(bitmap)
}

@Composable
internal fun Ring(left: Int?, size: Int, stroke: Float, p: Paint, color: ColorProvider, inside: @Composable () -> Unit = {}) {
    val density = LocalContext.current.resources.displayMetrics.density
    val edge = stroke / 2 + .5f
    Box(GlanceModifier.size(size.dp), Alignment.Center) {
        Image(draw(size, size, density) { c, pen -> pen.strokeWidth = stroke * .55f; c.drawArc(edge, edge, size - edge, size - edge, 0f, 360f, false, pen) }, null, GlanceModifier.size(size.dp), colorFilter = ColorFilter.tint(p.track))
        if (left != null && left > 0) Image(draw(size, size, density) { c, pen -> pen.strokeWidth = stroke; c.drawArc(edge, edge, size - edge, size - edge, -90f, 3.6f * left, false, pen) }, null, GlanceModifier.size(size.dp), colorFilter = ColorFilter.tint(color))
        inside()
    }
}

/** 一块圆的底色，中间放图标。只有余额的账户用它，和首页一样。 */
@Composable
internal fun Disc(size: Int, color: ColorProvider, inside: @Composable () -> Unit) {
    val density = LocalContext.current.resources.displayMetrics.density
    Box(GlanceModifier.size(size.dp), Alignment.Center) {
        Image(draw(size, size, density) { c, pen -> pen.style = Pen.Style.FILL; c.drawCircle(size / 2f, size / 2f, size / 2f, pen) }, null, GlanceModifier.size(size.dp), colorFilter = ColorFilter.tint(color))
        inside()
    }
}

/** 时间线上面的钟点，居中对着竖线；和前一个挨太近的不写。 */
@Composable
internal fun Hours(now: String, ticks: List<Mark>, width: Int, p: Paint) {
    var end = wide(now, 11)
    val spots = ticks.mapNotNull { t ->
        val w = wide(t.text, 11) + 2
        val x = (width * t.at - w / 2).coerceAtMost(width - w)
        if (x < end + 6) null else { end = x + w; x to t.text }
    }
    Box(GlanceModifier.width(width.dp)) {
        Say(now, 11, p.text3)
        spots.forEach { (x, text) -> Box(GlanceModifier.padding(start = x.dp)) { Say(text, 11, p.text3) } }
    }
}

/** 接下来 6 小时，和 App 里的那张图一个画法。 */
@Composable
internal fun Lanes(lanes: List<Lane>, ticks: List<Mark>, width: Int, row: Int, p: Paint) {
    val density = LocalContext.current.resources.displayMetrics.density
    val height = row * lanes.size
    val w = width.toFloat()
    // 只画一条时画粗一点，和首页大卡片里的那条一样
    val thick = if (lanes.size == 1) 6f else 3.6f
    fun layer(kind: Stretch.Kind) = draw(width, height, density) { c, pen ->
        lanes.forEachIndexed { i, lane ->
            val y = row * (i + .5f)
            lane.stretches.filter { it.kind == kind }.forEach { s ->
                val a = w * s.from
                val b = w * s.to
                if (kind == Stretch.Kind.GONE) {
                    pen.strokeWidth = 1f
                    pen.pathEffect = DashPathEffect(floatArrayOf(2f, 3f), 0f)
                    if (b - a > 5) c.drawLine(a + 3, y, b - 1, y, pen)
                } else {
                    pen.strokeWidth = thick
                    val from = a + thick * if (s.from == 0f) 1f else .75f
                    c.drawLine(from, y, maxOf(from + .1f, b - thick / 2), y, pen)
                }
            }
        }
    }
    val box = GlanceModifier.width(width.dp).height(height.dp)
    Box(box) {
        Image(draw(width, height, density) { c, pen ->
            pen.strokeWidth = 1f
            ticks.forEach { c.drawLine(w * it.at, 0f, w * it.at, height.toFloat(), pen) }
        }, null, box, colorFilter = ColorFilter.tint(p.track))
        Image(draw(width, height, density) { c, pen -> pen.strokeWidth = 1f; c.drawLine(.5f, 0f, .5f, height.toFloat(), pen) }, null, box, colorFilter = ColorFilter.tint(p.text3))
        Image(layer(Stretch.Kind.GONE), null, box, colorFilter = ColorFilter.tint(p.text3))
        Image(layer(Stretch.Kind.FREE), null, box, colorFilter = ColorFilter.tint(p.accent))
        Image(layer(Stretch.Kind.TIGHT), null, box, colorFilter = ColorFilter.tint(p.caution))
    }
}
