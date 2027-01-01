package app.yuanque

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.compose
import androidx.glance.appwidget.provideContent
import app.yuanque.data.Snapshot
import app.yuanque.view.Maker
import app.yuanque.view.WidgetFace
import app.yuanque.widget.AheadWidget
import app.yuanque.widget.AllWidget
import app.yuanque.widget.Frame
import app.yuanque.widget.Glimpse
import app.yuanque.widget.OneWidget
import app.yuanque.widget.Widget
import app.yuliang.words.Wording

/** 不用真的放到桌面，就把三种小组件按各个大小画在一页上。--es shot many --ei face 1 --ez small true */
@Composable
fun WidgetPreviews(intent: Intent, dark: Boolean, say: Wording) = key(intent) {
    val base = LocalContext.current
    val night = if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
    val context = base.createConfigurationContext(Configuration(base.resources.configuration).apply { uiMode = uiMode and Configuration.UI_MODE_NIGHT_MASK.inv() or night })
    val shot = Previews.of(intent.getStringExtra("shot") ?: "home").first
    val face = WidgetFace.entries[intent.getIntExtra("face", 0)]
    val wall = intent.getBooleanExtra("wall", false)
    val wallpaper = if (dark) listOf(Color(0xFF26303F), Color(0xFF4A3F55)) else listOf(Color(0xFF9DB9D6), Color(0xFFD9C3B4))

    @Composable fun Shown(widget: Widget, shot: Snapshot, width: Int, height: Int) = Show(widget, context, width, height) { Glimpse(Maker(say, Fakes.zone).board(shot, Fakes.now), face, wall, shot.fresh, say) }
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(wallpaper)).systemBarsPadding().padding(16.dp), Arrangement.spacedBy(16.dp)) {
        if (intent.getBooleanExtra("small", false)) {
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

@Composable
private fun Show(widget: Widget, context: Context, width: Int, height: Int, glimpse: () -> Glimpse) {
    val views = produceState<RemoteViews?>(null) {
        val g = glimpse()
        val stand = object : GlanceAppWidget() {
            override suspend fun provideGlance(context: Context, id: GlanceId) = provideContent { Frame(g) { widget.Example(g) } }
        }
        value = stand.compose(context, size = DpSize(width.dp, height.dp))
    }.value ?: return
    AndroidView({ FrameLayout(context).apply { addView(views.apply(context, this)) } }, Modifier.size(width.dp, height.dp))
}
