package app.yuanque.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.yuanque.data.Backup
import app.yuanque.data.Haul
import app.yuanque.data.Lapse
import app.yuanque.data.Restored
import app.yuanque.view.Notice
import app.yuanque.view.SettingsView
import app.yuanque.words.A
import app.yuanque.words.LocalWording
import app.yuanque.words.say
import app.yuanque.words.sayCount
import app.yuliang.words.Wording

/** 导出加密备份。密码只在这一页里，转屏也不留，更不写到盘上。 */
@Composable
fun BackupPage(s: SettingsView, haul: Haul, insets: PaddingValues, onPack: (String) -> Unit, onCopy: (String) -> Unit, onDone: () -> Unit, /** 预览用。 */ first: String = "") = Page(insets) {
    Shy()
    if (haul == Haul.Saved) {
        Finished(say(A.BACKUP_DONE), say(A.BACKUP_DONE_NOTE), onDone)
        return@Page
    }
    // 忘了密码会怎样，写在最前面
    NoticeCard(Notice(say(A.BACKUP_LOST_TITLE), say(A.BACKUP_LOST_NOTE)))
    Spacer(Modifier.height(18.dp))
    if (s.packable == 0) { Card { T(say(A.BACKUP_NONE), 15.sp, color = tones.text2, line = 1.5f) }; return@Page }
    var password by remember { mutableStateOf(first) }
    var again by remember { mutableStateOf("") }
    /** 圆缺想的那个：写出来给用户看，不用再写一遍。 */
    var given by remember { mutableStateOf(first) }
    var problem by remember { mutableStateOf<String?>(null) }
    val words = LocalWording.current
    val busy = haul == Haul.Busy || haul == Haul.Packed
    val ours = given.isNotEmpty() && password == given
    Field(say(A.BACKUP_PASSWORD), password, { password = it; problem = null }, say(A.BACKUP_HINT), KeyboardType.Password, secret = !ours)
    if (!ours) { Spacer(Modifier.height(8.dp)); Field(null, again, { again = it; problem = null }, say(A.BACKUP_AGAIN), KeyboardType.Password, secret = true) }
    Row(Modifier.fillMaxWidth().padding(top = 2.dp), Arrangement.Start, Alignment.CenterVertically) {
        TextAct(say(A.BACKUP_THINK), { given = Backup.suggest(); password = given; again = ""; problem = null }, size = 15.sp)
        if (ours) TextAct(say(A.BACKUP_COPY), { onCopy(password) }, size = 15.sp)
    }
    val told = problem ?: (haul as? Haul.Failed)?.let { lapse(words, it.why) }
    if (told != null) Told(told)
    Spacer(Modifier.height(8.dp))
    Act(say(if (busy) A.BACKUP_BUSY else A.BACKUP_ACT), {
        problem = when (Backup.weak(password)) {
            Backup.Weak.SHORT -> words[A.BACKUP_SHORT]
            Backup.Weak.PLAIN -> words[A.BACKUP_PLAIN]
            null -> if (!ours && password != again) words[A.BACKUP_DIFFER] else null
        }
        if (problem == null) onPack(password)
    }, wide = true, enabled = !busy)
    GroupNote(sayCount(A.BACKUP_INSIDE, s.packable))
    if (s.leaves) GroupNote(say(A.BACKUP_OUTSIDE))
}

/** 从备份恢复：先选文件，再填密码。 */
@Composable
fun RestorePage(haul: Haul, insets: PaddingValues, onPick: () -> Unit, onUnpack: (String) -> Unit, onDone: () -> Unit) = Page(insets) {
    Shy()
    val words = LocalWording.current
    if (haul is Haul.Back) {
        Finished(
            if (haul.result.added == 0) say(A.RESTORE_NONE) else sayCount(A.RESTORE_DONE, haul.result.added),
            listOfNotNull(if (haul.result.kept > 0) sayCount(A.RESTORE_KEPT, haul.result.kept) else null, if (haul.result.added > 0) say(A.RESTORE_CLEAN) else null).joinToString(if (words.language == app.yuliang.words.Language.ZH) "" else " "), onDone,
        )
        return@Page
    }
    var password by remember { mutableStateOf("") }
    var file by remember { mutableStateOf<String?>(null) }
    // 正在解密时不写名字了，还记着刚才选的是哪个
    LaunchedEffect(haul) { when (haul) { is Haul.Picked -> file = haul.file; is Haul.Failed -> file = haul.file; else -> Unit } }
    val name = (haul as? Haul.Picked)?.file ?: (haul as? Haul.Failed)?.file ?: file.takeIf { haul == Haul.Busy }
    val busy = haul == Haul.Busy
    if (name == null) {
        Card {
            T(say(A.RESTORE_STEP), 16.sp, line = 1.5f)
            Spacer(Modifier.height(16.dp))
            Act(say(A.RESTORE_PICK), onPick, wide = true)
        }
        (haul as? Haul.Failed)?.let { Spacer(Modifier.height(14.dp)); Told(lapse(words, it.why)) }
        return@Page
    }
    Group(listOf({ Entry(name, lead = Lead(app.yuanque.R.drawable.g_page), below = Alignment.End) { TextAct(say(A.RESTORE_OTHER), onPick, size = 14.sp) } }))
    Spacer(Modifier.height(18.dp))
    Field(say(A.RESTORE_PASSWORD), password, { password = it }, "", KeyboardType.Password, secret = true)
    Spacer(Modifier.height(14.dp))
    (haul as? Haul.Failed)?.let { Told(lapse(words, it.why)) }
    Act(say(if (busy) A.RESTORE_BUSY else A.RESTORE_ACT), { onUnpack(password) }, wide = true, enabled = !busy && password.isNotBlank())
}

@Composable
private fun Told(text: String) = T(text, 14.sp, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }, tones.critical)

@Composable
private fun Finished(title: String, note: String, onDone: () -> Unit) = Card {
    T(title, 20.sp, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, weight = 600)
    if (note.isNotEmpty()) T(note, 15.sp, Modifier.padding(top = 6.dp), tones.text2, line = 1.5f)
    Act(say(A.DONE), onDone, Modifier.padding(top = 18.dp), wide = true)
}

private fun lapse(say: Wording, why: Lapse): String = say[when (why) {
    Lapse.UNSAVED -> A.EXPORT_FAILED
    Lapse.UNREAD -> A.RESTORE_UNREAD
    Lapse.STRANGE -> A.RESTORE_STRANGE
    Lapse.NEWER -> A.RESTORE_NEWER
    Lapse.LOCKED -> A.RESTORE_LOCKED
    Lapse.VAULT -> A.LINK_VAULT
}]
