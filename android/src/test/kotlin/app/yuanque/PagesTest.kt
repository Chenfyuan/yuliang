package app.yuanque

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.navigation3.runtime.rememberNavBackStack
import app.yuanque.ui.Deeds
import app.yuanque.ui.Home
import app.yuanque.ui.Shell
import app.yuanque.ui.YuanqueTheme
import app.yuanque.words.LocalWording
import app.yuliang.words.Wording
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** 把每个页面画出来存成图，人来对照设计；这里只查没有崩、没有空白。 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36], qualifiers = "zh-rCN-w412dp-h892dp-xhdpi")
class PagesTest {
    private val out = File("build/shots").apply { mkdirs() }

    private fun shot(page: String, name: String, dark: Boolean = false, say: Wording = Wording.ZH) {
        val (shot, tab, path) = Previews.of(page)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.enableEdgeToEdge()
        activity.setContent {
            CompositionLocalProvider(LocalWording provides say) { YuanqueTheme(dark, false) { Shell(Previews.scene(shot, say), object : Deeds {}, rememberNavBackStack(Home, *path.toTypedArray()), tab) } }
        }
        repeat(20) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)) }
        val view = activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        File(out, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("$name 是空白的", (0 until bitmap.width step 7).any { x -> (0 until bitmap.height step 7).any { y -> bitmap.getPixel(x, y) != bitmap.getPixel(3, bitmap.height / 2) } })
    }

    @Test fun light() = Previews.names.forEach { shot(it, it) }

    @Test fun dark() = Previews.names.forEach { shot(it, "$it-dark", true) }

    @Test fun english() = Previews.names.forEach { shot(it, "$it-en", say = Wording.EN) }

    /** 字放到最大也不能崩，英文又更长。 */
    @Test @Config(fontScale = 2f) fun large() = Previews.names.forEach { shot(it, "$it-large", say = Wording.EN) }

    @Test @Config(qualifiers = "zh-rCN-w915dp-h412dp-land-xhdpi") fun wide() = Previews.names.forEach { shot(it, "$it-wide") }
}
