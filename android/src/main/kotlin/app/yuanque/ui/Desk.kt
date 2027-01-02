package app.yuanque.ui

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.yuanque.R
import app.yuanque.view.AccountView
import app.yuanque.view.DeskView
import app.yuanque.view.Mood
import app.yuanque.words.A
import app.yuanque.words.say
import app.yuliang.model.Format
import kotlinx.coroutines.delay
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.time.Clock
import kotlin.time.Instant

/** 在圆缺里打开的桌边画面：藏起状态栏，充电时一直亮着，点一下出来关闭按钮。 */
@Composable
fun DeskPage(d: DeskView, now: Instant, zone: TimeZone, onClose: () -> Unit) {
    val plugged = plugged()
    val view = LocalView.current
    val context = LocalContext.current
    DisposableEffect(plugged) { view.keepScreenOn = plugged; onDispose { view.keepScreenOn = false } }
    DisposableEffect(Unit) {
        val bars = context.activity()?.window?.let { WindowCompat.getInsetsController(it, view) }
        bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { bars?.show(WindowInsetsCompat.Type.systemBars()) }
    }
    var taps by remember { mutableIntStateOf(0) }
    var shown by remember { mutableStateOf(true) }
    LaunchedEffect(taps) { shown = true; delay(4000); shown = false }
    Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClickLabel = say(A.DESK_CLOSE)) { taps++ }) {
        Desk(d, now, zone)
        AnimatedVisibility(shown, Modifier.align(Alignment.TopEnd).windowInsetsPadding(WindowInsets.displayCutout).padding(16.dp), enter = fadeIn(), exit = fadeOut()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!plugged) T(say(A.DESK_UNPLUGGED), 13.sp, color = tones.text2)
                Box(Modifier.size(48.dp).clip(CircleShape).background(tones.card).clickNamed(say(A.DESK_CLOSE), onClose), Alignment.Center) { Glyph(R.drawable.g_close, size = 20.dp) }
            }
        }
    }
}

/**
 * 桌边画面本身，屏保也用它。纯黑的底，只有字亮着；为了不在屏幕上留下印子，
 * 整块内容每分钟沿着一条绕圈的路慢慢挪一点，夜里再调暗。
 */
@Composable
fun Desk(d: DeskView, start: Instant, zone: TimeZone) {
    val now by produceState(start, start) { while (true) { value = Clock.System.now(); delay(60_000 - value.toEpochMilliseconds() % 60_000) } }
    val minute = now.toEpochMilliseconds() / 60_000
    val x by animateDpAsState((12 * sin(minute * 2 * PI / 47)).dp, tween(3000), label = "x")
    val y by animateDpAsState((14 * cos(minute * 2 * PI / 61)).dp, tween(3000), label = "y")
    val light by animateFloatAsState(if (d.night) .5f else 1f, tween(3000), label = "light")
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black).windowInsetsPadding(WindowInsets.displayCutout)) {
        val wide = maxWidth > maxHeight
        // 横着放在支架上的手机只有这么高
        val low = maxHeight < 420.dp
        // 大字最大能有多大，横着放时看高度
        val top = with(LocalDensity.current) { (maxHeight * .36f).toSp() }.value.coerceIn(40f, if (wide) 190f else 150f).sp
        Column(Modifier.fillMaxSize().offset(x, y).alpha(light).padding(horizontal = if (wide) 40.dp else 26.dp, vertical = if (low) 22.dp else 44.dp)) {
            Row(Modifier.fillMaxWidth().padding(end = 64.dp), verticalAlignment = Alignment.CenterVertically) {
                T(say(A.NOW) + " " + Format.hourMinute(now.toLocalDateTime(zone)), 16.sp, color = tones.text2, maxLines = 1)
                if (d.read.isNotEmpty()) T(d.read, 13.sp, Modifier.padding(start = 14.dp), tones.text3, maxLines = 1)
            }
            if (wide) Row(Modifier.weight(1f), Arrangement.spacedBy(44.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Big(d, top, low) }
                if (d.rest.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(if (low) 14.dp else 22.dp)) { d.rest.forEach { Small(it) } }
            } else {
                Spacer(Modifier.weight(1f))
                Big(d, top, low)
                Spacer(Modifier.weight(1f))
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    d.rest.chunked(2).forEach { row -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp)) { row.forEach { Small(it, Modifier.weight(1f)) }; if (row.size == 1) Spacer(Modifier.weight(1f)) } }
                }
            }
        }
    }
}

@Composable
private fun Big(d: DeskView, top: TextUnit, low: Boolean) {
    val color = if (d.mood == Mood.OK) tones.text else d.mood.color()
    if (d.lead.isNotEmpty()) T(d.lead, if (low) 20.sp else 24.sp, color = tones.text2, maxLines = 2)
    BasicText(d.hero, Modifier.fillMaxWidth(), styleOf(40.sp, color, 500, line = 1.12f), maxLines = 1, overflow = TextOverflow.Ellipsis, autoSize = TextAutoSize.StepBased(28.sp, top, 2.sp))
    if (d.left != null) Level(d.left, color, Modifier.padding(top = 6.dp, bottom = 12.dp))
    if (d.tail.isNotEmpty()) T(d.tail, if (low) 20.sp else 24.sp, color = color, weight = 500, maxLines = 2)
    if (d.detail.isNotEmpty()) T(d.detail, if (low) 15.sp else 17.sp, Modifier.padding(top = 6.dp), tones.text2, maxLines = if (low) 3 else 5)
}

@Composable
private fun Small(a: AccountView, modifier: Modifier = Modifier) = Row(modifier, verticalAlignment = Alignment.CenterVertically) {
    val q = a.main
    Gauge(q?.left, q?.mood ?: Mood.OK, a.glyph, faded = a.faded)
    Column(Modifier.padding(start = 12.dp)) {
        T(q?.percent ?: a.money.orEmpty(), 18.sp, color = if (a.faded) tones.text2 else tones.text, weight = 600, maxLines = 1)
        T(a.short ?: a.title, 13.sp, color = tones.text2, maxLines = 1)
    }
}

/** 插着电没有。 */
@Composable
private fun plugged(): Boolean {
    if (LocalInspectionMode.current) return true
    val context = LocalContext.current
    fun of(i: Intent?) = (i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
    var on by remember { mutableStateOf(false) }
    DisposableEffect(context) {
        val hear = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { on = of(i) } }
        on = of(context.registerReceiver(hear, IntentFilter(Intent.ACTION_BATTERY_CHANGED)))
        onDispose { context.unregisterReceiver(hear) }
    }
    return on
}

private tailrec fun Context.activity(): Activity? = this as? Activity ?: (this as? ContextWrapper)?.baseContext?.activity()
