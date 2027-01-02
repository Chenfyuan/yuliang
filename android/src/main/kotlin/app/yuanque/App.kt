package app.yuanque

import android.app.Application
import android.content.Context
import app.yuanque.data.Call
import app.yuanque.data.Door
import app.yuanque.data.Hub
import app.yuanque.data.KeystoreVault
import app.yuanque.data.Phone
import app.yuanque.data.Snapshot
import app.yuanque.data.Stage
import app.yuanque.data.Store
import app.yuanque.data.Visits
import app.yuanque.data.named
import app.yuanque.live.Bells
import app.yuanque.live.LoginKeeper
import app.yuanque.live.Notices
import app.yuanque.live.QuotaTile
import app.yuanque.live.SyncWorker
import app.yuanque.view.Maker
import app.yuanque.widget.Widget
import app.yuanque.words.wordingOf
import app.yuliang.model.Account
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.engine.okhttp.OkHttpConfig
import java.io.File
import kotlin.time.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

open class App : Application() {
    /** 页面关掉以后，点过的开关、正在存的 Key 也要做完。 */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    /** 联网记录，不进备份。 */
    val visits: Visits by lazy { Visits(File(noBackupFilesDir, "visits.log")) }
    val hub: Hub by lazy { Hub(Store(File(filesDir, "data"), KeystoreVault), http(), Phone.Real(this), visits, http(true)).also { it.onChange = ::spread } }

    /** 调试包里可以换成假的回答，见 DebugApp。 */
    protected open fun http(strict: Boolean = false): HttpClient = HttpClient(OkHttp) { named(visits); once(strict) }

    /** 换登录令牌的请求只能发一次：对方收到了、我们没等到回信时，悄悄重发会让整个登录作废。 */
    protected fun HttpClientConfig<OkHttpConfig>.once(strict: Boolean) { if (strict) engine { config { retryOnConnectionFailure(false) } } }

    private var login: Job? = null

    /** 网页登录在这里等，页面转屏、退到后台都不断。 */
    fun login(door: Door, name: String?, replacing: Account?, page: (Boolean) -> String, onDone: () -> Unit) {
        login?.cancel()
        login = scope.launch {
            val keep = launch { hub.stage.first { it is Stage.Waiting }; LoginKeeper.start(this@App, wordingOf(this@App).name(door.provider)) }
            try { hub.login(door, name, replacing, page) } finally { keep.cancel(); LoginKeeper.stop(this@App) }
            if (hub.stage.value is Stage.Done) onDone()
        }
    }

    fun forgetLogin() { login?.cancel(); login = null; hub.idle() }

    override fun onCreate() {
        super.onCreate()
        Notices.channels(this)
        SyncWorker.schedule(this)
        scope.launch { runCatching { Widget.publish(this@App) } }
    }

    /** 语言随时可能在系统设置里换掉，所以每次现拿。 */
    fun maker(): Maker = Maker(wordingOf(this))

    /** 数据变了：提醒、倒计时、小组件、快捷设置一起更新，再定好下一次醒来的时间。 */
    private suspend fun spread(s: Snapshot, calls: List<Call>) {
        val now = Clock.System.now()
        // 语言可能换过了，系统设置里的通知类别名跟着换
        Notices.channels(this)
        Notices.call(this, s, calls, now)
        Notices.live(this, s, now)
        Widget.refresh(this)
        QuotaTile.refresh(this)
        Bells.set(this, s, now)
    }

    companion object {
        fun of(context: Context): App = context.applicationContext as App
    }
}
