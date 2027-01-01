package app.yuanque.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.yuanque.App
import app.yuanque.R
import app.yuanque.clearBars
import app.yuanque.ui.Entry
import app.yuanque.ui.Gauge
import app.yuanque.ui.Glyph
import app.yuanque.ui.Group
import app.yuanque.ui.Next
import app.yuanque.ui.Page
import app.yuanque.ui.PageTitle
import app.yuanque.ui.YuanqueTheme
import app.yuanque.ui.tones
import app.yuanque.view.Look
import app.yuanque.view.Mood
import app.yuanque.words.A
import app.yuanque.words.LocalWording
import app.yuanque.words.Tongue
import app.yuanque.words.say
import app.yuanque.words.wordingOf
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.time.Clock

/** 放“一个账户”小组件时选看哪个。不选也行，默认跟着最近在用的走。 */
class PickActivity : ComponentActivity() {
    private val id by lazy { intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID) }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        applyOverrideConfiguration(Configuration().apply { fontScale = 0f; setLocale(Locale.forLanguageTag(Tongue.tag(base))) })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 直接按返回就是用默认的，小组件照样留下
        setResult(Activity.RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }
        enableEdgeToEdge()
        val app = App.of(this)
        setContent {
            val shot by produceState(app.hub.state.value) { value = app.hub.ready() }
            val s = shot ?: return@setContent
            val dark = when (s.settings.look) { Look.SYSTEM -> isSystemInDarkTheme(); Look.LIGHT -> false; Look.DARK -> true }
            LaunchedEffect(dark) { clearBars(dark) }
            CompositionLocalProvider(LocalWording provides wordingOf(this)) {
                YuanqueTheme(dark, s.settings.wallpaper) {
                    Box(Modifier.fillMaxSize().background(tones.page)) {
                        Page(WindowInsets.safeDrawing.asPaddingValues()) {
                            PageTitle(say(A.WIDGET_PICK))
                            val auto: @Composable () -> Unit = { Entry(say(A.WIDGET_AUTO), say(A.WIDGET_AUTO_NOTE), lead = { Glyph(R.drawable.g_refresh, tones.accent, 20.dp) }, onClick = { pick(null) }) { Next() } }
                            Group(listOf(auto) + app.maker().board(s, Clock.System.now()).accounts.map { a ->
                                @Composable { Entry(a.title, a.note, a.faded, lead = { Gauge(a.main?.left, a.main?.mood ?: Mood.OK, a.glyph, faded = a.faded) }, onClick = { pick(a.id) }) { Next() } }
                            })
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                }
            }
        }
    }

    private fun pick(account: String?) {
        lifecycleScope.launch {
            val glance = GlanceAppWidgetManager(this@PickActivity).getGlanceIdBy(id)
            updateAppWidgetState(this@PickActivity, glance) { if (account == null) it.remove(Widget.ACCOUNT) else it[Widget.ACCOUNT] = account }
            OneWidget().update(this@PickActivity, glance)
            finish()
        }
    }
}
