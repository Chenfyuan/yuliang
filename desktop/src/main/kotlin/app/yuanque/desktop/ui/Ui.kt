package app.yuanque.desktop.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.yuanque.desktop.host.AppState
import app.yuanque.desktop.host.Config
import app.yuanque.desktop.host.Engine
import app.yuanque.desktop.host.Fix
import app.yuanque.desktop.host.FixKind
import app.yuanque.desktop.host.LocalAccount
import app.yuanque.desktop.host.Phone
import app.yuliang.forecast.UsageRange
import app.yuliang.model.Account
import app.yuliang.model.Ledger
import app.yuliang.model.Line
import app.yuliang.model.Provider
import app.yuliang.model.SampleData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Instant

sealed interface Page {
    data object Overview : Page
    data object Usage : Page
    data object Add : Page
    data class Of(val account: Account) : Page
}

/** 盖在窗口上的对话框。 */
sealed interface Sheet {
    data object Preferences : Sheet
    data object Server : Sheet
    data object Phones : Sheet
    data class Unpair(val phone: Phone) : Sheet
    /** [login] 是正在再登录的那个账户。 */
    data class Repair(val fix: Fix, val login: LocalAccount? = null) : Sheet
    data class Key(val provider: Provider, val existing: LocalAccount? = null) : Sheet
    data class Name(val account: LocalAccount) : Sheet
    data class Join(val provider: Provider) : Sheet
    data class Folder(val provider: Provider) : Sheet
    data class Remove(val account: LocalAccount) : Sheet
}

/** 再登录一个账号，登录在另一个窗口里进行。 */
sealed interface Joining {
    data class Waiting(val account: LocalAccount) : Joining
    data class Done(val account: Account) : Joining
    data object Failed : Joining
}

/** 系统那边的事：终端、剪贴板、浏览器、开机启动。 */
interface Desk {
    /** 有没有托盘能放图标。原版 GNOME 没有。 */
    val hasTray: Boolean
    /** 空的是说这种运行方式设不了开机启动。 */
    val startup: Boolean?
    fun setStartup(on: Boolean)
    /** 打开终端运行。返回 false 是没找到终端。 */
    fun run(fix: Fix): Boolean
    fun copy(text: String)
    fun browse(address: String)
    fun openFolder()
    fun quit()
}

/** 界面上现在在看什么。数据在 [Engine] 里。 */
class Ui(val engine: Engine, val desk: Desk, private val scope: CoroutineScope) {
    var page: Page by mutableStateOf(Page.Overview)
        private set
    var sheet: Sheet? by mutableStateOf(null)
    /** 窄窗口里，侧栏是点开才出来的。 */
    var drawer by mutableStateOf(false)
    /** 正在看示例数据。 */
    var sample by mutableStateOf(false)
        private set
    var range by mutableStateOf(UsageRange.WEEK)
    var joining: Joining? by mutableStateOf(null)
    private var wait: Job? = null

    fun go(to: Page) { page = to; drawer = false; sheet = null }

    fun showSample(on: Boolean) { sample = on; go(Page.Overview) }

    fun welcomed() { engine.configure { it.copy(welcomed = true) }; go(Page.Overview) }

    fun configure(change: (Config) -> Config) = engine.configure(change)

    /** 点了一个“差一步”的按钮。 */
    fun repair(fix: Fix?, account: LocalAccount? = null) {
        if (fix == null) return engine.refresh()
        sheet = if (fix.kind == FixKind.KEY) Sheet.Key(fix.provider, account) else Sheet.Repair(fix)
    }

    /** 起好名字，下一步去登录。没装官方程序时返回 false。 */
    suspend fun join(provider: Provider, name: String): Boolean {
        val (account, fix) = withContext(Dispatchers.IO) { engine.prepare(provider, name) } ?: return false
        sheet = Sheet.Repair(fix, account)
        return true
    }

    /** 说明看完了，[opened] 是登录的窗口打开了，或者至少复制了命令。 */
    fun repaired(of: Sheet.Repair, opened: Boolean) {
        sheet = null
        val login = of.login
        if (opened) engine.expect()
        if (login == null) return
        if (!opened) { scope.launch(Dispatchers.IO) { engine.abandon(login) }; return }
        joining = Joining.Waiting(login)
        wait = scope.launch {
            val done = try { engine.awaitLogin(login) } finally { withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { engine.abandon(login) } }
            joining = if (done) Joining.Done(login.account) else Joining.Failed
        }
    }

    /** 按 Esc 或点叉关掉对话框。 */
    fun dismiss() { (sheet as? Sheet.Repair)?.let { repaired(it, false) } ?: run { sheet = null } }

    fun stopJoining() { wait?.cancel(); joining = null }

    fun remove(account: LocalAccount) {
        go(Page.Overview)
        scope.launch { engine.remove(account.id) }
    }

    /** 改了名字，正看着的这一页也换成新名字的。 */
    fun rename(account: LocalAccount, name: String) {
        engine.rename(account.id, name)
        sheet = null
        if (page == Page.Of(account.account)) engine.state.value.config.accounts.firstOrNull { it.id == account.id }?.let { page = Page.Of(it.account) }
    }

    companion object {
        /** 示例数据拼成的一份，不存盘，也不和真的混在一起。 */
        fun sample(now: Instant, config: Config): AppState {
            val accounts = listOf(Provider.CLAUDE_CODE, Provider.CODEX, Provider.KIRO, Provider.OPENROUTER, Provider.DEEPSEEK).map { Account(it) }
            return AppState(
                config.copy(accounts = accounts.map { LocalAccount("sample-${it.provider.name}", it.provider) }, hidden = emptyList()),
                Ledger(accounts.map { Line(it, listOf("sample-${it.provider.name}"), SampleData.plans[it], null, null) }, SampleData.history(now), SampleData.usage(now), SampleData.ranOut(now)),
            )
        }
    }
}
