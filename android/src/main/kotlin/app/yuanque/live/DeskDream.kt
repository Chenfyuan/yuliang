package app.yuanque.live

import android.content.Context
import android.service.dreams.DreamService
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.yuanque.App
import app.yuanque.ui.Desk
import app.yuanque.ui.YuanqueTheme
import app.yuanque.words.LocalWording
import app.yuanque.words.Tongue
import app.yuanque.words.wordingOf
import kotlinx.coroutines.delay
import kotlinx.datetime.TimeZone
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** 系统的屏保：充电、放在底座上时自己出来，画的是桌边画面。点一下就退出。 */
class DeskDream : DreamService(), LifecycleOwner, SavedStateRegistryOwner {
    private val life = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = life
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry

    override fun attachBaseContext(base: Context) = super.attachBaseContext(Tongue.wrap(base))

    override fun onCreate() { super.onCreate(); saved.performRestore(null); life.currentState = Lifecycle.State.CREATED }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        isFullscreen = true
        val app = App.of(this)
        val say = wordingOf(this)
        val maker = app.maker()
        val zone = TimeZone.currentSystemDefault()
        setContentView(ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@DeskDream)
            setViewTreeSavedStateRegistryOwner(this@DeskDream)
            setContent {
                val shot by app.hub.state.collectAsState()
                // 屏保出来时圆缺可能没在运行，先把存着的读出来，再照常每分钟看看该不该查
                LaunchedEffect(Unit) { app.hub.ready(); while (true) { app.hub.sync(calm = true); delay(1.minutes) } }
                val now by produceState(Clock.System.now(), shot) { while (true) { value = Clock.System.now(); delay(30.seconds) } }
                val s = shot ?: return@setContent
                CompositionLocalProvider(LocalWording provides say) {
                    YuanqueTheme(dark = true, wallpaper = false) { Desk(remember(s, now) { maker.desk(s, maker.board(s, now), now) }, now, zone) }
                }
            }
        })
    }

    override fun onDreamingStarted() { super.onDreamingStarted(); life.currentState = Lifecycle.State.RESUMED }
    override fun onDreamingStopped() { life.currentState = Lifecycle.State.CREATED; super.onDreamingStopped() }
    override fun onDestroy() { life.currentState = Lifecycle.State.DESTROYED; super.onDestroy() }
}
