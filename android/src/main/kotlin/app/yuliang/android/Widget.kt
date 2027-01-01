package app.yuliang.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import app.yuliang.forecast.Outlook
import app.yuliang.forecast.Overview
import app.yuliang.forecast.ToolState
import app.yuliang.model.Format
import app.yuliang.ui.DarkPalette
import app.yuliang.ui.LOW
import app.yuliang.ui.LightPalette
import app.yuliang.ui.Palette
import kotlin.math.roundToInt
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

private fun tone(pick: (Palette) -> Color): ColorProvider = ColorProvider(day = pick(LightPalette), night = pick(DarkPalette))

/** compact 是 2×2 只看最紧张的一个，否则每个工具一行。小组件拉宽拉窄时按实际宽度换版式。 */
class QuotaWidget(private val compact: Boolean) : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val repository = App.of(context).repository
        provideContent {
            val state by repository.state.collectAsState()
            val now = Clock.System.now()
            val overview = Overview.from(state.readings, now)
            val narrow = LocalSize.current.width < 220.dp
            Box(
                GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(24.dp).background(tone { it.paper })
                    .clickable(actionStartActivity<MainActivity>()).padding(horizontal = 18.dp, vertical = 16.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                val tightest = overview.tools.firstOrNull { it.provider == overview.advice.tool } ?: overview.tools.firstOrNull()
                when {
                    tightest == null -> Words(if (state.server.isEmpty()) "点这里连接后端" else "还没有额度数据", 14, tone { it.mute })
                    compact || narrow -> Single(tightest, now)
                    else -> Rows(overview, now)
                }
            }
        }
    }
}

/**
 * 小组件最快 15 分钟刷新一次，写“还有 48 分钟”很快就不准了，
 * 所以这里一律写钟点：几点用完、几点重置，什么时候看都对。
 */
@Composable
private fun Single(tool: ToolState, now: Instant) {
    val w = tool.tightest ?: return
    val left = w.leftPercent
    val reset = w.resetsAt?.let { Format.clock(it, now) + " 重置" }.orEmpty()
    val (big, small) = when (w.forecast.outlook) {
        Outlook.RUNS_OUT -> Format.clock(w.forecast.runsOutAt!!, now).removePrefix("明天 ") to "用完，还剩 ${Format.percent(left ?: 0.0)}%"
        Outlook.EXHAUSTED -> "0%" to reset
        else -> (left?.let { "${Format.percent(it)}%" } ?: "未知") to reset
    }
    Column(GlanceModifier.fillMaxSize()) {
        Words(tool.provider.shortName, 14, tone { it.ink }, FontWeight.Medium)
        Spacer(GlanceModifier.defaultWeight())
        Words(big, 32, if (left != null && left < LOW) tone { it.alert } else tone { it.ink }, FontWeight.Medium)
        Words(small, 12, tone { it.mute })
        Spacer(GlanceModifier.height(10.dp))
        Ticks(left, LocalSize.current.width - 36.dp, 14.dp)
    }
}

@Composable
private fun Rows(overview: Overview, now: Instant) {
    val bar = LocalSize.current.width - (36 + 60 + 50 + 62).dp
    Column(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        overview.tools.forEachIndexed { i, tool ->
            val w = tool.tightest ?: return@forEachIndexed
            val left = w.leftPercent
            if (i > 0) Spacer(GlanceModifier.height(14.dp))
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Words(tool.provider.shortName, 13, tone { it.ink }, FontWeight.Medium, GlanceModifier.width(60.dp))
                Ticks(left, bar, 14.dp)
                Words(
                    left?.let { "${Format.percent(it)}%" } ?: "未知", 14, if (left != null && left < LOW) tone { it.alert } else tone { it.ink },
                    FontWeight.Medium, GlanceModifier.width(50.dp), TextAlign.End,
                )
                val reset = w.resetsAt?.let { if (it - now < 1.days) Format.clock(it, now).removePrefix("明天 ") else Format.shortDuration(it - now) }.orEmpty()
                Words(reset, 12, tone { it.mute }, FontWeight.Normal, GlanceModifier.width(62.dp), TextAlign.End)
            }
        }
    }
}

@Composable
private fun Words(
    text: String, size: Int, color: ColorProvider, weight: FontWeight = FontWeight.Normal,
    modifier: GlanceModifier = GlanceModifier, align: TextAlign = TextAlign.Start,
) = Text(text, modifier, TextStyle(color = color, fontSize = size.sp, fontWeight = weight, textAlign = align), maxLines = 1)

/** 小组件里不能直接画图，刻度先画成两张透明图，再按深浅色分别上色叠起来。 */
@Composable
private fun Ticks(left: Double?, width: Dp, height: Dp) {
    val density = LocalContext.current.resources.displayMetrics.density
    val w = (width.value * density).roundToInt().coerceAtLeast(1)
    val h = (height.value * density).roundToInt().coerceAtLeast(1)
    val n = (width.value / 5).toInt().coerceAtLeast(2)
    val share = (left ?: 0.0) / 100
    val on = if (share <= 0) 0 else (n * share).roundToInt().coerceAtLeast(1)
    val size = GlanceModifier.width(width).height(height)
    Box(size) {
        Image(ImageProvider(strip(w, h, n, on, n, density)), null, size, ContentScale.FillBounds, ColorFilter.tint(tone { it.tick }))
        Image(
            ImageProvider(strip(w, h, n, 0, on, density)), left?.let { "剩余 ${Format.percent(it)}%" }, size, ContentScale.FillBounds,
            ColorFilter.tint(if (left != null && left < LOW) tone { it.alert } else tone { it.ink }),
        )
    }
}

private fun strip(w: Int, h: Int, n: Int, from: Int, to: Int, density: Float): Bitmap {
    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.WHITE }
    val thick = 2 * density
    val step = (w - thick) / (n - 1)
    for (i in from until to) canvas.drawRoundRect(i * step, 0f, i * step + thick, h.toFloat(), thick / 2, thick / 2, paint)
    return bitmap
}

class TightestWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = QuotaWidget(compact = true)
}

class AllToolsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = QuotaWidget(compact = false)
}
