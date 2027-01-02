package app.yuanque

import android.Manifest
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.PowerManager
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import app.yuanque.data.Snapshot
import app.yuanque.data.Table
import app.yuanque.pair.PairLink
import app.yuanque.ui.Add
import app.yuanque.ui.DeskPlace
import app.yuanque.ui.Home
import app.yuanque.ui.Linking
import app.yuanque.ui.LockPage
import app.yuanque.ui.OneAccount
import app.yuanque.ui.Scene
import app.yuanque.ui.Shell
import app.yuanque.ui.YuanqueTheme
import app.yuanque.view.Look
import app.yuanque.view.Maker
import app.yuanque.words.A
import app.yuanque.words.LocalWording
import app.yuanque.words.Tongue
import app.yuanque.words.wordingOf
import java.util.Locale
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

class MainActivity : ComponentActivity() {
    private val asked = mutableStateOf<NavKey?>(null)
    /** 长按图标点了“刷新”的时刻。 */
    private val nudged = mutableLongStateOf(0)
    private val blocked = mutableStateOf(false)
    /** 系统会为了省电推迟后台的事。 */
    private val napping = mutableStateOf(false)
    /** 用户选好的存表格的地方，没选就是空的。 */
    private val place = registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { if (it != null) write(it) }
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { look() }
    private val backup = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { App.of(this).place(it) }
    private val restore = registerForActivityResult(ActivityResultContracts.OpenDocument()) { App.of(this).picked(it) }
    /** 安卓 9 和更早的系统，用锁屏那一页来验。 */
    private val credential = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> passing.also { passing = null }?.takeIf { r.resultCode == RESULT_OK }?.invoke() }
    private var passing: (() -> Unit)? = null
    /** 手机自己设了指纹或者锁屏密码。 */
    private val secure = mutableStateOf(true)

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        // 只换语言，别的都跟着系统；字号写 0 是“不改”的意思
        applyOverrideConfiguration(Configuration().apply { fontScale = 0f; setLocale(Locale.forLanguageTag(Tongue.tag(base))) })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        clearBars(night)
        if (savedInstanceState == null) open(intent)
        val say = wordingOf(this)
        val maker = Maker(say)
        val model = Model(this, say)
        val version = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
        val tongue = Tongue.chosen(this)
        val app = App.of(this)
        lifecycleScope.launch {
            // 打开着就每分钟拿一次
            repeatOnLifecycle(Lifecycle.State.STARTED) { while (true) { app.hub.sync(calm = true); app.hub.news(); delay(1.minutes) } }
        }
        setContent {
            val shot by app.hub.state.collectAsStateWithLifecycle()
            val s = shot ?: return@setContent
            val dark = when (s.settings.look) { Look.SYSTEM -> isSystemInDarkTheme(); Look.LIGHT -> false; Look.DARK -> true }
            LaunchedEffect(dark) { clearBars(dark) }
            LaunchedEffect(s.settings.lock) { cover(s.settings.lock) }
            val open by app.gate.open.collectAsStateWithLifecycle()
            val room = rememberSaveableStateHolder()
            CompositionLocalProvider(LocalWording provides say) {
                YuanqueTheme(dark, s.settings.wallpaper) {
                    // 在外面就先量好状态栏和导航栏有多高，验过以后页面一出来就在对的地方，不会先顶到边上再跳一下
                    val bars = WindowInsets.safeDrawing
                    // 锁着时里面的页面整个不画，走到哪一页先记着，验过了再回来
                    if (s.settings.lock && secure.value && !open) { LockPage(bars) { verify(say[A.LOCK_ASK], "") { app.gate.pass() } }; return@YuanqueTheme }
                    room.SaveableStateProvider("in") {
                        val tick by clock()
                        // 数据一变也要重看时间：不然刚读到的数比上一次看的时间还新，会当成没有，刚加的账户要过半分钟才有数字
                        val now = remember(s, tick) { Clock.System.now() }
                        // 从二维码、通知或小组件点进来的，一打开就在那一页，不先闪一下首页
                        val first = remember { asked.value.also { asked.value = null } }
                        val stack = rememberNavBackStack(*listOfNotNull(Home, first.takeIf { it != Home }).toTypedArray())
                        // 锁上以前走到过别的页面的，记着的是那一页，要换成这次点的
                        remember { if (first != null && stack.last() != first) stack.lead(first) }
                        Shell(remember(s, now, blocked.value, napping.value, secure.value) { Scene(s, maker, now, version, blocked.value, tongue, napping.value, app.visits::all, secure = secure.value) }, model, stack, nudge = nudged.longValue)
                        LaunchedEffect(asked.value) {
                            val key = asked.value ?: return@LaunchedEffect
                            asked.value = null
                            stack.lead(key)
                        }
                        // 加了账户以后才问要不要通知，这时候用户知道通知是干什么的
                        LaunchedEffect(worth(s)) { if (worth(s)) askNotifications() }
                    }
                }
            }
        }
    }

    /** 不管走到哪，直接去 [key]，返回就是首页。 */
    private fun NavBackStack<NavKey>.lead(key: NavKey) {
        while (size > 1) removeAt(lastIndex)
        if (key != Home) add(key)
    }

    private fun worth(s: Snapshot) = s.working && s.settings.alerts

    /** “还能用多久”是一直在变的，开着时每半分钟重算一遍。 */
    @Composable
    private fun clock() = LocalLifecycleOwner.current.lifecycle.let { life ->
        produceState(Clock.System.now()) { life.repeatOnLifecycle(Lifecycle.State.STARTED) { while (true) { value = Clock.System.now(); delay(30.seconds) } } }
    }

    override fun onStart() { super.onStart(); secure.value = guard.isDeviceSecure; App.of(this).gate.back() }
    override fun onStop() { if (!isChangingConfigurations) App.of(this).gate.leave(); super.onStop() }
    override fun onResume() { super.onResume(); look() }

    private val guard: KeyguardManager get() = getSystemService(KeyguardManager::class.java)

    /** 锁了圆缺的，最近任务里不留画面。 */
    private fun cover(on: Boolean) {
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!on)
        else if (on) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    /** 请系统验一次指纹、人脸或者锁屏密码，成了才做 [then]。手机没设锁屏密码的没法验，直接做。 */
    fun verify(title: String, note: String, then: () -> Unit) {
        if (!guard.isDeviceSecure) return then()
        if (Build.VERSION.SDK_INT < 29) {
            passing = then
            @Suppress("DEPRECATION") credential.launch(guard.createConfirmDeviceCredentialIntent(title, note))
            return
        }
        val prompt = BiometricPrompt.Builder(this).setTitle(title).apply { if (note.isNotEmpty()) setSubtitle(note) }
        if (Build.VERSION.SDK_INT >= 30) prompt.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
        else @Suppress("DEPRECATION") prompt.setDeviceCredentialAllowed(true)
        // 取消、认不出来都不用管，页面上还有按钮
        prompt.build().authenticate(CancellationSignal(), mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = then()
        })
    }

    fun placeBackup() {
        val name = wordingOf(this)[A.BACKUP_FILE] + " " + today() + ".yuanque"
        runCatching { backup.launch(name) }.onFailure { App.of(this).place(null); tell(wordingOf(this)[A.EXPORT_FAILED]) }
    }

    // 各家文件管理器认不出这种文件是什么类型，所以什么都让选，选错了再说
    fun pickBackup() { runCatching { restore.launch(arrayOf("*/*")) }.onFailure { tell(wordingOf(this)[A.RESTORE_UNREAD]) } }

    private fun today() = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date

    private fun look() {
        blocked.value = !NotificationManagerCompat.from(this).areNotificationsEnabled()
        napping.value = !getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
    }

    /** 只自动问一次，拒绝了就在设置页留一行说明。 */
    fun askNotifications() {
        if (Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        val saved = getSharedPreferences("asked", MODE_PRIVATE)
        if (saved.getBoolean("notifications", false)) return
        saved.edit().putBoolean("notifications", true).apply()
        permission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    fun export() {
        val name = wordingOf(this)[A.EXPORT_FILE] + " " + today() + ".csv"
        runCatching { place.launch(name) }.onFailure { tell(wordingOf(this)[A.EXPORT_FAILED]) }
    }

    private fun write(to: Uri) {
        val app = App.of(this)
        val say = wordingOf(this)
        app.scope.launch {
            val rows = app.hub.past()
            val done = runCatching { app.contentResolver.openOutputStream(to, "wt")!!.bufferedWriter().use { it.write(Table(say).of(rows)) } }.isSuccess
            withContext(Dispatchers.Main) { tell(if (done) say.count(A.EXPORT_DONE, rows.size) else say[A.EXPORT_FAILED]) }
        }
    }

    fun tell(text: String) = Toast.makeText(applicationContext, text, Toast.LENGTH_LONG).show()

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); open(intent) }

    private fun open(intent: Intent) {
        val link = intent.dataString?.let(PairLink::parse)
        val account = intent.getStringExtra(ACCOUNT)
        // 点的是通知上的“打开”，系统不会自己把那条收起来
        intent.getStringExtra(NOTE)?.let { NotificationManagerCompat.from(this).cancel(it, 0) }
        asked.value = when {
            link != null -> Linking(link.code, link.name, link.at, true, link.print)
            account != null -> OneAccount(account)
            intent.action == REFRESH -> Home.also { nudged.longValue = Clock.System.now().toEpochMilliseconds() }
            intent.action == ADD -> Add
            intent.action == DESK -> DeskPlace
            else -> return
        }
    }

    companion object {
        const val ACCOUNT = "account"
        /** 从哪条通知点进来的。 */
        const val NOTE = "note"
        /** 长按图标出来的几样。 */
        const val REFRESH = "app.yuanque.REFRESH"
        const val ADD = "app.yuanque.ADD"
        const val DESK = "app.yuanque.DESK"

        fun intent(context: Context, account: String? = null): Intent =
            Intent(context, MainActivity::class.java).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK).also { if (account != null) it.putExtra(ACCOUNT, account) }
    }
}

internal val ComponentActivity.night: Boolean get() = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

/** 状态栏和导航栏都透明。不用 auto，它会让系统在三个按钮的导航栏后面垫一块白的。 */
internal fun ComponentActivity.clearBars(dark: Boolean) = (if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)).let { enableEdgeToEdge(it, it) }
