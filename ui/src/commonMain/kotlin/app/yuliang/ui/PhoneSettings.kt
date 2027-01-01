package app.yuliang.ui

import androidx.compose.foundation.background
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.time.Instant

data class PhoneSettingsState(val server: String, val syncedAt: Instant?, val problem: String?, val alerts: Boolean)

/** 手机端的设置：只有后端和提醒，iOS 以后也用这一页。 */
@Composable
fun PhoneSettings(
    state: PhoneSettingsState,
    now: Instant,
    onBack: () -> Unit,
    onConnect: suspend (address: String, token: String) -> String?,
    onDisconnect: () -> Unit,
    onAlerts: (Boolean) -> Unit,
) = Column(Modifier.fillMaxSize().background(palette.paper).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
    Column(Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(horizontal = 24.dp)) {
        Row(Modifier.padding(top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Tappable(onBack, Modifier.offset(x = (-12).dp).size(44.dp), "返回") { BackIcon() }
            Txt("设置", 18.sp, Modifier.offset(x = (-8).dp), weight = 600)
        }
        Section("后端", "额度数字从你自己的后端取，手机上不登录任何工具的账号。") {
            var address by remember { mutableStateOf(state.server) }
            var token by remember { mutableStateOf("") }
            var busy by remember { mutableStateOf(false) }
            var error by remember { mutableStateOf<String?>(null) }
            val scope = rememberCoroutineScope()
            val saved = state.server.isNotEmpty()
            Field("地址", address, { address = it; error = null }, hint = "https://", keyboard = KeyboardType.Uri)
            Field("这台手机的令牌", token, { token = it; error = null }, hint = if (saved) "已保存" else "在后端上运行 device add 得到", secret = true)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                SolidButton(if (busy) "正在连接" else "连接并保存", {
                    if (!busy) scope.launch {
                        busy = true
                        error = onConnect(address, token)
                        if (error == null) token = ""
                        busy = false
                    }
                }, enabled = address.isNotBlank())
                if (saved) {
                    Spacer(Modifier.width(10.dp))
                    LineButton("断开", { onDisconnect(); address = ""; error = null }, Modifier.height(40.dp))
                }
            }
            val problem = error ?: state.problem
            when {
                problem != null -> Txt(problem, 13.sp, color = palette.alert)
                saved && state.syncedAt != null -> Txt("已同步，${ago(state.syncedAt, now)}", 13.sp, color = palette.mute)
            }
        }
        Section("通用") {
            SettingRow("提醒", "剩 20%、剩 5%、用完和额度回来时通知") { Toggle(state.alerts, onAlerts, "提醒") }
            SettingRow("后台刷新", "系统最快 15 分钟允许一次，打开 App 时每分钟一次")
        }
        Spacer(Modifier.height(24.dp))
    }
}
