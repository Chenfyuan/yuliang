package app.yuliang.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import app.yuliang.model.Provider
import app.yuliang.ui.BackIcon
import app.yuliang.ui.Field
import app.yuliang.ui.LineButton
import app.yuliang.ui.Section
import app.yuliang.ui.SettingRow
import app.yuliang.ui.Tappable
import app.yuliang.ui.Toggle
import app.yuliang.ui.Txt
import app.yuliang.ui.ago
import app.yuliang.ui.palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Instant

/** 设置页要用到的操作。界面不直接碰 Engine，出图和测试时可以换成假的。 */
interface SettingsActions {
    fun connectClaude(on: Boolean): String?
    fun configure(change: (Config) -> Config)
    fun hasSecret(name: Secrets.Name): Boolean
    fun saveKey(name: Secrets.Name, value: String): String?
    suspend fun saveServer(address: String, token: String): String?
    val autostart: Boolean?
    fun setAutostart(on: Boolean)
}

@Composable
fun SettingsScreen(state: AppState, actions: SettingsActions, now: Instant, onBack: () -> Unit) =
    Column(Modifier.fillMaxSize().background(palette.paper).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(horizontal = 24.dp)) {
            Row(Modifier.padding(top = 14.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Tappable(onBack, Modifier.offset(x = (-9).dp).size(36.dp), "返回") { BackIcon() }
                Txt("设置", 18.sp, weight = 600)
            }
            Sources(state, actions, now)
            Balances(state, actions)
            Server(state, actions, now)
            General(state, actions)
            Spacer(Modifier.height(24.dp))
        }
    }

@Composable
private fun Sources(state: AppState, actions: SettingsActions, now: Instant) = Section("工具", "只取用量数字，不碰登录令牌。对话内容不会保存，也不会上传。") {
    var error by remember { mutableStateOf<String?>(null) }
    fun last(p: Provider) = state.readings.filter { it.provider == p }.maxOfOrNull { it.observedAt }?.let { ago(it, now) }

    val claude = state.claude
    SettingRow(
        "Claude Code",
        error ?: when (claude) {
            ClaudeSetup.State.CONNECTED -> last(Provider.CLAUDE_CODE)?.let { "已接入，$it" } ?: "已接入，在 Claude Code 里发一条消息就有数据"
            ClaudeSetup.State.READY -> "接入会改它的状态栏设置，你原来的状态栏照常显示"
            ClaudeSetup.State.BROKEN -> "它的 settings.json 不是有效的 JSON，先修好再接入"
            ClaudeSetup.State.NOT_FOUND -> "这台电脑上没找到 Claude Code"
        },
        alert = error != null || claude == ClaudeSetup.State.BROKEN,
    ) {
        when (claude) {
            ClaudeSetup.State.CONNECTED -> LineButton("断开", { error = actions.connectClaude(false) })
            ClaudeSetup.State.READY -> LineButton("接入", { error = actions.connectClaude(true) })
            else -> Unit
        }
    }
    SettingRow(
        "Codex",
        if (!state.codexFound) "这台电脑上没找到 Codex" else state.links["codex"]?.problem ?: last(Provider.CODEX)?.let { "已接入，$it" } ?: "等待第一次数据",
    ) { Toggle(state.config.codex, { on -> actions.configure { it.copy(codex = on) } }, "Codex") }
    SettingRow(
        "Kiro",
        state.links["kiro"]?.problem ?: last(Provider.KIRO)?.let { "每小时查一次，$it" } ?: "每小时用 kiro-cli 查一次",
    ) { Toggle(state.config.kiro, { on -> actions.configure { it.copy(kiro = on) } }, "Kiro") }
}

@Composable
private fun Balances(state: AppState, actions: SettingsActions) = Section("余额", "Key 只存在这台电脑上，只发给它自己的服务商。") {
    KeyField("OpenRouter", "openrouter", Secrets.Name.OPENROUTER, state, actions)
    KeyField("DeepSeek", "deepseek", Secrets.Name.DEEPSEEK, state, actions)
}

@Composable
private fun KeyField(title: String, link: String, name: Secrets.Name, state: AppState, actions: SettingsActions) {
    var text by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf(actions.hasSecret(name)) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Column {
        Row(verticalAlignment = Alignment.Bottom) {
            Field("$title 的 Key", text, { text = it; error = null }, Modifier.weight(1f), hint = if (saved) "已保存，填新的可以替换" else "没填就不显示", secret = true)
            Spacer(Modifier.width(10.dp))
            if (text.isNotBlank() || !saved) {
                LineButton("保存", { if (text.isNotBlank()) scope.launch { error = withContext(Dispatchers.IO) { actions.saveKey(name, text) }; if (error == null) { saved = true; text = "" } } }, Modifier.padding(bottom = 4.dp))
            } else {
                LineButton("删除", { scope.launch { withContext(Dispatchers.IO) { actions.saveKey(name, "") }; saved = false } }, Modifier.padding(bottom = 4.dp))
            }
        }
        val problem = error ?: if (saved) state.links[link]?.problem else null
        if (problem != null) Txt(problem, 12.sp, Modifier.padding(top = 4.dp), color = palette.alert)
    }
}

@Composable
private fun Server(state: AppState, actions: SettingsActions, now: Instant) = Section("同步到手机", "填上你自己的后端，手机 App 和其他电脑就能看到同一份额度。不填也能单独用。") {
    var address by remember { mutableStateOf(state.config.server) }
    var token by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val saved = state.config.server.isNotEmpty()
    Field("后端地址", address, { address = it; error = null }, hint = "https://")
    Field("这台电脑的令牌", token, { token = it; error = null }, hint = if (saved) "已保存" else "在后端上运行 device add 得到", secret = true)
    Row(verticalAlignment = Alignment.CenterVertically) {
        LineButton(if (busy) "正在连接" else if (address.isBlank() && saved) "停用同步" else "连接并保存", {
            if (!busy && (address.isNotBlank() || saved)) scope.launch {
                busy = true
                error = withContext(Dispatchers.IO) { actions.saveServer(address, token) }
                if (error == null) token = ""
                busy = false
            }
        })
        Spacer(Modifier.width(12.dp))
        val link = state.links["server"]
        val text = error ?: if (!saved) null else link?.problem ?: link?.okAt?.let { "已同步，${ago(it, now)}" }
        if (text != null) Txt(text, 12.sp, color = if (error != null || link?.problem != null) palette.alert else palette.mute)
    }
}

@Composable
private fun General(state: AppState, actions: SettingsActions) = Section("通用") {
    SettingRow("提醒", "剩 20%、剩 5%、用完和额度回来时通知") { Toggle(state.config.alerts, { on -> actions.configure { it.copy(alerts = on) } }, "提醒") }
    actions.autostart?.let { initial ->
        var on by remember { mutableStateOf(initial) }
        SettingRow("开机启动", "启动后只在托盘里，不弹窗口") { Toggle(on, { on = it; actions.setAutostart(it) }, "开机启动") }
    }
    SettingRow("外观") {
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Look.entries.forEach { look ->
                Tappable({ actions.configure { it.copy(look = look) } }) {
                    Txt(look.label, 13.sp, Modifier.padding(horizontal = 8.dp, vertical = 6.dp), color = if (state.config.look == look) palette.ink else palette.mute, weight = if (state.config.look == look) 600 else 400)
                }
            }
        }
    }
}
