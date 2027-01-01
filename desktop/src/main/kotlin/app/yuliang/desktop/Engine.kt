package app.yuliang.desktop

import app.yuliang.forecast.Alerts
import app.yuliang.forecast.AlertEngine
import app.yuliang.forecast.AlertMemory
import app.yuliang.forecast.Overview
import app.yuliang.model.History
import app.yuliang.model.Reading
import app.yuliang.net.BalanceApi
import app.yuliang.net.YuliangApi
import app.yuliang.net.wireJson
import io.ktor.client.HttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** 一个数据来源的状态。problem 为空就是正常。 */
data class Link(val problem: String? = null, val okAt: Instant? = null)

data class AppState(
    val config: Config,
    val readings: List<Reading> = emptyList(),
    val claude: ClaudeSetup.State = ClaudeSetup.State.NOT_FOUND,
    val codexFound: Boolean = false,
    val links: Map<String, Link> = emptyMap(),
) {
    fun overview(now: Instant): Overview = Overview.from(readings, now)
}

/** 定时采集、存盘、同步和提醒。界面只看 [state]。 */
class Engine(
    private val scope: CoroutineScope,
    private val home: Home,
    private val http: HttpClient,
    private val notify: (title: String, text: String) -> Unit,
) {
    val secrets = Secrets(home)
    val claudeSetup = ClaudeSetup(home)
    private val claude = ClaudeCollector(home)
    private val codex = CodexCollector()
    private val kiro = KiroCollector()
    private val history = History(loadHistory())
    private val outbox = ArrayDeque<Reading>()
    private val wakeSync = Channel<Unit>(Channel.CONFLATED)
    private val wakeCodex = Channel<Unit>(Channel.CONFLATED)
    private val wakeKiro = Channel<Unit>(Channel.CONFLATED)
    private val wakeBalance = Channel<Unit>(Channel.CONFLATED)
    private var alerts = home.read("alerts.json")?.let { runCatching { wireJson.decodeFromString<AlertMemory>(it) }.getOrNull() } ?: AlertMemory()

    private val _state = MutableStateFlow(AppState(home.loadConfig(), history.all, claudeSetup.state(), codex.installed))
    val state: StateFlow<AppState> = _state

    fun start() {
        every(3.seconds) { accept(claude.poll()) }
        every(15.seconds) { if (_state.value.config.codex) accept(codex.pollLogs()) }
        every(30.seconds) { checkAlerts() }
        every(1.minutes) { _state.update { it.copy(claude = claudeSetup.state(), codexFound = codex.installed) } }
        every(10.minutes, wakeCodex) { if (_state.value.config.codex && codex.installed) take("codex", codex.ask()) }
        // kiro-cli 每问一次会留下一条空会话，所以一小时才问一次
        every(1.hours, wakeKiro) { if (_state.value.config.kiro) take("kiro", kiro.ask()) }
        every(10.minutes, wakeBalance) { balances() }
        every(1.minutes, wakeSync) {
            sync()
            // Claude Code 干活时每几秒就有新读数，攒一攒再推
            delay(10.seconds)
        }
        every(6.hours) { synchronized(history) { history.prune(Clock.System.now()); rewrite() } }
    }

    fun configure(change: (Config) -> Config) {
        val before = _state.value.config
        _state.update { it.copy(config = change(it.config)) }
        val after = _state.value.config
        home.saveConfig(after)
        if (after.codex && !before.codex) wakeCodex.trySend(Unit)
        if (after.kiro && !before.kiro) wakeKiro.trySend(Unit)
    }

    fun connectClaude(on: Boolean): String? {
        val error = runCatching { if (on) claudeSetup.connect() else claudeSetup.disconnect() }.exceptionOrNull()
        _state.update { it.copy(claude = claudeSetup.state()) }
        return error?.message
    }

    /** 存 Key 并立刻查一次。 */
    fun saveKey(name: Secrets.Name, value: String): String? {
        val error = runCatching { secrets.set(name, value) }.exceptionOrNull()?.message
        if (error == null) wakeBalance.trySend(Unit)
        return error
    }

    /** 先试通再保存，返回错误说明，null 表示成功。 */
    suspend fun saveServer(address: String, token: String): String? {
        if (address.isBlank()) {
            secrets.set(Secrets.Name.SERVER, "")
            configure { it.copy(server = "") }
            return null
        }
        YuliangApi.problemWith(address)?.let { return it }
        val secret = token.trim().ifEmpty { secrets.get(Secrets.Name.SERVER) ?: return "还没填令牌" }
        runCatching { YuliangApi(http, address, secret).readings(Clock.System.now()) }.onFailure { return explain(it) }
        runCatching { secrets.set(Secrets.Name.SERVER, secret) }.onFailure { return it.message }
        configure { it.copy(server = address.trim().trimEnd('/')) }
        synchronized(outbox) { outbox.clear(); outbox.addAll(synchronized(history) { history.all }.sortedBy { it.observedAt }) }
        lastPull = null
        wakeSync.trySend(Unit)
        return null
    }

    private fun take(name: String, answer: CodexCollector.Answer) = when (answer) {
        is CodexCollector.Answer.Readings -> { accept(answer.list); link(name, null) }
        is CodexCollector.Answer.Problem -> link(name, answer.text)
    }

    private fun link(name: String, problem: String?) = _state.update { s ->
        val old = s.links[name]
        s.copy(links = s.links + (name to Link(problem, if (problem == null) Clock.System.now() else old?.okAt)))
    }

    private fun accept(readings: List<Reading>, fromServer: Boolean = false) {
        val fresh = synchronized(history) {
            readings.filter(history::add).also { new ->
                if (new.isNotEmpty()) home.append("history.jsonl", new.joinToString("") { wireJson.encodeToString(Reading.serializer(), it) + "\n" })
            }
        }
        if (fresh.isEmpty()) return
        _state.update { it.copy(readings = synchronized(history) { history.all }) }
        if (!fromServer && _state.value.config.server.isNotEmpty()) {
            synchronized(outbox) { outbox.addAll(fresh); while (outbox.size > 5000) outbox.removeFirst() }
            wakeSync.trySend(Unit)
        }
        checkAlerts()
    }

    private suspend fun balances() {
        val api = BalanceApi(http)
        val jobs = listOf<Triple<Secrets.Name, String, suspend (String, Instant) -> List<Reading>>>(
            Triple(Secrets.Name.OPENROUTER, "openrouter") { k, t -> api.openRouter(k, t) },
            Triple(Secrets.Name.DEEPSEEK, "deepseek") { k, t -> api.deepSeek(k, t) },
        )
        for ((secret, name, fetch) in jobs) {
            val key = secrets.get(secret)
            if (key == null) { _state.update { it.copy(links = it.links - name) }; continue }
            runCatching { fetch(key, Clock.System.now()) }
                .onSuccess { accept(it); link(name, if (it.isEmpty()) "这个 Key 没设额度上限，查不到余额" else null) }
                .onFailure { link(name, explain(it)) }
        }
    }

    private var lastPull: Instant? = null

    private suspend fun sync() {
        val address = _state.value.config.server.ifEmpty { return }
        val token = secrets.get(Secrets.Name.SERVER) ?: return link("server", "令牌丢了，重新填一次")
        val api = YuliangApi(http, address, token)
        runCatching {
            while (true) {
                val batch = synchronized(outbox) { outbox.take(500) }
                if (batch.isEmpty()) break
                api.push(batch)
                synchronized(outbox) { repeat(batch.size) { outbox.removeFirstOrNull() } }
            }
            val started = Clock.System.now()
            // 往回多取一点，免得别的电脑晚到的读数漏掉
            accept(api.readings(lastPull?.minus(30.minutes)), fromServer = true)
            lastPull = started
        }.onSuccess { link("server", null) }.onFailure { link("server", explain(it)) }
    }

    private fun checkAlerts() {
        val now = Clock.System.now()
        val fired = synchronized(history) {
            val (next, fired) = AlertEngine.evaluate(alerts, history.latest, now)
            if (next != alerts) {
                alerts = next
                home.write("alerts.json", wireJson.encodeToString(AlertMemory.serializer(), next))
            }
            fired
        }
        if (_state.value.config.alerts) fired.forEach { a -> Alerts.text(a, _state.value.overview(now), now).let { (title, text) -> notify(title, text) } }
    }

    private fun every(gap: Duration, wake: Channel<Unit>? = null, work: suspend () -> Unit) = scope.launch(Dispatchers.IO) {
        while (true) {
            runCatching { work() }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it else System.err.println("yuliang: ${it.message}") }
            if (wake == null) delay(gap) else withTimeoutOrNull(gap) { wake.receive() }
        }
    }

    private fun loadHistory(): List<Reading> = home.read("history.jsonl").orEmpty().lineSequence()
        .filter { it.isNotBlank() }.mapNotNull { runCatching { wireJson.decodeFromString<Reading>(it) }.getOrNull() }.toList()

    private fun rewrite() = home.write("history.jsonl", history.all.joinToString("") { wireJson.encodeToString(Reading.serializer(), it) + "\n" })

    private fun explain(e: Throwable): String = when (e) {
        is app.yuliang.net.ApiException -> e.message.orEmpty()
        is java.net.UnknownHostException, is java.nio.channels.UnresolvedAddressException -> "找不到这个地址"
        is java.net.ConnectException -> "连不上"
        else -> if ("timeout" in e::class.simpleName.orEmpty().lowercase()) "连接超时" else "连接失败"
    }
}
