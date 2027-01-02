package app.yuanque

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import app.yuanque.data.Call
import app.yuanque.data.Backup
import app.yuanque.data.Door
import app.yuanque.data.Gate
import app.yuanque.data.Haul
import app.yuanque.data.Hub
import app.yuanque.data.KeystoreVault
import app.yuanque.data.Lapse
import app.yuanque.data.Phone
import app.yuanque.data.Sealed
import app.yuanque.data.SealedException
import app.yuanque.data.Snapshot
import app.yuanque.data.Stage
import app.yuanque.data.Store
import app.yuanque.data.Visits
import app.yuanque.data.named
import app.yuanque.live.Bells
import app.yuanque.live.LoginKeeper
import app.yuanque.live.Notices
import app.yuanque.live.QuotaTile
import app.yuanque.live.Shortcuts
import app.yuanque.live.SyncWorker
import app.yuanque.view.Maker
import app.yuanque.widget.Widget
import app.yuanque.words.wordingOf
import app.yuliang.model.Account
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.engine.okhttp.OkHttpConfig
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.time.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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

    private val hauling = MutableStateFlow<Haul>(Haul.Idle)
    val haul: StateFlow<Haul> get() = hauling
    private var carrying: Job? = null
    /** 加密好、还没存出去的那一份，或者选好、还没解开的那一份。都是加密的。 */
    private var sealed: String? = null

    fun haulOver() { carrying?.cancel(); sealed = null; hauling.value = Haul.Idle }

    fun pack(password: String) = carry {
        hauling.value = Haul.Busy
        sealed = Backup.seal(hub.pack(), password)
        hauling.value = Haul.Packed
    }

    /** 用户选好了存到哪；没选就是空的，回到填密码那一步。 */
    fun place(to: Uri?) = carry {
        val text = sealed
        sealed = null
        if (to == null || text == null) { hauling.value = Haul.Idle; return@carry }
        val done = runCatching { contentResolver.openOutputStream(to, "wt")!!.bufferedWriter().use { it.write(text) } }.isSuccess
        hauling.value = if (done) Haul.Saved else Haul.Failed(Lapse.UNSAVED)
    }

    fun picked(from: Uri?) = carry {
        if (from == null) return@carry
        val name = runCatching { contentResolver.query(from, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull() ?: from.lastPathSegment.orEmpty()
        val text = runCatching { contentResolver.openInputStream(from)!!.use { stream ->
            // 选错了文件，可能是个几个 G 的视频，读到上限就停
            val some = ByteArrayOutputStream(); val part = ByteArray(1 shl 16)
            while (some.size() <= Backup.LARGEST) { val n = stream.read(part); if (n < 0) break; some.write(part, 0, n) }
            if (some.size() > Backup.LARGEST) "" else some.toString("UTF-8")
        } }.getOrNull()
        hauling.value = if (text == null) Haul.Failed(Lapse.UNREAD) else try { Backup.check(text); sealed = text; Haul.Picked(name) } catch (e: SealedException) { Haul.Failed(lapse(e)) }
    }

    fun unpack(password: String) = carry {
        val file = when (val h = hauling.value) { is Haul.Picked -> h.file; is Haul.Failed -> h.file; else -> null }
        val text = sealed ?: return@carry
        hauling.value = Haul.Busy
        hauling.value = try {
            val result = hub.unpack(Backup.open(text, password))
            if (result.vault) { sealed = null; Haul.Back(result) } else Haul.Failed(Lapse.VAULT, file)
        } catch (e: SealedException) { Haul.Failed(lapse(e), file) }
        // 账户都回来了，马上查一遍新的数
        if (hauling.value is Haul.Back) hub.sync(all = true)
    }

    private fun lapse(e: SealedException) = when (e.why) { Sealed.STRANGE -> Lapse.STRANGE; Sealed.NEWER -> Lapse.NEWER; Sealed.LOCKED -> Lapse.LOCKED }

    private fun carry(block: suspend () -> Unit) { carrying?.cancel(); carrying = scope.launch { block() } }

    override fun onCreate() {
        super.onCreate()
        Notices.channels(this)
        SyncWorker.schedule(this)
        scope.launch { runCatching { Widget.publish(this@App) } }
    }

    /** 开了“打开要验指纹”以后，现在能不能看。 */
    val gate = Gate(SystemClock::elapsedRealtime)

    /** 给小组件、通知、快捷设置和屏保用的。语言随时可能在系统设置里换掉，所以每次现拿。 */
    fun maker(): Maker = Maker(wordingOf(this), outside = true)

    /** 数据变了：提醒、倒计时、小组件、快捷设置一起更新，再定好下一次醒来的时间。 */
    private suspend fun spread(s: Snapshot, calls: List<Call>) {
        val now = Clock.System.now()
        // 语言可能换过了，系统设置里的通知类别名跟着换
        Notices.channels(this)
        Notices.call(this, s, calls, now)
        Notices.live(this, s, now)
        Widget.refresh(this)
        QuotaTile.refresh(this)
        Shortcuts.set(this, s)
        Bells.set(this, s, now)
    }

    companion object {
        fun of(context: Context): App = context.applicationContext as App
    }
}
