package app.yuanque.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings.Global
import app.yuanque.pair.PairLink
import app.yuliang.forecast.AlertEngine
import app.yuliang.forecast.AlertMemory
import app.yuliang.model.Account
import app.yuliang.model.Book
import app.yuliang.model.Provider
import app.yuliang.model.Reading
import app.yuliang.model.Tracked
import app.yuliang.model.Trouble
import app.yuliang.parse.Region
import io.ktor.client.HttpClient
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 手机和外面打交道时要知道的事，测试时换成假的。 */
interface Phone {
    val name: String
    val online: Boolean
    fun allows(address: String): Boolean

    class Real(private val context: Context) : Phone {
        override val name: String get() = (Global.getString(context.contentResolver, Global.DEVICE_NAME) ?: Build.MODEL).take(40)
        override val online: Boolean get() = context.getSystemService(ConnectivityManager::class.java).let { it.getNetworkCapabilities(it.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true }
        override fun allows(address: String) = Lan.allows(context, address)
    }
}

/**
 * 全部数据的家：存盘、向各个端和各家服务要数据、算提醒。
 * 界面、小组件、通知、快捷设置和后台任务都用同一个，改动一次只做一个，做完就发一份新的 [Snapshot]。
 */
class Hub(private val store: Store, http: HttpClient, private val phone: Phone, visits: Visits? = null, private val clock: () -> Instant = { Clock.System.now() }) {
    private val client = EndClient(http, visits, phone::allows)
    private val asker = Asker(http)
    private val lock = Mutex()
    private val asking = Mutex()
    private var settings = Settings()
    private val books = LinkedHashMap<String, Book>()
    private var purse = Purse()
    private var sampling = false
    private val flow = MutableStateFlow<Snapshot?>(null)

    /** 还没从盘上读出来时是空的。 */
    val state: StateFlow<Snapshot?> = flow.asStateFlow()

    /** 数据变了以后要做的事：刷新小组件、通知、快捷设置。由 App 接上。 */
    var onChange: suspend (Snapshot, List<Call>) -> Unit = { _, _ -> }

    suspend fun ready(): Snapshot = flow.value ?: change { }

    /** 读盘只在第一次。之后每次改动都在这里排队，存好盘再发出去。 */
    private suspend fun change(silent: Boolean = false, block: suspend () -> Unit): Snapshot {
        val (snapshot, alerts) = lock.withLock {
            withContext(Dispatchers.IO) {
                if (flow.value == null) load()
                block()
                val now = clock()
                val real = Snapshot.of(settings, books, !phone.online, purse)
                val alerts = if (sampling) emptyList() else evaluate(real, now, silent)
                archive(real, now)
                store.save(settings)
                val shown = if (sampling) Snapshot.sample(settings, now) else real.with(settings)
                flow.value = shown
                shown to alerts
            }
        }
        onChange(snapshot, alerts)
        return snapshot
    }

    private fun load() {
        settings = store.settings()
        purse = store.purse()
        (settings.ends.map { it.id } + Snapshot.PHONE).forEach { books[it] = Book(store.book(it)) }
    }

    /** 每台设备自己算提醒。问不到的账户只说“回来了”，别的话拿旧数字说不准。夜里不打扰时先不说也不记，到早上还成立的再说。 */
    private fun evaluate(s: Snapshot, now: Instant, silent: Boolean): List<Call> {
        val overview = s.overview(now)
        settings = settings.copy(watching = settings.watching?.takeIf { it.reset > now })
        if (!silent && settings.hushed(now)) return emptyList()
        val (memory, alerts) = AlertEngine.evaluate(settings.memory, overview, now)
        val (told, more) = Calls.evaluate(s, overview, alerts, settings.told, now)
        settings = settings.copy(memory = AlertMemory(memory.entries.filter { e -> s.ledger.lines.any { it.account == e.owner } }), told = told)
        if (silent) return emptyList()
        return (alerts.filter { it.level == AlertEngine.BACK || it.owner !in overview.unreadable }.map { Call.Near(it) } + more).filter { Calls.wanted(it, settings) }
    }

    /** 走势每天存一次档，留一天的余地，免得电脑补发过来的读数赶不上。手头那本账有 9 天，接得上。 */
    private fun archive(s: Snapshot, now: Instant) {
        val from = settings.pastAt ?: Instant.DISTANT_PAST
        val to = now - 24.hours
        if (to - from < 6.hours) return
        store.past.add(s.ledger.readings.filter { it.observedAt > from && it.observedAt <= to }, now)
        settings = settings.copy(pastAt = to)
    }

    /** 存档加上手头这几天的，从早到晚。看示例时只有示例那几天。 */
    suspend fun past(): List<Reading> = withContext(Dispatchers.IO) {
        val s = ready()
        if (s.sample) return@withContext s.ledger.readings.sortedBy { it.observedAt }
        val old = store.past.all()
        val edge = s.settings.pastAt ?: Instant.DISTANT_PAST
        old + s.ledger.readings.filter { it.observedAt > edge }.sortedBy { it.observedAt }
    }

    /** [silent] 是改了提醒的规则：已经到线的记下来，不马上弹。 */
    suspend fun edit(silent: Boolean = false, block: (Settings) -> Settings): Snapshot = change(silent) { settings = block(settings) }

    /** 时间到了但没有新数据：重新算一遍提醒和界面。 */
    suspend fun tick(): Snapshot = change { }

    suspend fun sample(on: Boolean): Snapshot = change { sampling = on }

    // ---- 拿数据 ----

    /** 问一圈。[all] 是用户自己下拉的，不管上次什么时候问过；[every] 是同一个账户最少隔多久。 */
    suspend fun sync(all: Boolean = false, every: Duration = 5.minutes) = asking.withLock {
        val before = ready()
        if (before.sample) { change { }; return@withLock }
        val now = clock()
        coroutineScope {
            val ends = before.settings.ends.filter { it.fault != Fault.REVOKED }.map { end -> async(Dispatchers.IO) { pull(end) } }
            val keys = before.settings.keys.filter { all || it.due(now, every) }.map { key -> async(Dispatchers.IO) { ask(key) } }
            val done = (ends + keys).awaitAll()
            change { done.forEach { it() } }
        }
        Unit
    }

    /** 连一个端拿数据，返回拿到以后要改什么。网络在锁外面等，不挡着界面。 */
    private suspend fun pull(end: End): () -> Unit {
        val answer = try {
            val secret = store.secret(end.id) ?: throw FaultException(Fault.VAULT)
            val (reply, at) = client.state(secret, end.cursor)
            if (at != secret.at.first()) store.saveSecret(end.id, secret.copy(at = listOf(at) + (secret.at - at)))
            Result.success(reply to at)
        } catch (e: FaultException) { Result.failure(e) }
        return {
            val now = clock()
            answer.fold({ (reply, at) ->
                val book = books.getOrPut(end.id) { Book() }
                book.absorb(reply.data)
                book.prune(now)
                store.save(end.id, book.data)
                replace(end.id) { it.copy(name = reply.name, os = reply.os, cursor = reply.cursor, devices = reply.devices, okAt = now, fault = null, host = EndClient.host(at)) }
            }, { e -> replace(end.id) { it.copy(fault = (e as FaultException).fault) } })
        }
    }

    private fun replace(id: String, block: (End) -> End) { settings = settings.copy(ends = settings.ends.map { if (it.id == id) block(it) else it }) }

    private suspend fun ask(key: KeyAccount): () -> Unit {
        val now = clock()
        val answer = store.key(key.tracked.id)?.let { secret ->
            try { asker.ask(key.tracked.provider, secret, now, key.region, key.tier, key.site) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        }
        return {
            val book = books.getValue(Snapshot.PHONE)
            // 网络一时不通不改“读不到的原因”，只是问得慢一点
            val trouble = if (answer == null) book[key.tracked.id]?.trouble else answer.trouble
            settings = settings.copy(keys = settings.keys.map { if (it.tracked.id == key.tracked.id) it.copy(
                askedAt = now, failures = if (answer == null || answer.trouble != null) it.failures + 1 else 0,
                refused = when (answer?.trouble) { Trouble.BAD_KEY -> it.refused + 1; null -> if (answer == null) it.refused else 0; else -> it.refused },
            ) else it })
            settings.keys.firstOrNull { it.tracked.id == key.tracked.id }?.let { kept ->
                book.put(kept.tracked.copy(trouble = trouble))
                if (answer != null) {
                    val before = book.data.readings.filter { it.account == key.tracked.id }.map { it.of(key.tracked.provider) }
                    purse.note(key.tracked.id, before, answer.readings).let { if (it !== purse) { purse = it; store.save(it) } }
                    book.record(key.tracked.id, answer.readings)
                }
                book.prune(now)
                store.save(Snapshot.PHONE, book.data)
            }
        }
    }

    // ---- 连接 ----

    /** 扫码以后换令牌、拿第一份数据。返回出了什么问题，成了就是 null。 */
    suspend fun connect(link: PairLink): Fault? = asking.withLock {
        try {
            withContext(Dispatchers.IO) { store.check() }
            val (token, at) = withContext(Dispatchers.IO) { client.claim(link, phone.name) }
            val secret = Secret(token, listOf(at) + (link.at - at), link.print)
            val fresh = End(Tracked.newId(), link.name ?: EndClient.host(at), "", host = EndClient.host(at))
            // 配对码只能用一次，令牌一到手就先存好，第一份数据没拿到也不用重新扫
            withContext(Dispatchers.IO) { store.saveSecret(fresh.id, secret) }
            val first = withContext(Dispatchers.IO) { runCatching { client.state(secret, null).first } }.getOrElse { if (it is CancellationException) throw it else null }
            change(silent = true) {
                sampling = false
                // 重新扫同一台电脑：换掉旧的那个，不留两份
                val old = settings.ends.firstOrNull { it.name == (first?.name ?: fresh.name) && (first == null || it.os == first.os) }
                old?.let { forget(it.id) }
                val now = clock()
                val end = if (first == null) fresh else fresh.copy(name = first.name, os = first.os, cursor = first.cursor, devices = first.devices, okAt = now)
                settings = settings.copy(ends = settings.ends + end)
                books[end.id] = Book().also { b -> if (first != null) { b.absorb(first.data); b.prune(now); store.save(end.id, b.data) } }
            }
            null
        } catch (e: FaultException) { e.fault }
    }

    private fun forget(id: String) {
        settings = settings.copy(ends = settings.ends.filter { it.id != id })
        books -= id
        store.dropBook(id)
        store.dropSecret(id)
    }

    suspend fun drop(id: String): Snapshot = change {
        val mine = books[id]?.data?.accounts.orEmpty().map { it.account }
        forget(id)
        // 只有这台电脑在报的账户，存档也一起删
        (mine - books.values.flatMap { b -> b.data.accounts.map { it.account } }.toSet()).forEach(store.past::drop)
    }

    // ---- 手机自己拿 Key 查的 ----

    /** 存 Key 之前先查一次。返回查到的原因，成了就是 null；[Trouble.FAILED] 之外的都要用户改。 */
    suspend fun saveKey(provider: Provider, region: Region, tier: Tier?, name: String?, key: String, replacing: Account? = null, site: String? = null): KeyResult {
        val now = clock()
        try { withContext(Dispatchers.IO) { store.check() } } catch (_: FaultException) { return KeyResult.NoVault }
        val answer = withContext(Dispatchers.IO) { try { asker.ask(provider, key, now, region, tier, site) } catch (e: CancellationException) { throw e } catch (_: Exception) { null } } ?: return KeyResult.Offline
        answer.trouble?.let { return KeyResult.Refused(it) }
        change(silent = true) {
            sampling = false
            val old = settings.keys.firstOrNull { it.tracked.account == replacing }
            val tracked = (old?.tracked ?: Tracked(Tracked.newId(), provider, name)).copy(plan = tier?.label ?: old?.tracked?.plan, trouble = null)
            store.saveKey(tracked.id, key)
            val account = KeyAccount(tracked, region, tier, site, now)
            settings = settings.copy(keys = if (old == null) settings.keys + account else settings.keys.map { if (it.tracked.id == tracked.id) account else it })
            val book = books.getOrPut(Snapshot.PHONE) { Book() }
            // 换了套餐或者国内版、国际版，旧的数就对不上了，走势从头记
            if (old != null && (old.tier != tier || old.region != region || old.site != site)) book.remove(tracked.id)
            book.put(tracked)
            book.record(tracked.id, answer.readings)
            store.save(Snapshot.PHONE, book.data)
        }
        return KeyResult.Saved
    }

    suspend fun removeKey(account: Account): Snapshot = change {
        val gone = settings.keys.filter { it.tracked.account == account }.map { it.tracked.id }
        settings = settings.copy(keys = settings.keys.filter { it.tracked.id !in gone })
        gone.forEach { store.dropKey(it); books[Snapshot.PHONE]?.remove(it); purse = purse.without(it) }
        store.save(purse)
        store.past.drop(account)
        books[Snapshot.PHONE]?.let { store.save(Snapshot.PHONE, it.data) }
    }
}

sealed interface KeyResult {
    data object Saved : KeyResult
    /** 手机没网，或者对方的网站连不上。 */
    data object Offline : KeyResult
    data object NoVault : KeyResult
    data class Refused(val why: Trouble) : KeyResult
}
