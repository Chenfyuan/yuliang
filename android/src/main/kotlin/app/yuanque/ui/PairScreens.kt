package app.yuanque.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.yuanque.R
import app.yuanque.data.Guess
import app.yuanque.data.Lan
import app.yuanque.data.Shelf
import app.yuanque.pair.PairLink
import app.yuanque.pair.Scanner
import app.yuanque.view.EndpointView
import app.yuanque.view.Notice
import app.yuanque.view.Service
import app.yuanque.words.A
import app.yuanque.words.LocalWording
import app.yuanque.words.say
import app.yuanque.words.tight
import app.yuliang.words.W
import kotlinx.coroutines.launch

/** 扫电脑上的二维码。 */
@Composable
fun ScanPage(insets: PaddingValues, onLink: (PairLink) -> Unit) = Page(insets) {
    val context = LocalContext.current
    fun allowed() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    val able = remember { context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }
    var ready by remember { mutableStateOf(allowed()) }
    var refused by rememberSaveable { mutableStateOf(false) }
    var broken by rememberSaveable { mutableStateOf(!able) }
    var wrong by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ready = it; refused = !it }
    LaunchedEffect(Unit) { if (able && !ready && !refused) ask.launch(Manifest.permission.CAMERA) }

    val shape = RoundedCornerShape(28.dp)
    Box(Modifier.fillMaxWidth().padding(top = 4.dp), Alignment.Center) {
        Box(Modifier.widthIn(max = 420.dp).fillMaxWidth().aspectRatio(1f).clip(shape).background(if (ready && !broken) Color.Black else tones.card), Alignment.Center) {
            when {
                broken -> Blocked(say(A.CAMERA_NONE), say(A.CAMERA_NONE_NOTE), null) {}
                ready -> {
                    Scanner({ text ->
                        val link = PairLink.parse(text)
                        if (link == null) wrong = true else if (!done) { done = true; onLink(link) }
                    }, { broken = true }, Modifier.fillMaxSize())
                    val frame = say(A.SCAN_FRAME)
                    Box(Modifier.fillMaxSize(.66f).border(5.dp, Color.Black.copy(alpha = .3f), RoundedCornerShape(25.dp)).padding(1.dp).border(3.dp, Color.White, RoundedCornerShape(24.dp)).semantics { contentDescription = frame })
                }
                refused -> Blocked(say(A.CAMERA_REFUSED), say(A.CAMERA_REFUSED_NOTE), say(A.OPEN_SYSTEM_SETTINGS)) { context.openSettings() }
            }
        }
    }
    T(
        say(if (wrong) A.SCAN_WRONG else A.SCAN_AIM),
        15.sp, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 18.dp), if (wrong) tones.caution else tones.text2, align = TextAlign.Center, line = 1.5f,
    )
    GroupNote(say(A.SCAN_WIFI))
}

@Composable
private fun Blocked(title: String, body: String, action: String?, onAction: () -> Unit) = Column(Modifier.padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Glyph(R.drawable.g_qr, tones.text3, 44.dp)
    T(title, 18.sp, Modifier.padding(top = 16.dp), weight = 600, align = TextAlign.Center)
    T(body, 14.sp, Modifier.padding(top = 4.dp), tones.text2, align = TextAlign.Center)
    if (action != null) Act(action, onAction, Modifier.padding(top = 16.dp), main = false)
}

/**
 * 正在配对。从系统相机点进来的先问一句，免得网页随便塞一个地址进来。
 * 安卓 17 起连局域网要用户点头，先说清为什么，再弹系统的窗口。
 */
@Composable
fun LinkPage(link: PairLink, ask: Boolean, insets: PaddingValues, onConnect: suspend (PairLink) -> String?, onDone: () -> Unit, onRescan: () -> Unit) = Page(insets) {
    val context = LocalContext.current
    val name = link.name ?: say(A.LINK_THIS_COMPUTER)
    var agreed by rememberSaveable { mutableStateOf(!ask) }
    var allowed by remember { mutableStateOf(!Lan.missing(context, link.at)) }
    var refused by rememberSaveable { mutableStateOf(false) }
    var tries by remember { mutableIntStateOf(0) }
    var problem by rememberSaveable { mutableStateOf<String?>(null) }
    val lan = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it; refused = !it }
    LifecycleResumeEffect(Unit) { allowed = !Lan.missing(context, link.at); onPauseOrDispose {} }
    LaunchedEffect(agreed, allowed, tries) {
        if (!agreed || !allowed || problem != null) return@LaunchedEffect
        problem = onConnect(link)
        if (problem == null) onDone()
    }
    Spacer(Modifier.height(24.dp))
    when {
        !agreed -> {
            Hero(say(A.LINK_ASK, "computer" to name), null, say(A.LINK_ASK_NOTE))
            Group(link.at.map { a -> @Composable { Entry(a.substringAfter("://"), say(if (a.startsWith("https", true)) A.LINK_PUBLIC else A.LINK_NEAR), lead = Lead(R.drawable.g_laptop)) } })
            GroupNote(say(A.LINK_WARN))
            Spacer(Modifier.height(24.dp))
            Act(say(A.LINK_GO), { agreed = true }, wide = true)
        }
        !allowed -> {
            Hero(say(A.LINK_LAN_TITLE), null, say(if (refused) A.LINK_LAN_REFUSED else A.LINK_LAN_WHY))
            Act(say(if (refused) A.OPEN_SYSTEM_SETTINGS else A.END_ALLOW), { if (refused) context.openSettings() else lan.launch(Lan.PERMISSION) }, wide = true)
        }
        problem != null -> {
            Hero(say(A.LINK_FAILED, "computer" to name), null, problem!!)
            Spacer(Modifier.height(8.dp))
            Act(say(A.TRY_AGAIN), { problem = null; tries++ }, wide = true)
            Spacer(Modifier.height(10.dp))
            Act(say(A.SCAN_AGAIN), onRescan, main = false, wide = true)
        }
        else -> {
            Hero(say(A.LINK_BUSY, "computer" to name), null, say(A.LINK_BUSY_NOTE))
            Box(Modifier.fillMaxWidth().padding(top = 32.dp), Alignment.Center) { CircularProgressIndicator(color = tones.accent, trackColor = tones.track) }
        }
    }
}

fun Context.openSettings() = startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))

/** 填 Key，分两步：去它的网页拿，回来粘贴。先查一次，查得到才存。[used] 是同一家已经有的名字，[picked] 和 [at] 是换 Key 时原来选的和原来的网址。 */
@Composable
fun KeyPage(s: Service, named: Boolean, used: List<String>, picked: Int, insets: PaddingValues, onOpen: (String) -> Unit, onSave: suspend (choice: Int, name: String, key: String, site: String) -> String?, onDone: () -> Unit, at: String = "", carried: String = "") = Page(insets) {
    var site by rememberSaveable { mutableStateOf(at) }
    var choice by rememberSaveable { mutableIntStateOf(picked) }
    var name by rememberSaveable { mutableStateOf("") }
    // 不存进页面状态：Key 只在内存里留到存好为止
    var key by remember { mutableStateOf(carried) }
    // 看着像别家的 Key，提醒过一次的就不再拦
    var warned by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboard.current
    val long = say(W.ACCOUNT_NAME_TOO_LONG)
    val taken = say(W.ACCOUNT_NAME_TAKEN, "name" to name.trim())
    val nothing = say(A.KEY_PASTE_EMPTY)
    val unnamed = say(W.ACCOUNT_NAME_NEEDED)
    val words = LocalWording.current
    fun save() {
        problem = if (named && name.isBlank()) unnamed else if (named && name.trim().length > 12) long else if (named && name.trim() in used) taken else null
        if (problem != null) return
        val other = if (s.own) null else Guess.of(key)?.takeIf { it.sure || it.other != null }?.let { g -> g.other ?: words.name(g.some.first()).takeIf { g.some.first().name != s.id } }
        if (other != null && warned != key) { warned = key; problem = words[A.GUESS_WRONG, "name" to other, "host" to (s.hosts.getOrNull(choice) ?: s.hosts.first())].tight(); return }
        busy = true
        scope.launch { problem = onSave(choice, name.trim(), key.trim(), site.trim()); busy = false; if (problem == null) onDone() }
    }
    if (s.choices.isNotEmpty()) {
        T(s.choiceTitle, 14.sp, Modifier.padding(start = 16.dp, bottom = 8.dp), tones.accent, 600)
        Segments(s.choices, choice) { choice = it; problem = null }
        Spacer(Modifier.height(18.dp))
    }
    if (named) {
        Field(say(W.ACCOUNT_NAME), name, { name = it; problem = null }, say(if (s.own) A.SITE_NAME else W.ACCOUNT_NAME_EXAMPLE))
        GroupNote(say(if (s.own) A.SITE_NAME_NOTE else W.ACCOUNT_NAME_NEEDED))
        Spacer(Modifier.height(18.dp))
    }
    if (s.own) {
        Field(say(A.SITE), site, { site = it; problem = null }, "https://", KeyboardType.Uri)
        Spacer(Modifier.height(18.dp))
    }
    val page = s.pages.getOrNull(choice) ?: s.pages.firstOrNull()
    Group(listOf<@Composable () -> Unit>(
        { Entry(s.step, s.stepNote, lead = { Number(1) }) },
        { Entry(say(A.KEY_BACK), lead = { Number(2) }) },
    ))
    if (page != null) Spacer(Modifier.height(16.dp))
    if (page != null) Act(say(A.KEY_OPEN, "name" to s.site).tight(), { onOpen(page) }, main = key.isEmpty() && problem == null && !busy, wide = true)
    Spacer(Modifier.height(18.dp))
    Field(s.secret, key, { key = it; problem = null }, s.paste, KeyboardType.Password, secret = true)
    if (problem != null) T(problem!!, 14.sp, Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp).semantics { liveRegion = LiveRegionMode.Polite }, tones.critical)
    Spacer(Modifier.height(16.dp))
    Act(say(if (busy) A.KEY_CHECKING else if (key.isBlank()) A.KEY_PASTE_CHECK else A.KEY_CHECK), {
        // 只在用户点了“粘贴”时才看剪贴板
        if (key.isNotBlank()) save() else scope.launch {
            // 连着变量名一起复制的，只取 Key 那一段
            val text = clipboard.text().let { t -> if (t.any { it.isWhitespace() || it == '=' }) Guess.of(t)?.key ?: t else t }
            if (text.isEmpty()) problem = nothing else { key = text; save() }
        }
    }, main = key.isNotEmpty() || problem != null || busy, wide = true, enabled = !busy)
    s.help?.let { GroupNote(it) }
    s.caution?.let { GroupNote(it) }
    val host = if (s.own) Shelf.site(site)?.substringAfter("://") else s.hosts.getOrNull(choice) ?: s.hosts.first()
    GroupNote(if (host == null) say(A.KEY_ONLY_SITE) else say(if (s.spends) A.KEY_ONLY_SPENDS else A.KEY_ONLY, "host" to host))
}

/** 剪贴板里的字。只在用户点了“粘贴”时才看，安卓也会提示一声。 */
suspend fun Clipboard.text(): String = getClipEntry()?.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()?.trim().orEmpty()

@Composable
internal fun Number(n: Int) = tones.let { t -> Box(Modifier.size(34.dp).clipCircle(t.tonal), Alignment.Center) { T("$n", 16.sp, color = t.onTonal, weight = 600) } }

@Composable
fun EndpointPage(e: EndpointView, insets: PaddingValues, onRefresh: () -> Unit, onRescan: () -> Unit, onDrop: () -> Unit) = Page(insets) {
    val lan = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onRefresh() }
    if (e.problem != null) {
        NoticeCard(Notice(e.problem, say(A.END_STAYS))) {
            Act(
                say(when (e.fix) { EndpointView.Fix.RETRY -> A.TRY_AGAIN; EndpointView.Fix.RESCAN -> A.SCAN_AGAIN; EndpointView.Fix.ALLOW -> A.END_ALLOW }),
                when (e.fix) { EndpointView.Fix.RETRY -> onRefresh; EndpointView.Fix.RESCAN -> onRescan; EndpointView.Fix.ALLOW -> ({ lan.launch(Lan.PERMISSION) }) },
                Modifier.padding(top = 12.dp), main = false,
            )
        }
        Spacer(Modifier.height(12.dp))
    }
    Group(listOf<@Composable () -> Unit>(
        { Entry(say(A.END_STATE), end = { T(e.note, 15.sp, Modifier.widthIn(max = 230.dp), tones.text2, align = TextAlign.End) }) },
        { Entry(say(W.SYNC_ADDRESS), end = { T(e.address, 15.sp, Modifier.widthIn(max = 230.dp), tones.text2, align = TextAlign.End) }) },
    ))
    if (e.devices.isNotEmpty()) {
        GroupTitle(say(A.END_COMPUTERS))
        Group(e.devices.map { (name, seen) -> @Composable { Entry(name, seen.ifEmpty { null }, lead = Lead(R.drawable.g_laptop)) } })
    }
    GroupNote(say(A.END_PRIVACY))
    TextAct(say(W.BUTTON_DISCONNECT), onDrop, Modifier.padding(top = 16.dp), 15.sp, tones.critical)
}

@Composable
fun Field(label: String?, value: String, onChange: (String) -> Unit, hint: String, keyboard: KeyboardType = KeyboardType.Text, secret: Boolean = false, caps: Boolean = false, @DrawableRes lead: Int? = null) = Column {
    if (label != null) T(label, 14.sp, Modifier.padding(start = 16.dp, bottom = 6.dp), tones.accent, 600)
    BasicTextField(
        value, onChange, Modifier.fillMaxWidth().semantics { contentDescription = label ?: hint },
        textStyle = styleOf(16.sp, tones.text), singleLine = true, cursorBrush = SolidColor(tones.accent),
        keyboardOptions = KeyboardOptions(if (caps) KeyboardCapitalization.Characters else KeyboardCapitalization.None, false, keyboard, ImeAction.Done),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        decorationBox = { inner ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(tones.card).heightIn(min = 56.dp).padding(horizontal = 18.dp), Arrangement.Start, Alignment.CenterVertically) {
                if (lead != null) { Glyph(lead, tones.text2, 19.dp); Spacer(Modifier.size(12.dp)) }
                Box(Modifier.weight(1f)) { if (value.isEmpty()) T(hint, 16.sp, color = tones.text3, maxLines = 1); inner() }
                if (value.isNotEmpty()) Box(Modifier.size(40.dp).clickNamed(say(A.CLEAR)) { onChange("") }, Alignment.Center) { Glyph(R.drawable.g_close, tones.text2, 16.dp) }
            }
        },
    )
}
