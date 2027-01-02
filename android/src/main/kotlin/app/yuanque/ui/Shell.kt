package app.yuanque.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import app.yuanque.R
import app.yuanque.data.Haul
import app.yuanque.data.Renewal
import app.yuanque.data.Snapshot
import app.yuanque.data.Stage
import app.yuanque.data.Visit
import app.yuanque.data.key
import app.yuanque.pair.PairLink
import app.yuanque.view.AccountDetail
import app.yuanque.view.Board
import app.yuanque.view.DeskView
import app.yuanque.view.LogView
import app.yuanque.view.Look
import app.yuanque.view.Maker
import app.yuanque.view.Official
import app.yuanque.view.Range
import app.yuanque.view.Service
import app.yuanque.view.SettingsView
import app.yuanque.view.UsageView
import app.yuanque.view.WidgetFace
import app.yuanque.words.A
import app.yuanque.words.Tongue
import app.yuanque.words.say
import app.yuanque.words.tight
import app.yuliang.model.Reading
import app.yuliang.words.W
import kotlin.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable

@Serializable data object Home : NavKey
@Serializable data class OneAccount(val id: String) : NavKey
@Serializable data object Add : NavKey
@Serializable data class ToOfficial(val service: String) : NavKey
@Serializable data object Scan : NavKey
@Serializable data class Linking(val code: String, val name: String?, val at: List<String>, val ask: Boolean, val print: String? = null) : NavKey
@Serializable data class FillKey(val service: String, val account: String? = null) : NavKey
@Serializable data class Endpoint(val id: String) : NavKey
@Serializable data object AlertsPage : NavKey
@Serializable data object Network : NavKey
@Serializable data object DeskPlace : NavKey
@Serializable data object Sorting : NavKey
@Serializable data class Renewing(val id: String) : NavKey
@Serializable data object BackingUp : NavKey
@Serializable data object Restoring : NavKey

/** 界面要看的那一刻的数据。同一份数据不重复算。 */
@Stable
class Scene(val shot: Snapshot, private val maker: Maker, val now: Instant, private val version: String, private val blocked: Boolean, val tongue: Tongue, private val napping: Boolean = false, private val visits: () -> List<Visit> = { emptyList() }, /** 预览时用：走势一打开先看第几段，和现成的存档。 */ val segment: Int = 0, val old: List<Reading>? = null, /** 手机自己设了锁屏密码。 */ private val secure: Boolean = true) {
    val fresh: Boolean get() = shot.fresh
    val board: Board by lazy { maker.board(shot, now) }
    val settings: SettingsView by lazy { maker.settings(shot, now, version, blocked, napping, secure).copy(language = tongue) }
    /** 不遮金额的那一份，点了“看一眼”才用。 */
    val bare: Scene by lazy { Scene(shot, maker.bare(), now, version, blocked, tongue, napping, visits, segment, old, secure) }
    val veiled: Boolean get() = shot.settings.veil
    /** 有新版可以下载，返回版本号。 */
    val newer: String? by lazy { maker.newer(shot, version) }
    val mine: String get() = version
    val services: List<Service> by lazy { maker.services(shot) }
    val official: List<Official> by lazy { maker.official() }
    val nap: Boolean by lazy { maker.nap(shot, napping) }
    val desk: DeskView by lazy { maker.desk(shot, board, now) }
    val zone: TimeZone get() = maker.zone
    val today: LocalDate get() = now.toLocalDateTime(zone).date
    val log: LogView by lazy { maker.log(shot, visits(), now) }
    /** 换 Key 时，原来选的国内版还是国际版、哪一档套餐。 */
    fun choice(account: String?): Int = account?.let { maker.choice(shot, it) } ?: 0
    /** 换 Key 时，中转站原来的网址。 */
    fun site(account: String?): String = shot.settings.keys.firstOrNull { it.tracked.account.key == account }?.site.orEmpty()
    /** 同一家已经用掉的名字。 */
    fun names(service: String): List<String> = shot.settings.keys.filter { it.tracked.provider.name == service }.mapNotNull { it.tracked.name }
    private val details = HashMap<String, AccountDetail>()
    fun detail(id: String): AccountDetail = details.getOrPut(id) { maker.detail(shot, id, now) }
    private val usages = HashMap<Range, UsageView>()
    fun usage(range: Range): UsageView = usages.getOrPut(range) { maker.usage(shot, range, now) }

    // 看得更早的要先从存档里读出来，[past] 换了才重算
    private val longer = HashMap<Any, Pair<List<Reading>, Any>>()
    private fun <T : Any> long(key: Any, past: List<Reading>, make: () -> T): T {
        @Suppress("UNCHECKED_CAST")
        longer[key]?.let { (from, made) -> if (from === past) return made as T }
        return make().also { longer[key] = past to it }
    }
    fun detail(id: String, span: Int, past: List<Reading>): AccountDetail = if (span == 0) detail(id) else long(id to span, past) { maker.detail(shot, id, now, span, past) }
    fun usage(range: Range, past: List<Reading>): UsageView = if (range != Range.MONTH) usage(range) else long(range, past) { maker.usage(shot, range, now, past) }
}

/** 界面上能做的事。真的那一份在 [app.yuanque.Model] 里，预览时换成什么都不做的。 */
interface Deeds {
    suspend fun refresh() {}
    fun sample(on: Boolean) {}
    fun watch(id: String, on: Boolean) {}
    fun mute(id: String, muted: Boolean) {}
    fun hide(id: String, hidden: Boolean) {}
    fun remove(id: String) {}
    fun alerts(on: Boolean) {}
    fun back(on: Boolean) {}
    /** 提醒页上的几项，写的是第几个，见 [Maker.LINES] 这几张表。 */
    fun line(at: Int) {}
    fun spare(on: Boolean) {}
    fun today(on: Boolean) {}
    fun money(on: Boolean) {}
    fun quiet(on: Boolean) {}
    fun quietFrom(at: Int) {}
    fun quietTo(at: Int) {}
    fun floor(id: String, at: Int) {}
    /** 套餐哪天到期，空的是删掉。 */
    fun renewal(id: String, renewal: Renewal?) {}
    fun workdays(on: Boolean) {}
    fun clearLog() {}
    fun look(look: Look) {}
    fun wallpaper(on: Boolean) {}
    fun face(face: WidgetFace) {}
    fun language(tongue: Tongue) {}
    fun unblock() {}
    /** 请系统允许在后台刷新。 */
    fun background() {}
    fun noBackground() {}
    fun about() {}
    /** 打开系统的屏保设置，在那里选圆缺。 */
    fun dream() {}
    suspend fun connect(link: PairLink): String? = null
    /** 打开一个网页。 */
    fun open(page: String) {}
    /** 存档里更早的走势，连手头这几天的一起，从早到晚。 */
    suspend fun past(): List<Reading> = emptyList()
    /** 把走势存成表格，先让用户选存到哪里。 */
    fun export() {}
    suspend fun saveKey(service: String, account: String?, choice: Int, name: String, key: String, site: String): String? = null
    /** 网页登录走到哪一步了。 */
    val stage: StateFlow<Stage> get() = idle
    fun login(service: String, account: String?, name: String) {}
    /** 不登了，或者登录完了收拾一下。 */
    fun forgetLogin() {}
    fun drop(endpoint: String) {}
    /** 账户的先后，空的就是恢复原来的。 */
    fun order(ids: List<String>) {}
    /** 打开要验指纹。开和关都要先验一次。 */
    fun lock(on: Boolean) {}
    /** 去系统里设锁屏密码。 */
    fun secure() {}
    fun veil(on: Boolean) {}
    fun news(on: Boolean) {}
    /** 打开下载页；这一版不用再提。 */
    fun getNews() {}
    fun passNews(version: String) {}
    /** 导出、恢复走到哪一步了。[pack] 加密，[place] 选存到哪，[pick] 选文件，[unpack] 解密加回来。 */
    val haul: StateFlow<Haul> get() = still
    fun pack(password: String) {}
    fun place() {}
    fun pick() {}
    fun unpack(password: String) {}
    fun haulOver() {}
    /** 复制一段不该被别处看到的字。 */
    fun copy(secret: String) {}
}

private val idle = MutableStateFlow<Stage>(Stage.Idle)
private val still = MutableStateFlow<Haul>(Haul.Idle)

private val tabs = listOf(Triple(W.PAGE_OVERVIEW, R.drawable.g_home, 0), Triple(W.PAGE_USAGE, R.drawable.g_chart, 1), Triple(W.PAGE_SETTINGS, R.drawable.g_gear, 2))

@Composable
fun Shell(source: Scene, deeds: Deeds, stack: NavBackStack<NavKey> = rememberNavBackStack(Home), start: Int = 0, /** 每变大一次，就像用户自己拉了一下刷新。 */ nudge: Long = 0) {
    val back: () -> Unit = { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    fun go(key: NavKey) { if (stack.lastOrNull() != key) stack.add(key) }
    fun home() { while (stack.size > 1) stack.removeAt(stack.lastIndex) }
    /** 走到下一步，不留这一步：配对页和扫码页不该按返回又回去。 */
    fun swap(key: NavKey) { stack[stack.lastIndex] = key }

    // 在列表里粘贴的 Key，带到填 Key 那一页。只放在内存里，回到首页就忘掉
    var carried by remember { mutableStateOf("") }
    LaunchedEffect(stack.size) { if (stack.size == 1) carried = "" }

    Box(Modifier.fillMaxSize().background(tones.page)) {
        NavDisplay(stack, onBack = back, entryProvider = entryProvider {
            entry<Home> { Front(source, deeds, start, nudge, ::go) { carried = it } }
            entry<OneAccount> { key ->
                val account = source.board.account(key.id)
                var span by rememberSaveable { mutableStateOf(source.segment) }
                val past = pastOf(source, deeds, span > 0 && span == source.detail(key.id).spans.lastIndex)
                var sure by rememberSaveable { mutableStateOf(false) }
                var peek by rememberSaveable { mutableStateOf(false) }
                val seen = if (peek) source.bare else source
                Sub(account?.title ?: say(W.PAGE_ACCOUNTS), back) { insets ->
                    if (account != null) Pull(deeds) { AccountPage(
                        seen.board.account(key.id) ?: account, seen.detail(key.id, span, past ?: emptyList()), insets, { span = it }, past == null,
                        onWatch = { deeds.watch(key.id, it) }, onAlerts = { deeds.mute(key.id, !it) }, onShown = { deeds.hide(key.id, !it) },
                        onKey = { go(FillKey(key.id.substringBefore('/'), key.id)) }, onRemove = { sure = true }, onFloor = { deeds.floor(key.id, it) }, onRenewal = { go(Renewing(key.id)) },
                        peeking = source.veiled && peek, onPeek = { peek = !peek },
                    ) }
                }
                if (sure) Sure(say(W.ACCOUNT_REMOVE_TITLE, "name" to account?.title.orEmpty()).tight(), say(if (account?.login == true) A.LOGIN_REMOVE else W.ACCOUNT_REMOVE_KEY), say(W.BUTTON_REMOVE), { sure = false }) { sure = false; back(); deeds.remove(key.id) }
            }
            entry<Renewing> { key -> Sub(say(A.RENEW), back) { RenewalPage(source.detail(key.id).renewal, source.today, source.board.account(key.id)?.quotas?.isNotEmpty() == true, source.settings.blocked, it, deeds::unblock) { r -> deeds.renewal(key.id, r) } } }
            entry<Add> { Sub(say(W.PAGE_ADD_ACCOUNT), back) { AddPage(source.services, source.official, it, { s -> go(FillKey(s)) }, { s -> go(ToOfficial(s)) }) { carried = it } } }
            entry<ToOfficial> { key -> source.official.find { it.id == key.service }?.let { o -> Sub(o.name, back) { OfficialPage(o, source.settings.endpoints, it, deeds::open, { go(Scan) }, { id -> go(Endpoint(id)) }) } } }
            entry<Scan> { Sub(say(A.SCAN), back) { ScanPage(it) { link -> swap(Linking(link.code, link.name, link.at, false, link.print)) } } }
            entry<Linking> { key -> Sub(say(A.ADD_COMPUTER), back) { LinkPage(PairLink(key.code, key.name, key.at, key.print), key.ask, it, deeds::connect, { home() }, { swap(Scan) }) } }
            entry<FillKey> { key ->
                // 进来时是什么样就一直是什么样：存好的那一刻账户多了一个，页面不该跟着变
                val service = remember { source.services.firstOrNull { it.id == key.service } }
                val names = remember { source.names(key.service) }
                val login = service?.login
                if (login != null) Sub(service.name, { deeds.forgetLogin(); back() }) { insets ->
                    val stage by deeds.stage.collectAsState()
                    LoginPage(
                        service, login, stage, key.account == null && service.added > 0, names, insets, deeds::open, { name -> deeds.login(key.service, key.account, name) }, deeds::forgetLogin,
                    ) { deeds.forgetLogin(); if (key.account == null) home() else back() }
                } else Sub(service?.name ?: say(W.BUTTON_ADD_KEY), back) { insets ->
                    // 第二个账户才要起名字，好和第一个分开
                    if (service != null) KeyPage(service, key.account == null && (service.added > 0 || service.own), names, source.choice(key.account), insets, deeds::open, { choice, name, text, site -> deeds.saveKey(key.service, key.account, choice, name, text, site) }, { if (key.account == null) home() else back() }, source.site(key.account), if (key.account == null) carried else "")
                }
            }
            entry<AlertsPage> { Sub(say(W.SETTINGS_ALERTS), back) { AlertsPage(source.settings, it, deeds) } }
            // 不管系统是深色还是浅色，摆在桌边都是黑底
            entry<DeskPlace> { YuanqueTheme(true, false) { DeskPage(source.desk, source.now, source.zone, back) } }
            entry<Sorting> { Sub(say(A.ORDER_TITLE), back) { OrderPage(source.board.accounts, source.shot.settings.order.isNotEmpty(), it, deeds::order) } }
            entry<BackingUp> {
                val haul by deeds.haul.collectAsState()
                // 加密好了就请系统问一句存到哪
                LaunchedEffect(haul) { if (haul == Haul.Packed) deeds.place() }
                Sub(say(A.BACKUP), { deeds.haulOver(); back() }) { BackupPage(source.settings, haul, it, deeds::pack, deeds::copy, { deeds.haulOver(); back() }) }
            }
            entry<Restoring> {
                val haul by deeds.haul.collectAsState()
                Sub(say(A.RESTORE), { deeds.haulOver(); back() }) { RestorePage(haul, it, deeds::pick, deeds::unpack) { deeds.haulOver(); home() } }
            }
            entry<Network> { Sub(say(A.LOG), back) { LogPage(source.log, it, deeds::clearLog) } }
            entry<Endpoint> { key ->
                val end = source.settings.endpoints.firstOrNull { it.id == key.id }
                var sure by rememberSaveable { mutableStateOf(false) }
                val scope = rememberCoroutineScope()
                Sub(end?.name ?: say(A.SETTINGS_CONNECTIONS), back) { insets -> if (end != null) EndpointPage(end, insets, { scope.launch { deeds.refresh() } }, { go(Scan) }, { sure = true }) }
                if (sure) Sure(say(A.END_DROP_TITLE, "computer" to end?.name.orEmpty()), say(A.END_DROP_NOTE), say(W.BUTTON_DISCONNECT), { sure = false }) { sure = false; back(); deeds.drop(key.id) }
            }
        })
    }
}

@Composable
private fun Front(source: Scene, deeds: Deeds, start: Int, nudge: Long, go: (NavKey) -> Unit, onPaste: (String) -> Unit) {
    if (source.fresh) {
        FirstPage(source.services, source.official, WindowInsets.safeDrawing.asPaddingValues(), { go(FillKey(it)) }, { go(ToOfficial(it)) }, onPaste, { go(Restoring) }, { deeds.sample(true) })
        return
    }
    var tab by rememberSaveable { mutableStateOf(start) }
    LaunchedEffect(nudge) { if (nudge > 0) tab = 0 }
    var range by rememberSaveable { mutableStateOf(if (source.segment > 0) Range.entries[source.segment] else Range.WEEK) }
    var choosing by rememberSaveable { mutableStateOf<String?>(null) }
    var peek by rememberSaveable { mutableStateOf(false) }
    val body: @Composable (PaddingValues) -> Unit = { insets ->
        AnimatedContent(tab, transitionSpec = { fadeIn(tween(180, 60)) togetherWith fadeOut(tween(60)) }, label = "tab") { at ->
            when (at) {
                0 -> Pull(deeds, nudge) { again -> OverviewPage(source.board, insets, { go(OneAccount(it)) }, { go(Add) }, { deeds.sample(false) }, if (source.nap) deeds::background else null, deeds::noBackground, again, { go(Sorting) }, deeds::order,
                    source.newer?.takeIf { !source.nap }?.let { v -> Newest(v, source.mine, deeds::getNews) { deeds.passNews(v) } }) { go(DeskPlace) } }
                1 -> UsagePage((if (peek) source.bare else source).usage(range, pastOf(source, deeds, range == Range.MONTH) ?: emptyList()), insets, deeds::export, source.veiled, peek, { peek = !peek }) { range = it }
                else -> SettingsPage(
                    source.settings, insets, { go(AlertsPage) }, deeds::workdays, { go(DeskPlace) }, deeds::dream, deeds::unblock, deeds::background, { choosing = "look" }, deeds::wallpaper, { choosing = "face" }, { choosing = "language" },
                    { go(Endpoint(it)) }, { go(Scan) }, { go(Network) }, deeds::about,
                    deeds::lock, deeds::secure, deeds::veil, { go(BackingUp) }, { go(Restoring) }, deeds::news,
                )
            }
        }
    }
    val safe = WindowInsets.safeDrawing.asPaddingValues()
    val way = LocalLayoutDirection.current
    BoxWithConstraints {
        if (maxWidth < 600.dp) Column {
            Box(Modifier.weight(1f)) { body(PaddingValues(safe.calculateStartPadding(way), safe.calculateTopPadding(), safe.calculateEndPadding(way), 0.dp)) }
            Row(Modifier.fillMaxWidth().background(tones.nav).padding(bottom = safe.calculateBottomPadding()).heightIn(min = 72.dp).selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
                tabs.forEach { (name, glyph, i) -> Tab(say(name), glyph, i == tab, Modifier.weight(1f)) { tab = i } }
            }
        } else Row {
            Column(Modifier.fillMaxHeight().background(tones.nav).padding(start = safe.calculateStartPadding(way), top = safe.calculateTopPadding(), bottom = safe.calculateBottomPadding()).width(88.dp).selectableGroup(), Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
                tabs.forEach { (name, glyph, i) -> Tab(say(name), glyph, i == tab, Modifier.fillMaxWidth()) { tab = i } }
            }
            Box(Modifier.weight(1f)) { body(PaddingValues(0.dp, safe.calculateTopPadding(), safe.calculateEndPadding(way), safe.calculateBottomPadding())) }
        }
    }
    when (choosing) {
        "look" -> Choose(say(W.SETTINGS_THEME), Look.entries.map { say(it.title) }, source.settings.look.ordinal, { choosing = null }) { deeds.look(Look.entries[it]); choosing = null }
        "face" -> Choose(say(A.SETTINGS_FACE), WidgetFace.entries.map { say(it.title) }, source.settings.face.ordinal, { choosing = null }) { deeds.face(WidgetFace.entries[it]); choosing = null }
        "language" -> Choose(say(W.SETTINGS_LANGUAGE), Tongue.entries.map { say(it.title) }, source.tongue.ordinal, { choosing = null }) { choosing = null; deeds.language(Tongue.entries[it]) }
    }
}

/** 看 30 天的时候才去读存档。还在读就是 null。 */
@Composable
private fun pastOf(source: Scene, deeds: Deeds, want: Boolean): List<Reading>? = produceState<List<Reading>?>(if (want) source.old else emptyList(), source.shot, want) { if (want) value = deeds.past() }.value

/** 往下拉就再查一次。页面里的“刷新”用的是同一个动作。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Pull(deeds: Deeds, nudge: Long = 0, content: @Composable (() -> Unit) -> Unit) {
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val again: () -> Unit = { if (!busy) scope.launch { busy = true; try { deeds.refresh() } finally { busy = false } } }
    // 转了屏不再刷一遍
    var done by rememberSaveable { mutableLongStateOf(0) }
    LaunchedEffect(nudge) { if (nudge > done) { done = nudge; again() } }
    PullToRefreshBox(busy, again) { content(again) }
}

@Composable
private fun Tab(name: String, glyph: Int, on: Boolean, modifier: Modifier, onClick: () -> Unit) =
    Column(modifier.selectable(on, role = Role.Tab, onClick = onClick).padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(56.dp, 32.dp).clip(CircleShape).background(if (on) tones.tonal else Color.Transparent), Alignment.Center) { Glyph(glyph, if (on) tones.onTonal else tones.text2, 20.dp) }
        T(name, 12.sp, Modifier.padding(top = 3.dp), if (on) tones.text else tones.text2, if (on) 700 else 500, maxLines = 1)
    }

/** 二级页面：左上角返回，标题在旁边。 */
@Composable
private fun Sub(title: String, onBack: () -> Unit, content: @Composable (PaddingValues) -> Unit) {
    val safe = WindowInsets.safeDrawing.asPaddingValues()
    val way = LocalLayoutDirection.current
    Column(Modifier.fillMaxSize().background(tones.page).padding(top = safe.calculateTopPadding())) {
        val name = say(A.BACK)
        Row(Modifier.padding(start = safe.calculateStartPadding(way) + 4.dp, end = 16.dp).heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(CircleShape).selectable(false, role = Role.Button, onClick = onBack).semantics { contentDescription = name }, Alignment.Center) { Glyph(R.drawable.g_back, size = 20.dp) }
            T(title, 22.sp, Modifier.padding(start = 6.dp).weight(1f, false), weight = 500, maxLines = 1)
        }
        content(PaddingValues(safe.calculateStartPadding(way), 0.dp, safe.calculateEndPadding(way), safe.calculateBottomPadding()))
    }
}

@Composable
fun Sure(title: String, body: String, yes: String, onNo: () -> Unit, onYes: () -> Unit) = AlertDialog(
    onNo, { TextAct(yes, onYes, size = 15.sp, color = tones.critical) }, dismissButton = { TextAct(say(W.BUTTON_CANCEL), onNo, size = 15.sp) },
    title = { T(title, 20.sp, weight = 600) }, text = { T(body, 15.sp, color = tones.text2) }, containerColor = tones.card,
)

@Composable
fun Choose(title: String, options: List<String>, on: Int, onNo: () -> Unit, onPick: (Int) -> Unit) = AlertDialog(
    onNo, { TextAct(say(W.BUTTON_CANCEL), onNo, size = 15.sp) }, title = { T(title, 20.sp, weight = 600) }, containerColor = tones.card,
    text = {
        Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
            options.forEachIndexed { i, name ->
                Row(Modifier.fillMaxWidth().clip(CircleShape).selectable(i == on, role = Role.RadioButton) { onPick(i) }.height(52.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(i == on, null, colors = RadioButtonDefaults.colors(tones.accent, tones.text2))
                    Spacer(Modifier.width(14.dp))
                    T(name, 16.sp)
                }
            }
        }
    },
)
