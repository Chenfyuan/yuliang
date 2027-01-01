package app.yuanque.data

import app.yuliang.forecast.Overview
import app.yuliang.model.Account
import app.yuliang.model.Book
import app.yuliang.model.Ledger
import app.yuliang.model.Line
import app.yuliang.model.Provider
import app.yuliang.model.Reading
import app.yuliang.model.SampleData
import app.yuliang.model.Trouble
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** 一份读数是从哪来的。[computer] 是空的说明是这台手机自己查的。 */
data class Feed(val id: String, val computer: String?, val readAt: Instant?)

/** 某一刻的全部数据，不再变。界面、小组件、通知和快捷设置看的都是它。 */
class Snapshot(
    val settings: Settings = Settings(),
    val ledger: Ledger = Ledger.EMPTY,
    val feeds: Map<Account, List<Feed>> = emptyMap(),
    /** 在看示例数据。 */
    val sample: Boolean = false,
    /** 手机自己没有网。 */
    val offline: Boolean = false,
) {
    /** 什么都还没连过。 */
    val fresh: Boolean get() = !sample && settings.ends.isEmpty() && settings.keys.isEmpty()

    /** 每台电脑最近一次有动静的时间：连得上、推过数据，或者有读数。 */
    private val alive: Map<String, Instant> = buildMap {
        fun seen(name: String, at: Instant?) { if (at != null && at > (get(name) ?: Instant.DISTANT_PAST)) put(name, at) }
        settings.ends.forEach { end ->
            if (!end.server) seen(end.name, end.okAt)
            end.devices.forEach { seen(it.name, it.seenAt) }
        }
        feeds.values.flatten().forEach { f -> f.computer?.let { seen(it, f.readAt) } }
    }

    internal fun with(settings: Settings) = Snapshot(settings, ledger, feeds, sample, offline)

    fun aliveAt(computer: String): Instant? = alive[computer]

    fun keyed(account: Account): KeyAccount? = settings.keys.firstOrNull { it.tracked.account == account }

    /** 这个账户的电脑都没动静了，返回最近还有动静的那台；有一台还在，或者是手机自己查的，返回 null。 */
    fun quiet(account: Account, now: Instant): String? {
        if (sample) return null
        val from = feeds[account].orEmpty()
        if (from.isEmpty() || from.any { it.computer == null }) return null
        val last = from.mapNotNull { it.computer }.maxByOrNull { alive[it] ?: Instant.DISTANT_PAST } ?: return null
        return last.takeIf { now - (alive[it] ?: Instant.DISTANT_PAST) > QUIET }
    }

    /**
     * 数字还能不能当真。电脑没动静的不能；读不到的，数字旧了才算，偶尔一次没读到不折腾人。
     * 换了供应商是例外：问到的已经不是这个订阅的额度了，马上就不能用。
     */
    fun lost(line: Line, now: Instant): Boolean = when {
        quiet(line.account, now) != null || line.trouble == Trouble.OTHER_PROVIDER -> true
        line.trouble == null -> false
        else -> ledger.readings.filter { it.owner == line.account }.maxOfOrNull { it.observedAt }.let { it == null || now - it > Reading.STALE_AFTER }
    }

    fun overview(now: Instant): Overview =
        Overview.from(ledger.readings, now, ledger.order) { account -> ledger.line(account)?.let { lost(it, now) } ?: false }

    companion object {
        /** 这么久没动静，就不把数字当成现在的了。电脑正常时最多几分钟就有一次。 */
        val QUIET = 60.minutes

        /** 手机自己那本账的名字。 */
        const val PHONE = "phone"

        /** [books] 每个端一本，手机自己查的那本叫 [PHONE]。 */
        fun of(settings: Settings, books: Map<String, Book>, offline: Boolean = false): Snapshot {
            val feeds = HashMap<Account, MutableList<Feed>>()
            val mine = settings.keys.mapTo(HashSet()) { it.tracked.id }
            books.forEach { (id, book) ->
                val end = settings.ends.firstOrNull { it.id == id }
                val data = book.data
                val last = data.readings.groupBy { it.account }.mapValues { (_, some) -> some.maxOf { it.observedAt } }
                data.accounts.forEach { t -> feeds.getOrPut(t.account) { mutableListOf() } += Feed(t.id, if (t.id in mine) null else t.from ?: end?.name.orEmpty(), last[t.id]) }
            }
            return Snapshot(settings, Ledger.of(books.values.toList()), feeds, offline = offline)
        }

        fun sample(settings: Settings, now: Instant): Snapshot {
            val readings = SampleData.history(now)
            val accounts = readings.map { it.owner }.distinct()
            val lines = accounts.sortedWith(Account.ORDER).map { Line(it, listOf(it.provider.name), SampleData.plans[it], null, null) }
            return Snapshot(settings, Ledger(lines, readings, SampleData.usage(now), SampleData.ranOut(now)), sample = true)
        }
    }
}

/** 界面、通知和小组件之间传账户用的身份：服务名加账户名。 */
val Account.key: String get() = "$provider/${name.orEmpty()}"

fun accountOf(key: String): Account? = Provider.entries.firstOrNull { it.name == key.substringBefore('/') }?.let { Account(it, key.substringAfter('/').ifEmpty { null }) }
