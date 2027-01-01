package app.yuanque.desktop.host

import app.yuliang.forecast.Alert
import app.yuliang.forecast.AlertEngine
import app.yuliang.forecast.AlertMemory
import app.yuliang.forecast.Overview
import app.yuliang.model.Account
import app.yuliang.model.Book
import app.yuliang.model.BookData
import app.yuliang.model.Ledger
import app.yuliang.model.Provider
import app.yuliang.model.Reading
import app.yuliang.model.Spend
import app.yuliang.model.Tracked
import app.yuliang.model.TrackedRanOut
import app.yuliang.model.TrackedReading
import app.yuliang.model.Trouble
import app.yuliang.net.AddressProblem
import app.yuliang.net.BalanceApi
import app.yuliang.net.DeviceInfo
import app.yuliang.net.PairCode
import app.yuliang.net.YuliangApi
import app.yuliang.net.wireJson
import app.yuliang.parse.ClaudeUsage
import app.yuliang.parse.Region
import app.yuliang.words.Wording
import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.net.InetAddress
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** 一个账户现在问不问得到。[problem] 为空就是正常，[misses] 是连着几次没问到。 */
data class Link(val problem: Problem? = null, val okAt: Instant? = null, val fix: Fix? = null, val plan: String? = null, val misses: Int = 0)

data class AppState(
    val config: Config,
    /** 这台电脑的和后端拿来的，合在一起。 */
    val ledger: Ledger = Ledger.EMPTY,
    /** 按账户编号，只有这台电脑自己的账户。还没问过的没有。 */
    val links: Map<String, Link> = emptyMap(),
    val setup: ClaudeSetup.State = ClaudeSetup.State.NOT_FOUND,
    val heard: ClaudeSetup.Heard = ClaudeSetup.Heard.NEVER,
    /** Claude Code 的设置里填了别家的地址或 Key。额度照样问得到，但要说清楚现在用的不是它。 */
    val elsewhere: Boolean = false,
    /** 上次和后端来回成了的时间，和没成的原因。 */
    val syncedAt: Instant? = null,
    val offline: Offline? = null,
    /** “同步到手机”开着没有，连过哪些手机。 */
    val serving: Serving = Serving(),
) {
    fun local(account: Account): LocalAccount? = config.accounts.firstOrNull { it.account == account }
    fun link(account: Account): Link? = local(account)?.let { links[it.id] }

    /** 所有账户。 */
    fun everything(now: Instant): Overview = overview(now, emptySet())

    /** 概览和托盘面板看的：藏起来的不算。 */
    fun overview(now: Instant): Overview = overview(now, config.hidden.toSet())

    private fun overview(now: Instant, hidden: Set<Account>) =
        Overview.from(ledger.readings.filter { it.owner !in hidden }, now, ledger.order) { ledger.isLost(it, now) }

    /** 现在读不到的原因。几台电脑都在看的，有一台读得到就没有。 */
    fun troubleOf(account: Account): Trouble? = ledger.line(account)?.trouble

    companion object {
        /**
         * 这台电脑自己的，读数旧了而且问不到才算；用别的供应商时一问就知道，不用等它变旧。
         * Codex 没有命令、只能看日志时，平时不用它就不会有新读数，那不算出错。
         */
        fun troubleOf(link: Link?, seen: Instant?, now: Instant): Trouble? = link?.problem?.takeIf {
            it != Problem.LOGS_ONLY && it != Problem.NO_LIMIT && (it == Problem.SWITCHED || (seen != null && now - seen > Reading.STALE_AFTER))
        }?.trouble
    }
}

/** 给手机扫的码：配对码，和手机该去连的地址。 */
data class Invite(val code: PairCode, val name: String, val at: List<String>) {
    val link: String get() = Phones.link(code.code, name, at)
}

/** 定时采集、存盘、同步和提醒。界面只看 [state]。 */
class Engine(
    private val scope: CoroutineScope,
    val home: Home,
    private val http: HttpClient,
    private val notify: (Alert, Overview) -> Unit,
    private val usageLog: UsageLog = UsageLog(),
    private val codex: CodexCollector = CodexCollector(),
    val claudeSetup: ClaudeSetup = ClaudeSetup(home),
) {
    val secrets = Secrets(home)
    private val statusLine = ClaudeCollector(home)
    private val claude = ClaudeCli(home)
    private val grok = GrokCollector()
    private val copilot = CopilotCollector()
    private val kiro = KiroCollector()
    private val sync = Sync(home, http)
    private val phones = Phones(home, name = { deviceName }) { mine() }
    private val lock = Any()
    private val wakes = mutableMapOf<String, Channel<Unit>>()
    private val askedAt = java.util.concurrent.ConcurrentHashMap<String, Instant>()
    private var expectUntil = Instant.DISTANT_PAST
    private var alerts = home.read("alerts.json")?.let { runCatching { wireJson.decodeFromString(AlertMemory.serializer(), it) }.getOrNull() } ?: AlertMemory()

    private val _state: MutableStateFlow<AppState>
    val state: StateFlow<AppState>

    /** 这台电脑自己读到的。 */
    private val book: Book

    init {
        val config = home.loadConfig(secrets::hasOldKey)
        val accounts = config.accounts.map { Tracked(it.id, it.provider, it.name) }
        fun <T> lines(name: String, read: (String) -> T) = home.read(name).orEmpty().lineSequence().filter { it.length > 1 }.mapNotNull { runCatching { read(it) }.getOrNull() }.toList()
        book = Book(BookData(accounts, lines(READINGS) { wireJson.decodeFromString(TrackedReading.serializer(), it) }, emptyList(), lines(RAN_OUT) { wireJson.decodeFromString(TrackedRanOut.serializer(), it) }))
        if (home.read(READINGS) == null) {
            // 从“余量”升级来的，以前的读数没有编号，算在没起名字的账户上
            val old = lines("history.jsonl") { wireJson.decodeFromString(Reading.serializer(), it) }.groupBy { it.provider }
            config.accounts.filter { it.name == null }.forEach { a -> old[a.provider]?.let { book.record(a.id, it) } }
            rewrite()
        }
        _state = MutableStateFlow(AppState(config, Ledger.of(book, sync.book), setup = claudeSetup.state(), heard = claudeSetup.heard))
        state = _state
        Terminal.cleanUp(home)
    }

    fun start() {
        scope.launch(Dispatchers.IO) { secrets.look() }
        every(3.seconds) { first(Provider.CLAUDE_CODE)?.let { accept(it, statusLine.poll()) } }
        every(15.seconds) { of(Provider.CODEX).forEach { accept(it, codex.pollLogs(it)) } }
        every(30.seconds) { checkAlerts() }
        every(1.minutes) {
            val (setup, heard, elsewhere) = Triple(claudeSetup.state(), claudeSetup.heard, claudeSetup.usesAnotherProvider())
            _state.update { it.copy(setup = setup, heard = heard, elsewhere = elsewhere) }
        }
        // 差一步就能用的时候问得勤一点，装好、登录完很快就能看到。同一家的几个账户一个接一个问，不同时开几个程序
        ask(Provider.CLAUDE_CODE, 5.minutes) { claude.ask(it) }
        ask(Provider.CODEX, 10.minutes) { codex.ask(it) }
        ask(Provider.GROK, 10.minutes) { grok.ask() }
        ask(Provider.COPILOT, 10.minutes) { copilot.ask() }
        // kiro-cli 每问一次会留下一条空会话，所以一小时才问一次
        ask(Provider.KIRO, 1.hours) { kiro.ask() }
        every({ keyGap }, KEYS) { askKeys() }
        every({ 1.minutes }, SERVER) {
            syncNow()
            // Claude Code 干活时每几秒就有新读数，攒一攒再推
            delay(10.seconds)
        }
        scope.launch { phones.state.collect { now -> _state.update { it.copy(serving = now) } } }
        scope.launch(Dispatchers.IO) { listen() }
        // 手机上也要看用量。没有手机要看就不数
        every({ 10.minutes }, NEARBY) { if (phones.state.value.port != null) countUsage() }
        every(6.hours) { synchronized(lock) { book.prune(Clock.System.now()); rewrite() } }
    }

    private fun of(provider: Provider) = state.value.config.of(provider)
    private fun first(provider: Provider) = of(provider).firstOrNull { it.dir == null }

    /** 同一家的几个账户轮流问，各有各的间隔。点了刷新就全部问一遍。 */
    private fun ask(provider: Provider, usual: Duration, ask: (LocalAccount) -> Answer) = every({ of(provider).minOfOrNull { wait(it, usual) } ?: 1.hours }, provider.name) { woken ->
        for (account in of(provider)) if (woken || wait(account, usual) <= Duration.ZERO) { val answer = ask(account); askedAt[account.id] = Clock.System.now(); take(account, answer) }
    }

    /** 还要等多久才再问。差一步就能用的时候问得勤一点，装好、登录完很快就能看到；一直问不到就越问越稀，最多隔半小时。 */
    private fun wait(account: LocalAccount, usual: Duration): Duration {
        val at = askedAt[account.id] ?: return Duration.ZERO
        val link = state.value.links[account.id]
        val gap = when {
            link?.problem == null -> usual
            link.fix != null && link.problem != Problem.SWITCHED -> if (Clock.System.now() < expectUntil) 10.seconds else 1.minutes
            else -> slower(usual, link.misses)
        }
        return at + gap - Clock.System.now()
    }

    /** 用户正在另一个窗口里安装或登录，接下来几分钟盯紧一点。 */
    fun expect() {
        expectUntil = Clock.System.now() + 10.minutes
        Provider.entries.forEach { wake(it.name) }
    }

    /** 马上全部再查一次。 */
    fun refresh() = wakes.keys.toList().forEach(::wake)

    fun configure(change: (Config) -> Config) {
        synchronized(lock) {
            val after = change(state.value.config)
            _state.update { it.copy(config = after) }
            home.saveConfig(after)
        }
    }

    /** 接入或者断开 Claude Code 的终端状态栏。它的设置文件是坏的时返回 false。 */
    fun connectLine(on: Boolean, wording: Wording): Boolean {
        val done = try { if (on) claudeSetup.connect(wording) else claudeSetup.disconnect(); true } catch (_: ClaudeSetup.Broken) { false }
        _state.update { it.copy(setup = claudeSetup.state(), heard = claudeSetup.heard) }
        return done
    }

    // ---- 账户 ----

    /** 加上这台电脑平时用的那个。 */
    fun track(provider: Provider) {
        if (first(provider) == null) add(LocalAccount(Tracked.newId(), provider))
        wake(provider.name)
    }

    private fun add(account: LocalAccount) {
        synchronized(lock) { book.put(Tracked(account.id, account.provider, account.name)) }
        configure { it.copy(accounts = it.accounts + account).show(account.account, true) }
        publish()
    }

    fun rename(id: String, name: String) {
        val clean = Tracked.clean(name)
        synchronized(lock) { book[id]?.let { book.put(it.copy(name = clean)) } }
        configure { it.renamed(id, clean) }
        publish()
        wake(SERVER)
    }

    /** 不再跟踪，历史删掉。圆缺自己建的目录先让官方程序退出登录再删，用户自己的目录不动。 */
    suspend fun remove(id: String) = withContext(Dispatchers.IO) {
        val account = state.value.config.accounts.firstOrNull { it.id == id } ?: return@withContext
        configure { c -> c.copy(accounts = c.accounts.filter { it.id != id }, hidden = c.hidden - account.account, muted = c.muted - account.account) }
        synchronized(lock) { book.remove(id); rewrite() }
        _state.update { it.copy(links = it.links - id) }
        if (account.provider.keyed) secrets.setKey(account, "")
        if (account.owned) { signOut(account); deleteDir(account) }
        publish()
        wake(SERVER)
    }

    private fun signOut(account: LocalAccount) {
        if (account.provider == Provider.CLAUDE_CODE) claude.find()?.let { claude.signOut(it, account) } else codex.find()?.let { codex.signOut(it, account) }
    }

    /** 只删圆缺自己建在数据文件夹里的。 */
    private fun deleteDir(account: LocalAccount) {
        val dir = File(account.dir ?: return).canonicalFile
        val root = home.file(folder(account.provider)).toFile().canonicalFile
        if (account.owned && dir.parentFile == root && dir.name == account.id) dir.deleteRecursively()
    }

    private fun folder(provider: Provider) = if (provider == Provider.CLAUDE_CODE) "claude" else "codex"

    /** 再登录一个账号：建好单独的目录。没登录成的用 [abandon] 收走，不留空账户。没装官方程序时返回 null。 */
    fun prepare(provider: Provider, name: String): Pair<LocalAccount, Fix>? {
        val program = (if (provider == Provider.CLAUDE_CODE) claude.find() else codex.find()) ?: return null
        val id = Tracked.newId()
        val dir = home.file("${folder(provider)}/$id").toFile()
        dir.mkdirs()
        Home.private(dir.parentFile.toPath(), "rwx------")
        Home.private(dir.toPath(), "rwx------")
        return LocalAccount(id, provider, Tracked.clean(name), dir.path, owned = true).let { it to Fix.login(provider, program, it.dir) }
    }

    /** 每 3 秒问一次登录好了没有，最多等 10 分钟。登录好了就加进来，返回 true。 */
    suspend fun awaitLogin(account: LocalAccount): Boolean = withContext(Dispatchers.IO) {
        withTimeoutOrNull(10.minutes) {
            while (!signedIn(account)) delay(3.seconds)
            add(account)
            wake(account.provider.name)
            true
        } ?: false
    }

    private fun signedIn(account: LocalAccount): Boolean =
        if (account.provider == Provider.CLAUDE_CODE) claude.find()?.let { ClaudeUsage.loginOf(claude.status(it, account)) } != null else codex.find()?.let { codex.signedIn(it, account) } == true

    fun abandon(account: LocalAccount) { if (state.value.config.accounts.none { it.id == account.id }) deleteDir(account) }

    /** 直接用用户已经分好的目录，只读它。 */
    fun adopt(provider: Provider, name: String, dir: String) {
        add(LocalAccount(Tracked.newId(), provider, Tracked.clean(name), dir))
        wake(provider.name)
    }

    /** 加一个用 Key 的账户，或者给已有的换 Key。里面有不能存的字符时返回 false。 */
    fun saveKey(provider: Provider, key: String, region: Region?, name: String = "", existing: LocalAccount? = null): Boolean {
        val account = existing?.copy(region = region ?: existing.region) ?: LocalAccount(Tracked.newId(), provider, Tracked.clean(name), region = region)
        try { secrets.setKey(account, key) } catch (_: IllegalArgumentException) { return false }
        if (existing == null) add(account) else configure { c -> c.copy(accounts = c.accounts.map { if (it.id == account.id) account else it }) }
        _state.update { it.copy(links = it.links - account.id) }
        keyGap = KEY_GAP
        wake(KEYS)
        return true
    }

    // ---- 采集 ----

    private var keyGap = KEY_GAP

    private suspend fun askKeys() {
        val api = BalanceApi(http)
        var failed = false
        for (account in state.value.config.accounts.filter { it.provider.keyed }) {
            val key = secrets.key(account)
            if (key == null) { take(account, Answer(problem = Problem.BAD_KEY, fix = Fix(FixKind.KEY, account.provider))); continue }
            val answer = try {
                val got = api.ask(account.provider, key, Clock.System.now(), account.region ?: Region.CHINA)
                when (got.trouble) {
                    null -> if (got.readings.isEmpty() && account.provider == Provider.OPENROUTER) Answer(problem = Problem.NO_LIMIT) else Answer(got.readings)
                    Trouble.BAD_KEY -> Answer(problem = Problem.BAD_KEY, fix = Fix(FixKind.KEY, account.provider))
                    else -> Answer(problem = Problem.NO_NUMBERS)
                }
            } catch (e: Exception) {
                Offline.of(e) ?: throw e
                Answer(problem = Problem.OFFLINE)
            }
            failed = failed || answer.problem?.trouble == Trouble.FAILED && answer.problem != Problem.NO_LIMIT
            take(account, answer)
        }
        // 连着失败就慢慢拉长到 30 分钟
        keyGap = if (failed) (keyGap * 2).coerceAtMost(30.minutes) else KEY_GAP
    }

    private fun take(account: LocalAccount, answer: Answer) {
        accept(account, answer.readings)
        _state.update { s ->
            // 问的时候账户可能刚被移除
            if (s.config.accounts.none { it.id == account.id }) return@update s
            val old = s.links[account.id]
            s.copy(links = s.links + (account.id to Link(answer.problem, if (answer.problem == null) Clock.System.now() else old?.okAt, answer.fix, answer.plan ?: old?.plan, if (answer.problem == null) 0 else (old?.misses ?: 0) + 1)))
        }
        publish()
    }

    private fun accept(account: LocalAccount, readings: List<Reading>) {
        if (readings.isEmpty()) return
        val changed = synchronized(lock) {
            val before = book.ranOutCount(account.id)
            val fresh = book.record(account.id, readings)
            if (fresh) home.append(READINGS, readings.joinToString("") { wireJson.encodeToString(TrackedReading.serializer(), TrackedReading(account.id, it)) + "\n" })
            if (book.ranOutCount(account.id) != before) saveRanOut()
            fresh
        }
        if (!changed) return
        publish()
        wake(SERVER)
        checkAlerts()
    }

    /** 从会话日志里数最近 31 天的用量。第一次要几秒。 */
    suspend fun countUsage(): List<Spend> = withContext(Dispatchers.IO) {
        val now = Clock.System.now()
        val counted = state.value.config.accounts.associate { it.id to usageLog.read(it, now) }.filterValues { it.isNotEmpty() }
        synchronized(lock) { counted.forEach { (id, hours) -> book.spend(id, hours) } }
        publish()
        state.value.ledger.usage
    }

    /** 账户名单里的套餐和读不到的原因跟着最新情况走，再把两本合起来给界面。 */
    private fun publish() {
        val now = Clock.System.now()
        val ledger = synchronized(lock) {
            for (a in state.value.config.accounts) {
                val link = state.value.links[a.id]
                book.put(Tracked(a.id, a.provider, a.name, link?.plan, AppState.troubleOf(link, book.lastSeen(a.id), now)))
            }
            Ledger.of(book, sync.book)
        }
        _state.update { it.copy(ledger = ledger) }
    }

    // ---- 提醒 ----

    private fun checkAlerts() {
        val now = Clock.System.now()
        val everything = state.value.everything(now)
        val fired = synchronized(lock) {
            val (next, fired) = AlertEngine.evaluate(alerts, everything, now)
            if (next != alerts) {
                alerts = next
                home.write("alerts.json", wireJson.encodeToString(AlertMemory.serializer(), next))
            }
            fired
        }
        val config = state.value.config
        fired.filter { it.owner !in config.muted && if (it.level == AlertEngine.BACK) config.back else config.alerts }.forEach { notify(it, everything) }
    }

    // ---- 同步 ----

    val deviceName: String get() = state.value.config.device.ifBlank { hostName }

    /**
     * 先试通再保存。[AddressProblem] 是地址写得不对，[Offline] 是连不上，都为空就成了。空地址是断开。
     * [code] 是后端上打印的配对码；已经配过对、地址没换的可以不填。以前用 device add 得到的令牌也认。
     */
    suspend fun saveServer(address: String, code: String): Pair<AddressProblem?, Offline?> {
        if (address.isBlank()) {
            secrets.set(Secrets.SERVER, "")
            configure { it.copy(server = "") }
            synchronized(lock) { sync.reset("") }
            _state.update { it.copy(offline = null, syncedAt = null) }
            publish()
            withContext(Dispatchers.IO) { listen() }
            return null to null
        }
        YuliangApi.check(address)?.let { return it to null }
        val clean = address.trim().trimEnd('/')
        val typed = code.filterNot { it.isWhitespace() || it == '-' }
        val secret = when {
            typed.isEmpty() -> secrets.get(Secrets.SERVER)?.takeIf { clean == state.value.config.server } ?: return null to Offline(OfflineKind.NO_CODE)
            CODE.matches(typed.uppercase()) -> sync.claim(clean, typed.uppercase(), deviceName).let { (token, problem) -> token ?: return null to problem }
            else -> typed
        }
        sync.test(clean, secret)?.let { return null to if (typed.isNotEmpty() && it.status == 401) Offline(OfflineKind.OLD_CODE) else it }
        try { secrets.set(Secrets.SERVER, secret) } catch (_: IllegalArgumentException) { return null to Offline(OfflineKind.OLD_CODE) }
        configure { it.copy(server = clean) }
        withContext(Dispatchers.IO) { listen() }
        _state.update { it.copy(offline = null, syncedAt = null) }
        wake(SERVER)
        return null to null
    }

    /** 给别的设备看的这一份。没装的工具不算跟踪着，那边不用看到它。 */
    private fun mine(): BookData = synchronized(lock) { book.data }.let { data ->
        val gone = data.accounts.filter { a -> state.value.links[a.id].let { it == null || it.problem == Problem.MISSING } && data.readings.none { it.account == a.id } }.map { it.id }.toSet()
        data.copy(accounts = data.accounts.filter { it.id !in gone })
    }

    /** 打开或者关上“同步到手机”。返回 false 是开不了端口。 */
    suspend fun servePhones(on: Boolean): Boolean = withContext(Dispatchers.IO) {
        configure { it.copy(phones = on) }
        listen().also { opened -> if (!opened) configure { it.copy(phones = false) } }
    }

    /** 该听的时候才听：打开了，而且没有自己的后端。有后端时手机连后端，这台电脑不用听。 */
    private fun listen(): Boolean {
        val wanted = state.value.config.let { it.phones && it.server.isEmpty() }
        if (!wanted) { phones.stop(); return true }
        if (phones.state.value.port != null) return true
        return phones.start().also { if (it) wake(NEARBY) }
    }

    /** 不再监听。测试完了用，程序退出时系统会收走端口。 */
    fun close() = phones.stop()

    fun forgetPhone(id: String) = phones.remove(id)

    /**
     * 一个新的配对码。有自己的后端时，码是后端给的，手机去连后端，在哪里都能看；没有就连这台电脑。
     * 后端要不到码时返回原因。
     */
    suspend fun invite(): Pair<Invite?, Offline?> = withContext(Dispatchers.IO) {
        val address = state.value.config.server
        if (address.isEmpty()) return@withContext Invite(phones.invite(), deviceName, nearby()) to null
        val token = secrets.get(Secrets.SERVER) ?: return@withContext null to Offline(OfflineKind.STATUS, 401)
        try { Invite(sync.pair(address, token), deviceName, listOf(address)) to null } catch (e: Exception) { null to (Offline.of(e) ?: throw e) }
    }

    /** 手机在局域网里找到这台电脑的地址。换了网络会变。 */
    fun nearby(): List<String> = phones.state.value.port?.let(Lan::addresses).orEmpty()

    private suspend fun syncNow() {
        val config = state.value.config
        val address = config.server.ifEmpty { return }
        val token = secrets.get(Secrets.SERVER) ?: return _state.update { it.copy(offline = Offline(OfflineKind.STATUS, 401)) }
        // 手机上也要看用量，所以推之前数一遍，之后只读日志里新加的
        countUsage()
        try {
            sync.run(address, token, mine(), DeviceInfo(deviceName, "linux"), lock)
            _state.update { it.copy(syncedAt = Clock.System.now(), offline = null) }
        } catch (e: Exception) {
            val why = Offline.of(e) ?: throw e
            _state.update { it.copy(offline = why) }
        }
        publish()
    }

    // ---- 存盘 ----

    private fun rewrite() {
        home.write(READINGS, book.data.readings.joinToString("") { wireJson.encodeToString(TrackedReading.serializer(), it) + "\n" })
        saveRanOut()
    }

    private fun saveRanOut() = home.write(RAN_OUT, book.data.ranOut.joinToString("") { wireJson.encodeToString(TrackedRanOut.serializer(), it) + "\n" })

    private fun wake(name: String) { wakes[name]?.trySend(Unit) }

    private fun every(gap: Duration, work: suspend () -> Unit) = every({ gap }, null) { work() }

    /** [work] 知道自己是被叫醒的（刚打开时也算），还是到点了。 */
    private fun every(gap: () -> Duration, name: String?, work: suspend (Boolean) -> Unit) {
        val signal = Channel<Unit>(Channel.CONFLATED)
        if (name != null) wakes[name] = signal
        scope.launch(Dispatchers.IO) {
            var woken = true
            while (true) {
                // 一个来源出意外不能拖垮其他的，下一轮再试
                try { work(woken) } catch (e: CancellationException) { throw e } catch (e: Exception) { runCatching { home.write("last-error.txt", e.stackTraceToString()) } }
                woken = withTimeoutOrNull(gap().coerceAtLeast(1.seconds)) { signal.receive() } != null
            }
        }
    }

    companion object {
        /** 连着 [misses] 次没问到以后隔多久：每次翻倍，最多半小时；本来就隔得更久的不变。 */
        internal fun slower(usual: Duration, misses: Int): Duration = minOf(usual * (1 shl (misses - 1).coerceIn(0, 4)), maxOf(usual, 30.minutes))

        private const val READINGS = "readings.jsonl"
        private const val RAN_OUT = "ran-out.jsonl"
        private const val KEYS = "keys"
        private const val SERVER = "server"
        private const val NEARBY = "nearby"
        private val KEY_GAP = 5.minutes
        /** 配对码的样子，不含 0、1、I、O。 */
        private val CODE = Regex("[A-HJ-NP-Z2-9]{10}")
        private val hostName: String by lazy { runCatching { InetAddress.getLocalHost().hostName.substringBefore('.') }.getOrNull()?.takeIf { it.isNotBlank() && it != "localhost" } ?: "Linux" }
    }
}
