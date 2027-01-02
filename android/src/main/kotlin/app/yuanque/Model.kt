package app.yuanque

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.PersistableBundle
import android.provider.Settings
import app.yuanque.data.Door
import app.yuanque.data.Fault
import app.yuanque.data.KeyResult
import app.yuanque.data.Lan
import app.yuanque.data.Newer
import app.yuanque.data.Renewal
import app.yuanque.data.Settings as Saved
import app.yuanque.data.Shelf
import app.yuanque.data.Tier
import app.yuanque.data.Watching
import app.yuanque.data.accountOf
import app.yuanque.data.key
import app.yuanque.live.Notices
import app.yuanque.pair.PairLink
import app.yuanque.ui.Deeds
import app.yuanque.view.Look
import app.yuanque.view.Maker
import app.yuanque.view.WidgetFace
import app.yuanque.words.A
import app.yuanque.words.Tongue
import app.yuanque.words.tight
import app.yuliang.model.Provider
import app.yuliang.model.Tracked
import app.yuliang.model.Trouble
import app.yuliang.net.YuliangApi
import app.yuliang.parse.Region
import app.yuliang.words.Wording
import kotlin.time.Clock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 界面上点一下之后真正发生的事。 */
class Model(private val page: MainActivity, private val say: Wording) : Deeds {
    private val app = App.of(page)
    private val hub = app.hub

    private fun edit(silent: Boolean = false, block: (Saved) -> Saved) { app.scope.launch { hub.edit(silent, block) } }
    private fun Set<String>.with(id: String, on: Boolean) = if (on) this + id else this - id

    override suspend fun refresh() = hub.sync(all = true)
    override fun sample(on: Boolean) { app.scope.launch { hub.sample(on) } }
    override fun mute(id: String, muted: Boolean) = edit { it.copy(muted = it.muted.with(id, muted)) }
    override fun hide(id: String, hidden: Boolean) = edit { it.copy(hidden = it.hidden.with(id, hidden)) }
    override fun alerts(on: Boolean) = edit { it.copy(alerts = on) }
    override fun back(on: Boolean) = edit { it.copy(back = on) }
    // 刚定好线就已经过线的，不马上弹
    override fun line(at: Int) = edit(true) { it.copy(line = Maker.LINES[at]) }
    override fun floor(id: String, at: Int) = edit(true) { it.copy(floors = if (at == 0) it.floors - id else it.floors + (id to Maker.floors(Provider.valueOf(id.substringBefore('/')))[at - 1])) }
    override fun renewal(id: String, renewal: Renewal?) {
        edit { it.copy(renewals = if (renewal == null) it.renewals - id else it.renewals + (id to renewal)) }
        if (renewal?.ahead != null) page.askNotifications()
    }
    override fun workdays(on: Boolean) = edit(true) { it.copy(workdays = on) }
    override fun spare(on: Boolean) = edit { it.copy(spare = on) }
    override fun today(on: Boolean) = edit { it.copy(today = on) }
    override fun money(on: Boolean) = edit { it.copy(money = on) }
    override fun quiet(on: Boolean) = edit { it.copy(quiet = on) }
    override fun quietFrom(at: Int) = edit { it.copy(quietFrom = Maker.FROM[at]) }
    override fun quietTo(at: Int) = edit { it.copy(quietTo = Maker.TO[at]) }
    override fun clearLog() { app.scope.launch { app.visits.clear(); hub.tick() } }
    override suspend fun past() = hub.past()
    override fun export() = page.export()
    override fun look(look: Look) = edit { it.copy(look = look) }
    override fun wallpaper(on: Boolean) = edit { it.copy(wallpaper = on) }
    override fun face(face: WidgetFace) = edit { it.copy(face = face) }

    override fun watch(id: String, on: Boolean) {
        app.scope.launch { watch(app, id, on) }
        if (on) page.askNotifications()
    }

    override fun remove(id: String) { accountOf(id)?.let { a -> app.scope.launch { if (!hub.leave(a)) withContext(Dispatchers.Main) { page.tell(say[A.LOGIN_LEFT, "name" to say.name(a.provider)].tight()) } } } }

    override val stage get() = hub.stage
    override fun login(service: String, account: String?, name: String) {
        val door = Door.of(Provider.valueOf(service)) ?: return
        app.login(door, Tracked.clean(name), account?.let(::accountOf), ::webPage) { account?.let { Notices.revived(app, it) } }
    }
    override fun forgetLogin() = app.forgetLogin()

    /** 浏览器里最后看到的那一页：登录成没成，和一个回圆缺的按钮。 */
    private fun webPage(done: Boolean): String {
        val (title, note) = if (done) say[A.LOGIN_WEB_DONE] to say[A.LOGIN_WEB_DONE_NOTE] else say[A.LOGIN_WEB_FAILED] to say[A.LOGIN_WEB_FAILED_NOTE]
        return """<!doctype html><html lang="${say.language.name.lowercase()}"><meta charset="utf-8"><meta name="viewport" content="width=device-width"><title>$title</title>
<style>:root{color-scheme:light dark}body{font:17px/1.5 system-ui,sans-serif;margin:0;min-height:90vh;display:grid;place-content:center;justify-items:start;padding:28px;gap:6px}h1{font-size:30px;font-weight:500;margin:0}p{margin:0 0 20px;opacity:.75}a{background:#36618e;color:#fff;text-decoration:none;padding:14px 26px;border-radius:99px}</style>
<h1>$title</h1><p>$note</p><a href="yuanque://back">${say[A.LOGIN_WEB_BACK]}</a></html>"""
    }
    override fun order(ids: List<String>) = edit(true) { it.copy(order = ids) }
    override fun veil(on: Boolean) = edit(true) { it.copy(veil = on) }
    override fun news(on: Boolean) { app.scope.launch { hub.edit(true) { it.copy(news = on) }; if (on) hub.news(force = true) } }
    override fun getNews() = open(Newer.PAGE)
    override fun passNews(version: String) = edit(true) { it.copy(passed = version) }
    override fun lock(on: Boolean) = page.verify(say[A.LOCK], say[if (on) A.LOCK_ASK_ON else A.LOCK_ASK_OFF]) { app.gate.pass(); edit(true) { it.copy(lock = on) } }
    override fun secure() { runCatching { page.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) }.onFailure { page.startActivity(Intent(Settings.ACTION_SETTINGS)) } }

    override val haul get() = app.haul
    // 备份里有 Key。手机没锁着、被别人拿到时，不能让人设个自己的密码就带走
    override fun pack(password: String) = page.verify(say[A.BACKUP], say[A.LOCK_ASK_BACKUP]) { app.pack(password) }
    override fun place() = page.placeBackup()
    override fun pick() = page.pickBackup()
    override fun unpack(password: String) = app.unpack(password)
    override fun haulOver() = app.haulOver()
    override fun copy(secret: String) {
        val clip = ClipData.newPlainText("", secret).apply { description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) } }
        page.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
        page.tell(say[A.BACKUP_COPIED])
    }

    override fun drop(endpoint: String) { app.scope.launch { hub.drop(endpoint) } }

    override fun language(tongue: Tongue) {
        if (Tongue.choose(page, tongue)) page.recreate()
        // 小组件、通知和快捷设置也马上换
        app.scope.launch { hub.tick() }
    }

    /** 系统自己弹一个“允许一直在后台运行吗”，点一下就好。有的手机没有这一页，就打开应用信息。 */
    override fun background() {
        edit { it.copy(askedBackground = true) }
        val here = Uri.parse("package:${page.packageName}")
        runCatching { page.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, here)) }
            .onFailure { runCatching { page.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, here)) } }
    }

    override fun noBackground() = edit { it.copy(askedBackground = true) }
    override fun unblock() = page.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, page.packageName))
    override fun about() = open(SOURCE)
    override fun dream() { runCatching { page.startActivity(Intent(Settings.ACTION_DREAM_SETTINGS)) }.onFailure { page.tell(say[A.DESK_DREAM_FAILED]) } }
    override fun open(page: String) { runCatching { this.page.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(page))) } }

    override suspend fun connect(link: PairLink): String? = hub.connect(link)?.let {
        // 局域网里扫了码还连不上，多半是这三件事之一
        if (it == Fault.UNREACHABLE && link.at.any(Lan::near)) say[A.LINK_CHECKS] else app.maker().fault(it, link.name ?: say[A.LINK_THIS_COMPUTER])
    }

    override suspend fun saveKey(service: String, account: String?, choice: Int, name: String, key: String, site: String): String? {
        val provider = Provider.valueOf(service)
        val regions = Shelf.regions(provider)
        val own = if (provider == Provider.NEW_API) Shelf.site(site) ?: return say[A.SITE_BAD] else null
        val region = regions.getOrElse(choice) { regions.first() }
        val tier = if (provider == Provider.COPILOT) Tier.entries[choice] else null
        return when (val result = hub.saveKey(provider, region, tier, Tracked.clean(name), key, account?.let(::accountOf), own)) {
            KeyResult.Saved -> { account?.let { Notices.revived(page, it) }; null }
            KeyResult.Offline -> say[A.KEY_OFFLINE, "name" to (own?.substringAfter("://") ?: say.name(provider))].tight()
            KeyResult.NoVault -> say[A.LINK_VAULT]
            is KeyResult.Refused -> say[when (result.why) {
                Trouble.BAD_KEY -> if (provider == Provider.COPILOT) A.KEY_COPILOT_BAD else if (Shelf.of(provider).limited) A.KEY_TOKEN_BAD else if (regions.size > 1) A.KEY_BAD else A.KEY_BAD_PLAIN
                Trouble.NO_PLAN -> if (provider == Provider.GLM) A.KEY_GLM_NONE else A.KEY_PLAN
                else -> if (own != null) A.KEY_RELAY_FAILED else A.KEY_FAILED
            }]
        }
    }

    companion object {
        private const val SOURCE = "https://github.com/Chenfyuan/yuliang"

        /** 开始或者停止盯一个账户最先卡住的那个额度。通知上的按钮也走这里。 */
        suspend fun watch(app: App, id: String, on: Boolean) {
            val now = Clock.System.now()
            val quota = app.hub.ready().overview(now).tools.firstOrNull { it.owner.key == id }?.tightest
            val reset = quota?.resetsAt
            app.hub.edit { s ->
                if (!on) s.copy(watching = s.watching?.takeIf { it.account != id })
                else if (quota != null && reset != null) s.copy(watching = Watching(id, quota.kind, now, reset)) else s
            }
        }
    }
}
