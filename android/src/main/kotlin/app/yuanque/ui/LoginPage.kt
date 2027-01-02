package app.yuanque.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.yuanque.data.Slip
import app.yuanque.data.Stage
import app.yuanque.view.LoginView
import app.yuanque.view.Service
import app.yuanque.words.A
import app.yuanque.words.LocalWording
import app.yuanque.words.say
import app.yuanque.words.tight
import app.yuliang.words.W
import app.yuliang.words.Wording

/**
 * 用官方网页登录的那一页。网页在系统浏览器里开，圆缺看不到用户在上面填了什么。
 * [named] 是要先起名字的第二个账户，[used] 是用掉的名字。
 */
@Composable
fun LoginPage(s: Service, login: LoginView, stage: Stage, named: Boolean, used: List<String>, insets: PaddingValues, onOpen: (String) -> Unit, onStart: (String) -> Unit, onCancel: () -> Unit, onDone: () -> Unit) = Page(insets) {
    var name by rememberSaveable { mutableStateOf("") }
    var problem by rememberSaveable { mutableStateOf<String?>(null) }
    // 同一个网址只自动打开一次，转屏再回来不重开
    var opened by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(stage) {
        if (stage is Stage.Waiting && stage.page != opened) { opened = stage.page; onOpen(stage.page) }
        if (stage is Stage.Done) onDone()
    }
    val words = LocalWording.current
    fun start() {
        problem = if (named && name.isBlank()) words[W.ACCOUNT_NAME_NEEDED] else if (named && name.trim().length > 12) words[W.ACCOUNT_NAME_TOO_LONG] else if (named && name.trim() in used) words[W.ACCOUNT_NAME_TAKEN, "name" to name.trim()] else null
        if (problem == null) onStart(name.trim())
    }
    val busy = stage !is Stage.Idle && stage !is Stage.Failed
    if (named && !busy) {
        Field(say(W.ACCOUNT_NAME), name, { name = it; problem = null }, say(W.ACCOUNT_NAME_EXAMPLE))
        GroupNote(say(W.ACCOUNT_NAME_NEEDED))
        Spacer(Modifier.height(18.dp))
    }
    when (stage) {
        is Stage.Waiting -> Card {
            T(say(A.LOGIN_WAITING), 18.sp, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, weight = 600)
            // 设备码登录时，要在网页上填的那几位
            if (stage.code != null) T(stage.code, 34.sp, Modifier.padding(top = 10.dp), weight = 600)
            T(say(A.LOGIN_WAITING_NOTE), 15.sp, Modifier.padding(top = 4.dp), tones.text2)
            Act(say(A.LOGIN_REOPEN), { onOpen(stage.page) }, Modifier.padding(top = 16.dp), main = false, wide = true)
            Box(Modifier.fillMaxWidth().padding(top = 4.dp), Alignment.Center) { TextAct(say(W.BUTTON_CANCEL), onCancel, size = 15.sp, color = tones.text2) }
        }
        else -> {
            Group(listOf<@Composable () -> Unit>(
                { Entry(say(A.LOGIN_STEP_1, "name" to s.name).tight(), say(A.LOGIN_STEP_1_NOTE, "host" to login.host), lead = { Number(1) }) },
                { Entry(say(A.LOGIN_STEP_2), say(A.LOGIN_STEP_2_NOTE), lead = { Number(2) }) },
            ))
            Spacer(Modifier.height(16.dp))
            val told = problem ?: (stage as? Stage.Failed)?.let { slip(words, it.why, s.name) }
            if (told != null) T(told, 14.sp, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp).semantics { liveRegion = LiveRegionMode.Polite }, tones.critical)
            Act(say(if (stage is Stage.Starting) A.LOGIN_STARTING else if (stage is Stage.Checking) A.LOGIN_CHECKING else A.LOGIN_START), ::start, wide = true, enabled = !busy)
        }
    }
    GroupNote(say(A.LOGIN_PRIVACY, "name" to s.name, "n" to login.days).tight())
}

private fun slip(say: Wording, why: Slip, name: String): String = when (why) {
    Slip.OFFLINE -> say[A.LOGIN_OFFLINE, "name" to name]
    Slip.DENIED -> say[A.LOGIN_DENIED]
    Slip.LATE -> say[A.LOGIN_LATE]
    Slip.REFUSED -> say[A.LOGIN_REFUSED, "name" to name]
    Slip.VAULT -> say[A.LINK_VAULT]
}.tight()
