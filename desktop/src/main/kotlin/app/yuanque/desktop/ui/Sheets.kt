package app.yuanque.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.yuanque.desktop.D
import app.yuanque.desktop.host.APP_VERSION
import app.yuanque.desktop.host.AppState
import app.yuanque.desktop.host.Fix
import app.yuanque.desktop.host.FixKind
import app.yuanque.desktop.host.Home
import app.yuanque.desktop.host.Offline
import app.yuanque.desktop.host.OfflineKind
import app.yuanque.desktop.host.Shade
import app.yuanque.desktop.host.Tongue
import app.yuanque.desktop.host.keyed
import app.yuanque.desktop.host.regional
import app.yuliang.model.Provider
import app.yuliang.model.Tracked
import app.yuliang.parse.Region
import app.yuliang.words.W
import app.yuliang.words.Wording
import kotlinx.coroutines.launch
import java.io.File
import kotlin.time.Instant

const val SOURCE = "https://github.com/Chenfyuan/yuliang"

@Composable
fun Sheets(ui: Ui, state: AppState, now: Instant) {
    when (val s = ui.sheet) {
        null -> {}
        Sheet.Preferences -> Preferences(ui, state, now)
        Sheet.Server -> Server(ui, state)
        Sheet.Phones -> PhonesSheet(ui, state, now)
        is Sheet.Unpair -> Unpair(ui, s)
        is Sheet.Repair -> Repair(ui, s)
        is Sheet.Key -> KeySheet(ui, state, s)
        is Sheet.Name -> Rename(ui, state, s)
        is Sheet.Join -> Join(ui, state, s)
        is Sheet.Folder -> FolderSheet(ui, state, s)
        is Sheet.Remove -> Remove(ui, s)
    }
}

@Composable
internal fun Box(ui: Ui, title: String, width: Int = 460, buttons: (@Composable RowScope.() -> Unit)? = null, content: @Composable () -> Unit) =
    Dialog(title, { ui.sheet = null }, width.dp, words[D.APP_CLOSE], buttons) { content() }

/** GNOME 的首选项是盖在窗口上的对话框。 */
@Composable
private fun Preferences(ui: Ui, state: AppState, now: Instant) = Box(ui, words[D.PREFS_TITLE], 600) {
    val w = words
    val config = state.config
    Head(w[D.PREFS_LOOK], 0.dp)
    Group(listOfNotNull(
        { Line(Glyph.THEME, w[W.SETTINGS_THEME]) { Pick(listOf(w[W.SETTINGS_THEME_SYSTEM], w[W.SETTINGS_THEME_LIGHT], w[W.SETTINGS_THEME_DARK]), config.look.ordinal, w[W.SETTINGS_THEME]) { i -> ui.configure { it.copy(look = Shade.entries[i]) } } } },
        { Line(Glyph.GLOBE, w[W.SETTINGS_LANGUAGE]) { Pick(listOf(w[W.SETTINGS_LANGUAGE_SYSTEM], w[W.SETTINGS_LANGUAGE_ZH], w[W.SETTINGS_LANGUAGE_EN]), config.language.ordinal, w[W.SETTINGS_LANGUAGE]) { i -> ui.configure { it.copy(language = Tongue.entries[i]) } } } },
        ui.desk.startup?.let { on ->
            {
                var now by remember { mutableStateOf(on) }
                Line(Glyph.LAPTOP, w[D.PREFS_STARTUP], w[if (ui.desk.hasTray) D.PREFS_STARTUP_TRAY else D.PREFS_STARTUP_PLAIN]) { Toggle(now, w[D.PREFS_STARTUP]) { ui.desk.setStartup(it); now = ui.desk.startup == true } }
            }
        },
    ))
    Head(w[W.SETTINGS_ALERTS])
    Group(listOf(
        { Line(Glyph.BELL, w[D.PREFS_ALERTS_SOON], w[W.SETTINGS_ALERTS_SOON_NOTE]) { Toggle(config.alerts, w[D.PREFS_ALERTS_SOON]) { on -> ui.configure { it.copy(alerts = on) } } } },
        { Line(Glyph.REFRESH, w[W.SETTINGS_ALERTS_BACK], w[W.SETTINGS_ALERTS_BACK_NOTE]) { Toggle(config.back, w[W.SETTINGS_ALERTS_BACK]) { on -> ui.configure { it.copy(back = on) } } } },
    ))
    Head(w[D.PREFS_OTHERS])
    Group(listOf({
        val phones = state.serving.phones.size
        val said = when {
            config.server.isNotEmpty() -> w[D.PHONE_OWN]
            config.phones && phones > 0 -> w.count(D.PHONE_SOME, phones)
            config.phones -> w[W.SYNC_PHONES_NONE]
            else -> w[W.SYNC_PHONE_NOTE]
        }
        Line(Glyph.QR, w[W.SYNC_PHONE], said) { Push(w[D.PHONE_SHOW]) { ui.sheet = Sheet.Phones } }
    }, {
        val said = when {
            config.server.isEmpty() -> w[D.SYNC_OWN_OFF]
            state.offline != null -> w.say(state.offline)
            state.syncedAt != null -> w[D.SYNC_OWN_DONE, "updated" to w.inside(w.updated(state.syncedAt, now))]
            else -> w[D.SYNC_OWN_NOW]
        }
        Line(Glyph.CLOUD, w[D.SYNC_OWN], said) { Push(w[if (config.server.isEmpty()) D.SYNC_OWN_SET_UP else W.BUTTON_CHANGE_KEY], says = "${w[if (config.server.isEmpty()) D.SYNC_OWN_SET_UP else W.BUTTON_CHANGE_KEY]} ${w[D.SYNC_OWN]}") { ui.sheet = Sheet.Server } }
    }))
    Head(w[W.SETTINGS_ABOUT])
    Group(listOf(
        {
            Row(Modifier.fillMaxWidth().padding(16.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Logo(32.dp)
                Column(Modifier.padding(start = 14.dp).weight(1f)) { T("${w[W.APP_NAME]} $APP_VERSION"); T(w[W.SETTINGS_FREE], 12.sp, look.text2) }
                Push(w[W.SETTINGS_SOURCE]) { ui.desk.browse(SOURCE) }
            }
        },
        { Line(Glyph.FOLDER, w[D.PREFS_FOLDER], w[if (ui.engine.secrets.encrypted) D.PREFS_FOLDER_KEYRING else D.PREFS_FOLDER_PLAIN]) { Push(w[D.PREFS_FOLDER_OPEN], says = "${w[D.PREFS_FOLDER_OPEN]} ${w[D.PREFS_FOLDER]}") { ui.desk.openFolder() } } },
    ))
}

fun Wording.say(offline: Offline): String = when (offline.kind) {
    OfflineKind.NO_HOST -> get(D.OFFLINE_NO_HOST)
    OfflineKind.REFUSED -> get(D.OFFLINE_REFUSED)
    OfflineKind.TIMEOUT -> get(D.OFFLINE_TIMEOUT)
    OfflineKind.CERTIFICATE -> get(D.OFFLINE_CERTIFICATE)
    OfflineKind.NO_CODE -> get(D.OFFLINE_NO_CODE)
    OfflineKind.OLD_CODE -> get(D.SYNC_OWN_CODE_OLD)
    OfflineKind.PHONE_CODE -> get(D.SYNC_OWN_CODE_PHONE)
    OfflineKind.STATUS -> serverStatus(offline.status)
    OfflineKind.OTHER -> get(D.OFFLINE_OTHER)
}

@Composable
private fun Server(ui: Ui, state: AppState) {
    val w = words
    val scope = rememberCoroutineScope()
    val on = state.config.server.isNotEmpty()
    var address by remember { mutableStateOf(state.config.server) }
    var code by remember { mutableStateOf("") }
    var device by remember { mutableStateOf(ui.engine.deviceName) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var wrongAddress by remember { mutableStateOf(false) }
    fun save(to: String) {
        if (busy) return
        busy = true; problem = null; wrongAddress = false
        scope.launch {
            ui.configure { it.copy(device = device.trim()) }
            val (bad, offline) = ui.engine.saveServer(to, code)
            busy = false
            wrongAddress = bad != null
            problem = bad?.let(w::addressProblem) ?: offline?.let(w::say)
            if (problem == null) ui.sheet = Sheet.Preferences
        }
    }
    Box(ui, w[D.SYNC_OWN], 480, {
        if (on) Push(w[D.SYNC_OWN_STOP], danger = true, enabled = !busy) { save("") }
        Spacer(Modifier.weight(1f))
        Push(w[if (busy) D.SYNC_OWN_TRYING else D.SYNC_OWN_SAVE], main = true, enabled = !busy && address.isNotBlank()) { save(address) }
    }) {
        T(w[D.SYNC_OWN_EXPLAIN], 13.sp, look.text2, m = Modifier.padding(bottom = 16.dp))
        Field(w[D.SYNC_OWN_ADDRESS], address, { address = it; problem = null }, hint = "https://", problem = problem.takeIf { wrongAddress }) { save(address) }
        Spacer(Modifier.height(14.dp))
        Field(w[W.SYNC_CODE], code, { code = it; problem = null }, problem = problem.takeIf { !wrongAddress }, note = w[if (on) D.SYNC_OWN_CODE_AGAIN else D.SYNC_OWN_CODE_HOW]) { save(address) }
        Spacer(Modifier.height(14.dp))
        Field(w[D.SYNC_OWN_DEVICE], device, { device = it.take(40) }) { save(address) }
    }
}

/** 运行官方工具的安装或登录命令之前，先说清楚会发生什么，由用户自己点。 */
@Composable
private fun Repair(ui: Ui, s: Sheet.Repair) {
    val w = words
    val fix = s.fix
    val provider = "provider" to w.name(fix.provider)
    val name = s.login?.name
    var copied by remember { mutableStateOf(false) }
    var stuck by remember { mutableStateOf(false) }
    val title = when (fix.kind) {
        FixKind.INSTALL -> w[D.FIX_INSTALL_TITLE]
        FixKind.UPDATE -> w[D.FIX_UPDATE_TITLE, provider]
        else -> if (name == null) w[D.FIX_LOGIN_TITLE, provider] else w[D.FIX_LOGIN_TITLE_NAMED, provider, "name" to name]
    }
    Dialog(title, { ui.repaired(s, copied) }, 480.dp, w[D.APP_CLOSE], {
        Push(w[if (copied) W.BUTTON_COPIED else W.BUTTON_COPY_COMMAND]) { ui.desk.copy(fix.command); copied = true; ui.engine.expect() }
        Push(w[W.BUTTON_OPEN_AND_RUN], main = true) { if (ui.desk.run(fix)) ui.repaired(s, true) else stuck = true }
    }) {
        val says = when (fix.kind) {
            FixKind.UPDATE -> listOf(w[D.FIX_UPDATE_DETAIL, provider])
            FixKind.INSTALL -> listOf(w[D.FIX_INSTALL_DETAIL], w[D.FIX_LOGIN_PRIVATE])
            else -> listOfNotNull(w[D.FIX_LOGIN_DETAIL, provider, "site" to siteOf(fix)], name?.let { w[D.FIX_LOGIN_WHICH, "name" to it] }, w[D.FIX_LOGIN_PRIVATE])
        }
        for (one in says) T(one, 14.sp, if (one == says.first()) look.text else look.text2, m = Modifier.padding(bottom = 8.dp))
        T(w[D.FIX_COMMAND], 12.sp, look.text2, m = Modifier.padding(top = 8.dp, bottom = 6.dp))
        SelectionContainer { T(fix.command, 13.sp, m = Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(look.control).padding(12.dp, 9.dp)) }
        if (stuck) T(w[D.FIX_NO_TERMINAL], 12.sp, look.critical, m = Modifier.padding(top = 10.dp))
    }
}

/** 浏览器里登录的是哪家的账号。 */
private fun siteOf(fix: Fix) = when (fix.provider) { Provider.CLAUDE_CODE -> "Claude"; Provider.CODEX -> "ChatGPT"; Provider.COPILOT -> "GitHub"; Provider.KIRO -> "Kiro"; else -> "Grok" }

@Composable
private fun KeySheet(ui: Ui, state: AppState, s: Sheet.Key) {
    val w = words
    val others = state.config.of(s.provider)
    val first = others.isEmpty()
    var name by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var region by remember { mutableStateOf(s.existing?.region ?: Region.CHINA) }
    var nameProblem by remember { mutableStateOf<String?>(null) }
    var bad by remember { mutableStateOf(false) }
    fun save() {
        if (key.isBlank()) return
        if (s.existing == null) Tracked.problemWith(name, others.map { it.name }, first)?.let { nameProblem = w.nameProblem(it, name); return }
        if (ui.engine.saveKey(s.provider, key.trim(), region.takeIf { s.provider.regional }, name, s.existing)) ui.sheet = null else bad = true
    }
    Box(ui, if (s.existing == null) w[D.KEY_ADD, "provider" to w.name(s.provider)] else w[D.KEY_CHANGE, "name" to w.title(s.existing.account)], 460, {
        Push(w[W.BUTTON_CANCEL]) { ui.sheet = null }
        Push(w[W.BUTTON_SAVE], main = true, enabled = key.isNotBlank()) { save() }
    }) {
        if (s.existing == null && !first) { Field(w[W.ACCOUNT_NAME], name, { name = it; nameProblem = null }, hint = w[W.ACCOUNT_NAME_EXAMPLE], problem = nameProblem) { save() }; Spacer(Modifier.height(14.dp)) }
        if (s.provider.regional) {
            T(w[W.ACCOUNT_KEY_REGION], 13.sp, look.text2, m = Modifier.padding(bottom = 5.dp))
            Segments(Region.entries.map(w::region), region.ordinal) { region = Region.entries[it] }
            Spacer(Modifier.height(14.dp))
        }
        Field(w[D.KEY_LABEL], key, { key = it; bad = false }, hint = w[W.ACCOUNT_KEY_PASTE], secret = true, problem = if (bad) w[D.KEY_BAD] else null) { save() }
        T(w.sentences(
            when (s.provider) { Provider.MINIMAX -> w[W.ACCOUNT_KEY_MINIMAX]; Provider.MOONSHOT -> w[W.ACCOUNT_KEY_MOONSHOT]; else -> null },
            w[if (ui.engine.secrets.encrypted) W.ACCOUNT_KEY_STORED else D.ADD_STORED_FILE],
        ), 12.sp, look.text2, m = Modifier.padding(top = 12.dp))
    }
}

@Composable
private fun Rename(ui: Ui, state: AppState, s: Sheet.Name) {
    val w = words
    val others = state.config.of(s.account.provider)
    var name by remember { mutableStateOf(s.account.name.orEmpty()) }
    var problem by remember { mutableStateOf<String?>(null) }
    fun save() {
        val bad = Tracked.problemWith(name, others.filter { it.id != s.account.id }.map { it.name }, others.firstOrNull()?.id == s.account.id)
        if (bad != null) problem = w.nameProblem(bad, name) else ui.rename(s.account, name)
    }
    Box(ui, w[D.NAME_TITLE, "provider" to w.name(s.account.provider)], 420, {
        Push(w[W.BUTTON_CANCEL]) { ui.sheet = null }
        Push(w[W.BUTTON_SAVE], main = true) { save() }
    }) { Field(w[W.ACCOUNT_NAME], name, { name = it; problem = null }, hint = w[W.ACCOUNT_NAME_EXAMPLE], problem = problem, note = w[D.NAME_HINT]) { save() } }
}

@Composable
private fun Join(ui: Ui, state: AppState, s: Sheet.Join) {
    val w = words
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    fun next() {
        val bad = Tracked.problemWith(name, state.config.of(s.provider).map { it.name })
        if (bad != null) { problem = w.nameProblem(bad, name); return }
        scope.launch { if (!ui.join(s.provider, name)) problem = w.troubleHere(app.yuliang.model.Trouble.NOT_INSTALLED, app.yuliang.model.Account(s.provider)) }
    }
    Box(ui, w[W.ACCOUNT_SIGN_IN_ANOTHER, "provider" to w.name(s.provider)], 460, {
        Push(w[W.BUTTON_CANCEL]) { ui.sheet = null }
        Push(w[W.BUTTON_NEXT], main = true) { next() }
    }) {
        Field(w[W.ACCOUNT_NAME], name, { name = it; problem = null }, hint = w[W.ACCOUNT_NAME_EXAMPLE], problem = problem, note = w[D.JOIN_HINT, "provider" to w.name(s.provider)]) { next() }
        Row(Modifier.padding(top = 18.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            T(w[D.JOIN_FOLDER, "variable" to Fix.folderOf(s.provider)], 12.sp, look.text2, m = Modifier.weight(1f))
            Push(w[D.JOIN_FOLDER_PICK]) { ui.sheet = Sheet.Folder(s.provider) }
        }
    }
}

/** 直接用用户已经分好的目录，只读它。 */
@Composable
private fun FolderSheet(ui: Ui, state: AppState, s: Sheet.Folder) {
    val w = words
    val others = state.config.of(s.provider)
    var name by remember { mutableStateOf("") }
    var folder by remember { mutableStateOf("") }
    var nameProblem by remember { mutableStateOf<String?>(null) }
    var folderProblem by remember { mutableStateOf<String?>(null) }
    fun save() {
        nameProblem = Tracked.problemWith(name, others.map { it.name })?.let { w.nameProblem(it, name) }
        val dir = File(folder.trim().replaceFirst(Regex("^~(?=/|$)"), Home.user.path))
        val usual = File(Home.user, if (s.provider == Provider.CLAUDE_CODE) ".claude" else ".codex")
        folderProblem = when {
            !dir.isAbsolute || !dir.isDirectory -> w[D.JOIN_FOLDER_BAD]
            dir.canonicalFile == usual.canonicalFile || others.any { it.dir != null && File(it.dir).canonicalFile == dir.canonicalFile } -> w[D.JOIN_FOLDER_SAME]
            else -> null
        }
        if (nameProblem != null || folderProblem != null) return
        ui.engine.adopt(s.provider, name, dir.path)
        ui.sheet = null
    }
    Box(ui, w[W.ACCOUNT_SIGN_IN_ANOTHER, "provider" to w.name(s.provider)], 460, {
        Push(w[W.BUTTON_CANCEL]) { ui.sheet = null }
        Push(w[W.BUTTON_ADD], main = true, enabled = folder.isNotBlank()) { save() }
    }) {
        Field(w[W.ACCOUNT_NAME], name, { name = it; nameProblem = null }, hint = w[W.ACCOUNT_NAME_EXAMPLE], problem = nameProblem) { save() }
        Spacer(Modifier.height(14.dp))
        Field(w[D.JOIN_FOLDER_LABEL], folder, { folder = it; folderProblem = null }, hint = if (s.provider == Provider.CLAUDE_CODE) "~/.claude-work" else "~/.codex-work", problem = folderProblem, note = w[D.JOIN_FOLDER_HINT]) { save() }
    }
}

@Composable
private fun Remove(ui: Ui, s: Sheet.Remove) {
    val w = words
    val a = s.account
    Box(ui, w[W.ACCOUNT_REMOVE_TITLE, "name" to w.title(a.account)], 440, {
        Push(w[W.BUTTON_CANCEL]) { ui.sheet = null }
        Push(w[W.BUTTON_REMOVE], danger = true) { ui.remove(a) }
    }) {
        T(when {
            a.provider.keyed -> w[W.ACCOUNT_REMOVE_KEY]
            a.dir == null -> w[W.ACCOUNT_REMOVE_FIRST, "provider" to w.name(a.provider)]
            a.owned -> w[W.ACCOUNT_REMOVE_EXTRA, "name" to a.name.orEmpty()]
            else -> w[D.ACCOUNT_REMOVE_FOLDER, "dir" to a.dir]
        }, 14.sp)
    }
}
