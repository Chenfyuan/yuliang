package app.yuanque

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import app.yuanque.data.Slip
import app.yuanque.data.Snapshot
import app.yuanque.ui.Renewing
import app.yuanque.ui.Restoring
import app.yuanque.ui.BackingUp
import app.yuanque.ui.Sorting
import app.yuanque.data.Restored
import app.yuanque.data.Lapse
import app.yuanque.data.Haul
import app.yuanque.data.Stage
import app.yuanque.ui.Add
import app.yuanque.ui.AlertsPage
import app.yuanque.ui.Deeds
import app.yuanque.ui.DeskPlace
import app.yuanque.ui.Endpoint
import app.yuanque.ui.FillKey
import app.yuanque.ui.Home
import app.yuanque.ui.Linking
import app.yuanque.ui.Network
import app.yuanque.ui.OneAccount
import app.yuanque.ui.Scan
import app.yuanque.ui.Scene
import app.yuanque.ui.Shell
import app.yuanque.ui.ToOfficial
import app.yuanque.ui.YuanqueTheme
import app.yuanque.view.Maker
import app.yuanque.words.LocalWording
import app.yuanque.words.Tongue
import app.yuliang.words.Language
import app.yuliang.words.Wording
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.flow.MutableStateFlow

/** 逐页对照用，只在调试包里：adb shell am start -n io.github.chenfyuan.yuanque/app.yuanque.PreviewActivity --es page account --es lang en --ez dark true */
class PreviewActivity : ComponentActivity() {
    private val asked = mutableStateOf<Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(null)
        asked.value = intent
        // --es pin One|Ahead|All：请桌面放一个小组件
        intent.getStringExtra("pin")?.let { getSystemService(AppWidgetManager::class.java).requestPinAppWidget(ComponentName(this, "app.yuanque.widget.${it}Receiver"), null, null) }
        setContent {
            val intent = asked.value ?: return@setContent
            val dark = intent.getBooleanExtra("dark", false)
            enableEdgeToEdge(if (dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0))
            val (shot, tab, path) = Previews.of(intent.getStringExtra("page") ?: "home")
            val say = Wording.of(Language.of(intent.getStringExtra("lang") ?: "zh"))
            if (intent.getStringExtra("page") == "widgets") { WidgetPreviews(intent, dark, say); return@setContent }
            if (intent.getStringExtra("page") == "notes") { NotePreviews(intent, dark, say); return@setContent }
            key(intent) {
                CompositionLocalProvider(LocalWording provides say) {
                    YuanqueTheme(dark, intent.getBooleanExtra("wall", false)) { Shell(Previews.scene(shot, say, intent.getIntExtra("later", 0), intent.getIntExtra("segment", 0)), Previews.deeds(intent.getStringExtra("page") ?: "home"), rememberNavBackStack(Home, *path.toTypedArray()), tab) }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); asked.value = intent }
}

object Previews {
    val names = listOf("home", "account", "usage", "add", "settings", "first", "claude", "codexOfficial", "copilot", "solo", "soloUsage", "soloMoney", "onlyMoney", "plans", "plansSettings", "spent", "share", "shareOver", "soloSettings", "alerts", "log", "mimo", "dead", "glm", "kimi", "tp", "switched", "offline", "out", "many", "money", "balance", "manual", "link", "key", "endpoint", "front10", "frontHard", "frontDue", "dueAccount", "renew", "renewNone")

    /** 页面名换成：看哪份数据、停在哪个标签、走到哪一页。 */
    fun of(page: String): Triple<Snapshot, Int, List<NavKey>> {
        fun at(vararg key: NavKey) = Triple(Fakes.home, 0, key.toList())
        return when (page) {
            "account" -> at(OneAccount("CLAUDE_CODE/"))
            "codex" -> at(OneAccount("CODEX/"))
            "balance" -> at(OneAccount("OPENROUTER/"))
            "trouble" -> Triple(Fakes.switched, 0, listOf(OneAccount("CLAUDE_CODE/")))
            "watching" -> Triple(Fakes.watching, 0, listOf(OneAccount("CLAUDE_CODE/")))
            "usage" -> Triple(Fakes.home, 1, emptyList())
            "settings" -> Triple(Fakes.home, 2, emptyList())
            "add" -> at(Add)
            "scan" -> at(Scan)
            "link" -> at(Linking("K7QMR2XW9D", "书房电脑", listOf("http://192.168.1.5:8787", "http://DESKTOP-ABC.local:8787"), true))
            "key" -> at(FillKey("MINIMAX"))
            "key2" -> at(FillKey("DEEPSEEK"))
            "copilot" -> Triple(Fakes.fresh, 0, listOf(FillKey("COPILOT")))
            "claude" -> Triple(Fakes.fresh, 0, listOf(ToOfficial("CLAUDE_CODE")))
            "codexOfficial" -> at(ToOfficial("CODEX"))
            "solo" -> Triple(Fakes.solo, 0, emptyList())
            "soloUsage" -> Triple(Fakes.solo, 1, emptyList())
            "soloMoney" -> Triple(Fakes.solo, 0, listOf(OneAccount("OPENROUTER/")))
            "onlyMoney" -> Triple(Fakes.onlyMoney, 0, emptyList())
            "plans" -> Triple(Fakes.plans, 0, emptyList())
            "plansSettings" -> Triple(Fakes.plans, 2, emptyList())
            "mimo" -> Triple(Fakes.plans, 0, listOf(OneAccount("MIMO/")))
            "dead" -> Triple(Fakes.plans, 0, listOf(OneAccount("DEEPSEEK/")))
            "relay" -> Triple(Fakes.fresh, 0, listOf(FillKey("NEW_API")))
            "nano" -> Triple(Fakes.fresh, 0, listOf(FillKey("NANO_GPT")))
            "apiyi" -> Triple(Fakes.fresh, 0, listOf(FillKey("APIYI")))
            "deep" -> Triple(Fakes.fresh, 0, listOf(FillKey("DEEPINFRA")))
            "step" -> Triple(Fakes.fresh, 0, listOf(FillKey("STEPFUN")))
            "vercel" -> Triple(Fakes.fresh, 0, listOf(FillKey("VERCEL")))
            "glm" -> Triple(Fakes.fresh, 0, listOf(FillKey("GLM")))
            "kimi" -> Triple(Fakes.fresh, 0, listOf(FillKey("KIMI_CODE")))
            "tp" -> Triple(Fakes.fresh, 0, listOf(FillKey("MIMO")))
            "spent" -> Triple(Fakes.spent, 0, emptyList())
            "share" -> Triple(Fakes.solo, 0, listOf(OneAccount("MINIMAX/")))
            "shareOver" -> Triple(Fakes.spent, 0, listOf(OneAccount("GLM/")))
            "soloSettings" -> Triple(Fakes.careful, 2, emptyList())
            "alerts" -> Triple(Fakes.careful, 2, listOf(AlertsPage))
            "log" -> Triple(Fakes.solo, 2, listOf(Network))
            "logEmpty" -> Triple(Fakes.fresh, 0, listOf(Network))
            "endpoint" -> at(Endpoint("server"))
            "login", "loginWait", "loginFail" -> Triple(Fakes.fresh, 0, listOf(FillKey("KILO")))
            "kiloSoon" -> Triple(Fakes.signed, 0, listOf(OneAccount("KILO/")))
            "kiloDead" -> Triple(Fakes.signedOut, 0, listOf(OneAccount("KILO/")))
            "desk" -> Triple(Fakes.solo, 0, listOf(DeskPlace))
            "deskOut" -> Triple(Fakes.out, 0, listOf(DeskPlace))
            "deskCalm" -> Triple(Fakes.plans, 0, listOf(DeskPlace))
            "deskMoney" -> Triple(Fakes.onlyMoney, 0, listOf(DeskPlace))
            "sorting" -> Triple(Fakes.solo.with(Fakes.solo.settings.copy(order = listOf("MINIMAX/", "DEEPSEEK/"))), 0, listOf(Sorting))
            "backup", "backupBusy", "backupDone" -> Triple(Fakes.home, 2, listOf(BackingUp))
            "restore", "restoreFile", "restoreWrong", "restoreDone" -> Triple(Fakes.fresh, 0, listOf(Restoring))
            "veil" -> Triple(Fakes.veiled, 0, emptyList())
            "veilMoney" -> Triple(Fakes.veiled, 0, listOf(OneAccount("DEEPSEEK/")))
            "veilUsage" -> Triple(Fakes.veiled, 1, emptyList())
            "veilSettings" -> Triple(Fakes.veiled, 2, emptyList())
            "news" -> Triple(Fakes.solo.with(Fakes.solo.settings.copy(newest = "2.1.0")), 0, emptyList())
            "first" -> Triple(Fakes.fresh, 0, emptyList())
            "example" -> Triple(Fakes.example, 0, emptyList())
            "switched" -> Triple(Fakes.switched, 0, emptyList())
            "offline" -> Triple(Fakes.offline, 0, emptyList())
            "out" -> Triple(Fakes.out, 0, emptyList())
            "many" -> Triple(Fakes.many, 0, emptyList())
            "money" -> Triple(Fakes.money, 0, emptyList())
            "front1" -> Triple(Fakes.front1, 0, emptyList())
            "front1calm" -> Triple(Fakes.front1calm, 0, emptyList())
            "front1money" -> Triple(Fakes.front1money, 0, emptyList())
            "front4" -> Triple(Fakes.front4, 0, emptyList())
            "front5" -> Triple(Fakes.front5, 0, emptyList())
            "front10" -> Triple(Fakes.front10, 0, emptyList())
            "frontHard" -> Triple(Fakes.frontHard, 0, emptyList())
            "frontDue" -> Triple(Fakes.frontDue, 0, emptyList())
            "renew" -> Triple(Fakes.frontDue, 0, listOf(Renewing("COPILOT/")))
            "renewOver" -> Triple(Fakes.frontDue, 0, listOf(Renewing("GLM/")))
            "renewFar" -> Triple(Fakes.frontDue, 0, listOf(Renewing("DEEPSEEK/")))
            "renewNone" -> Triple(Fakes.frontDue, 0, listOf(Renewing("OPENROUTER/")))
            "dueAccount" -> Triple(Fakes.frontDue, 0, listOf(OneAccount("COPILOT/")))
            "maxAccount" -> Triple(Fakes.frontDue, 0, listOf(OneAccount("MINIMAX/")))
            "glmAccount" -> Triple(Fakes.front10, 0, listOf(OneAccount("GLM/")))
            "frontVeil" -> Triple(Fakes.frontVeil, 0, emptyList())
            else -> at()
        }
    }

    fun scene(shot: Snapshot, say: Wording, later: Int = 0, segment: Int = 0) = Scene(shot, Maker(say, Fakes.zone), Fakes.now + later.minutes, "2.0.0", false, Tongue.SYSTEM, napping = shot === Fakes.plans, visits = { if (shot.fresh) emptyList() else Fakes.visits }, segment = segment, old = Fakes.past)

    /** 预览里点了没反应，只有走势读得到。 */
    fun deeds(page: String) = object : Deeds {
        override suspend fun past() = Fakes.past
        override val stage = MutableStateFlow(when (page) { "loginWait" -> Stage.Waiting("https://uts.kiloapps.io/authorize"); "loginFail" -> Stage.Failed(Slip.DENIED); else -> Stage.Idle })
        override val haul = MutableStateFlow(when (page) {
            "backupBusy" -> Haul.Busy; "backupDone" -> Haul.Saved
            "restoreFile" -> Haul.Picked("圆缺备份 2027-01-01.yuanque"); "restoreWrong" -> Haul.Failed(Lapse.LOCKED, "圆缺备份 2027-01-01.yuanque"); "restoreDone" -> Haul.Back(Restored(4, 1))
            else -> Haul.Idle
        })
    }
}
