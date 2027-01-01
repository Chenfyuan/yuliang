package app.yuliang.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.compose

import app.yuliang.model.Reading
import app.yuliang.model.SampleData
import app.yuliang.model.Source
import app.yuliang.net.wireJson
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.ListSerializer
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import kotlin.time.Clock

/** 真机上 WorkManager 由系统先初始化好，测试环境里要自己来。 */
class TestApp : App() {
    override fun onCreate() {
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(this)
        super.onCreate()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [35], qualifiers = "zh-rCN-w390dp-h800dp-xhdpi")
class ScreenTest {
    private val app get() = org.robolectric.RuntimeEnvironment.getApplication() as App
    private val out = File("build/shots").apply { mkdirs() }

    @Before fun seed() {
        val readings = SampleData.history(Clock.System.now()).map { it.copy(source = Source.CODEX_APP_SERVER) }
        File(app.filesDir, "history.json").writeText(wireJson.encodeToString(ListSerializer(Reading.serializer()), readings))
    }

    private fun save(view: View, name: String) {
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        File(out, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("$name 是空白的", (0 until bitmap.width step 7).any { x -> (0 until bitmap.height step 7).any { y -> bitmap.getPixel(x, y) != bitmap.getPixel(bitmap.width / 2, bitmap.height - 3) } })
    }

    private fun activity(name: String) {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        repeat(20) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)) }
        save(activity.window.decorView, name)
    }

    @Test fun phoneLight() = activity("phone-light")
    @Test @Config(qualifiers = "+night") fun phoneDark() = activity("phone-dark")
    @Test @Config(qualifiers = "+w800dp-h500dp-land") fun tablet() = activity("phone-wide")

    private fun texts(v: View): List<String> = when (v) {
        is TextView -> listOf(v.text.toString())
        is android.view.ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun widget(compact: Boolean, w: Int, h: Int, name: String): List<String> {
        val views = runBlocking { QuotaWidget(compact).compose(app, size = DpSize(w.dp, h.dp)) }
        val host = FrameLayout(app)
        host.addView(views.apply(app, host))
        val d = app.resources.displayMetrics.density
        host.measure(View.MeasureSpec.makeMeasureSpec((w * d).toInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec((h * d).toInt(), View.MeasureSpec.EXACTLY))
        host.layout(0, 0, host.measuredWidth, host.measuredHeight)
        save(host, name)
        return texts(host)
    }

    @Test fun smallWidget() { assertTrue(widget(true, 160, 160, "widget-small").any { it.startsWith("用完，还剩 2") }) }
    @Test fun wideWidget() { assertTrue(widget(false, 340, 150, "widget-wide").containsAll(listOf("Claude", "Codex", "Kiro", "64%", "41%"))) }
    @Test @Config(qualifiers = "+night") fun smallWidgetDark() { widget(true, 160, 160, "widget-small-dark") }
    @Test @Config(qualifiers = "+night") fun wideWidgetDark() { widget(false, 340, 150, "widget-wide-dark") }
}
