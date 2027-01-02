package app.yuanque

import android.app.Notification
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import app.yuanque.data.Call
import app.yuanque.data.Snapshot
import app.yuanque.live.Notices
import app.yuanque.view.Maker
import app.yuanque.view.WidgetFace
import app.yuanque.widget.AheadWidget
import app.yuanque.widget.AllWidget
import app.yuanque.widget.CardsWidget
import app.yuanque.widget.Wait
import app.yuanque.widget.Glimpse
import app.yuanque.widget.OneWidget
import app.yuanque.widget.Widget
import app.yuliang.forecast.Alert
import app.yuliang.forecast.AlertEngine
import app.yuliang.model.WindowKind
import app.yuliang.words.Wording
import kotlinx.coroutines.runBlocking

/** 不用真的放到桌面，就把几种小组件按各个大小画在一页上。--es shot many --ei face 1 --ez small true */
@Composable
fun WidgetPreviews(intent: Intent, dark: Boolean, say: Wording) = key(intent) {
    val context = LocalContext.current.inLight(dark)
    val shot = Previews.of(intent.getStringExtra("shot") ?: "home").first
    val face = WidgetFace.entries[intent.getIntExtra("face", 0)]
    val wall = intent.getBooleanExtra("wall", false)
    val wallpaper = if (dark) listOf(Color(0xFF26303F), Color(0xFF4A3F55)) else listOf(Color(0xFF9DB9D6), Color(0xFFD9C3B4))

    @Composable fun Shown(widget: Widget, shot: Snapshot, width: Int, height: Int) = Show(widget, context, width, height) { Glimpse(Maker(say, Fakes.zone).board(shot, Fakes.now), face, wall, shot.fresh, say) }
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(wallpaper)).systemBarsPadding().padding(16.dp), Arrangement.spacedBy(16.dp)) {
        if (intent.getBooleanExtra("cards", false)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) { Shown(CardsWidget(), shot, 180, 120); Shown(CardsWidget(), shot, 180, 180) }
            Shown(CardsWidget(), shot, 350, 200)
            Shown(CardsWidget(), shot, 370, 330)
        } else if (intent.getBooleanExtra("small", false)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) { Shown(OneWidget(), shot, 130, 120); Shown(AheadWidget(), shot, 200, 120) }
            Shown(AheadWidget(), shot, 260, 130)
            Shown(AllWidget(), shot, 260, 190)
            Shown(AheadWidget(), shot, 380, 210)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) { Shown(OneWidget(), shot, 165, 165); Shown(OneWidget(), Fakes.out, 165, 165) }
            Shown(AheadWidget(), shot, 350, 165)
            Shown(AllWidget(), shot, 350, 300)
        }
    }
}

private fun Context.inLight(dark: Boolean): Context {
    val night = if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
    return createConfigurationContext(Configuration(resources.configuration).apply { uiMode = uiMode and Configuration.UI_MODE_NIGHT_MASK.inv() or night })
}

/** 通知展开后的样子，用系统自己的版式画出来：每种提醒一条，倒计时三条。 */
@Composable
fun NotePreviews(intent: Intent, dark: Boolean, say: Wording) = key(intent) {
    val context = LocalContext.current.inLight(dark)
    val now = Fakes.now
    val notes = listOf(AlertEngine.SOON, AlertEngine.LOW, 100, AlertEngine.BACK).mapNotNull { level ->
        val s = if (level == 100) Fakes.out else Fakes.home
        val o = s.overview(now)
        val (t, w) = o.tools.firstNotNullOfOrNull { t -> t.windows.firstOrNull { it.kind == WindowKind.FIVE_HOUR }?.let { t to it } } ?: return@mapNotNull null
        Notices.note(context, s, Call.Near(Alert(t.owner.provider, w.kind, level, w.resetsAt, t.owner.name)), say, now)
    } + Fakes.calls.map { (s, c) -> Notices.note(context, s, c, say, now) } + listOf(Fakes.watching, Fakes.watchingOut, Fakes.watchingFine).mapNotNull { Notices.count(context, it, say, now) }
    Column(Modifier.fillMaxSize().background(if (dark) Color(0xFF1B1C20) else Color(0xFFE6E7EC)).verticalScroll(rememberScrollState()).systemBarsPadding().padding(12.dp), Arrangement.spacedBy(10.dp)) {
        notes.forEach { n ->
            AndroidView({ FrameLayout(context).apply { addView(Notification.Builder.recoverBuilder(context, n).createBigContentView().apply(context, this)) } }, Modifier.fillMaxWidth().background(if (dark) Color(0xFF2A2B30) else Color.White, RoundedCornerShape(24.dp)))
        }
    }
}

@OptIn(ExperimentalGlanceRemoteViewsApi::class)
@Composable
private fun Show(widget: Widget, context: Context, width: Int, height: Int, glimpse: () -> Glimpse) {
    // 当场画完，预览工具不等后台的活
    val views = remember {
        val g = glimpse()
        runBlocking { GlanceRemoteViews().compose(context, DpSize(width.dp, height.dp)) { if (g.empty) Wait(g) else widget.Example(g) }.remoteViews }
    }
    AndroidView({ FrameLayout(context).apply { addView(views.apply(context, this)) } }, Modifier.size(width.dp, height.dp))
}
