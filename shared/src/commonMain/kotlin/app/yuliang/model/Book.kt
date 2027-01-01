package app.yuliang.model

import kotlinx.serialization.Serializable
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/** [Book] 存盘的样子，字段和同步格式里的一样。 */
@Serializable
data class BookData(
    @Serializable(EachTracked::class) val accounts: List<Tracked> = emptyList(),
    @Serializable(EachTrackedReading::class) val readings: List<TrackedReading> = emptyList(),
    @Serializable(EachTrackedSpend::class) val usage: List<TrackedSpend> = emptyList(),
    @Serializable(EachTrackedRanOut::class) val ranOut: List<TrackedRanOut> = emptyList(),
)

/**
 * 一个来源的全部数据：这台电脑自己读到的，或者从一个端拿来的。里面按账户的编号分开存。
 * 要显示和计算时，用 [Ledger.of] 把几本合在一起。自己不加锁。
 */
class Book(data: BookData = BookData()) {
    private val tracked = LinkedHashMap<String, Tracked>()
    private val histories = HashMap<String, History>()
    private val spends = HashMap<String, MutableMap<Instant, Long>>()
    private val gone = HashMap<String, List<RanOut>>()

    init { absorb(data) }

    val accounts: List<Tracked> get() = tracked.values.toList()

    operator fun get(id: String): Tracked? = tracked[id]

    val data: BookData get() = BookData(
        accounts,
        tracked.keys.flatMap { id -> histories[id]?.all.orEmpty().map { TrackedReading(id, it) } },
        tracked.keys.flatMap { id -> spends[id].orEmpty().map { (hour, tokens) -> TrackedSpend(id, hour, tokens) } },
        tracked.keys.flatMap { id -> gone[id].orEmpty().map { TrackedRanOut(id, it.window, it.at, it.resetsAt) } },
    )

    /** 开始跟踪，或者换掉同一个编号原来的名字、套餐、读不到的原因。 */
    fun put(account: Tracked) { tracked[account.id] = account }

    /** 不再跟踪，它的数据全部删掉。 */
    fun remove(id: String) {
        tracked -= id; histories -= id; spends -= id; gone -= id
    }

    /** 记下读数，顺带记下用完过几次。[provider] 认不出编号时不收。返回有没有新东西。 */
    fun record(id: String, readings: List<Reading>): Boolean {
        val account = tracked[id] ?: return false
        val history = histories.getOrPut(id) { History() }
        val taken = readings.filter { it.provider == account.provider }.sortedBy { it.observedAt }.map { it.copy(account = null) }.filter(history::add)
        note(id, RanOut.of(taken))
        return taken.isNotEmpty()
    }

    /** 同一个钟头再报一次是替换。 */
    fun spend(id: String, hours: Map<Instant, Long>) {
        if (id in tracked) spends.getOrPut(id) { HashMap() }.putAll(hours)
    }

    /** 旧格式的读数没有编号，都算在这家没起名字的那个账户上，没有就新建一个。 */
    fun recordUnnamed(readings: List<Reading>): Boolean = readings.groupBy { it.provider }.map { (provider, some) ->
        val id = tracked.values.firstOrNull { it.provider == provider && it.name == null }?.id ?: Tracked.newId().also { put(Tracked(it, provider)) }
        record(id, some)
    }.any { it }

    /**
     * 收下端给的一份。账户名单每次都是全的：名单里没有了的，数据也删掉；
     * 其余三项是增量，重复的当没看见，找不到账户的跳过。
     */
    fun absorb(data: BookData): Boolean {
        val before = accounts
        (tracked.keys - data.accounts.map { it.id }.toSet()).forEach(::remove)
        tracked.clear()
        data.accounts.forEach(::put)
        val fresh = data.readings.groupBy { it.account }.map { (id, some) -> tracked[id]?.let { a -> record(id, some.map { it.of(a.provider) }) } ?: false }
        data.usage.groupBy { it.account }.forEach { (id, some) -> spend(id, some.associate { it.hour to it.tokens }) }
        data.ranOut.groupBy { it.account }.forEach { (id, some) -> tracked[id]?.let { a -> note(id, some.map { RanOut(a.provider, it.window, it.at, it.resetsAt) }) } }
        return before != accounts || fresh.any { it } || data.usage.isNotEmpty() || data.ranOut.isNotEmpty()
    }

    fun prune(now: Instant) {
        histories.values.forEach { it.prune(now) }
        spends.values.forEach { hours -> hours.keys.removeAll { now - it > KEEP } }
        gone.keys.toList().forEach { id -> gone[id] = gone.getValue(id).filter { now - it.at <= KEEP } }
    }

    private fun note(id: String, items: List<RanOut>) {
        if (items.isNotEmpty()) gone[id] = RanOut.join(gone[id].orEmpty() + items)
    }

    /** 最近一次读到的时间。 */
    fun lastSeen(id: String): Instant? = histories[id]?.latest?.maxOfOrNull { it.observedAt }
    fun ranOutCount(id: String): Int = gone[id]?.size ?: 0

    internal fun readings(id: String): List<Reading> = histories[id]?.all.orEmpty()
    internal fun spends(id: String): Map<Instant, Long> = spends[id].orEmpty()
    internal fun ranOut(id: String): List<RanOut> = gone[id].orEmpty()

    companion object {
        /** 用量和用完过的次数留 31 天，读数留 [History.KEEP]。 */
        val KEEP = 31.days
    }
}

/** 界面上的一个账户。[trouble] 是读不到的原因，[troubleAt] 是出问题的那台电脑；只要有一台读得到就没有。[computers] 是还有哪些别的电脑在报它。 */
data class Line(val account: Account, val ids: List<String>, val plan: String?, val trouble: Trouble?, val troubleAt: String?, val computers: List<String> = emptyList())

/**
 * 几个来源合在一起以后的样子，给界面、预测和提醒用。服务和名字都相同的当成一个账户：
 * 读数按时间合成一串，用量把每台电脑的加起来，套餐名取最近有读数的那台的。
 */
class Ledger(val lines: List<Line>, val readings: List<Reading>, val usage: List<Spend>, val ranOut: List<RanOut>) {
    fun line(account: Account?): Line? = lines.firstOrNull { it.account == account }

    val order: Comparator<Account> get() = Account.orderOf(lines.map { it.account })

    /** 数字不能再当成现在的：读不到，而且数字旧了。换了别家的供应商时不用等它变旧，马上就算。 */
    fun isLost(account: Account, now: Instant): Boolean = when (line(account)?.trouble) {
        null -> false
        Trouble.OTHER_PROVIDER -> true
        else -> readings.filter { it.owner == account }.maxOfOrNull { it.observedAt }.let { it == null || now - it > Reading.STALE_AFTER }
    }

    /** 一个账户一个窗口的读数，画走势用。 */
    fun readings(account: Account, window: WindowKind): List<Reading> = readings.filter { it.owner == account && it.window == window }

    companion object {
        val EMPTY = Ledger(emptyList(), emptyList(), emptyList(), emptyList())

        /** 排在前面的那本先说了算，所以把这台电脑自己的放在最前。 */
        fun of(vararg books: Book): Ledger = of(books.toList())

        fun of(books: List<Book>): Ledger {
            // 同一台电脑的账户可能从几个端都拿得到，编号相同就是同一份，不能加两遍
            val copies = LinkedHashMap<String, MutableList<Pair<Book, Tracked>>>()
            books.forEach { book -> book.accounts.forEach { copies.getOrPut(it.id) { mutableListOf() } += book to it } }
            val groups = copies.values.groupBy { it.first().second.account }

            val history = History()
            val usage = mutableListOf<Spend>()
            val ranOut = mutableListOf<RanOut>()
            val lines = groups.map { (account, members) ->
                val seen = members.map { same -> same.flatMap { (book, t) -> book.readings(t.id) }.maxOfOrNull { it.observedAt } ?: Instant.DISTANT_PAST }
                val recent = members.indices.sortedByDescending { seen[it] }.map { members[it].first().second }
                members.flatMap { same -> same.flatMap { (book, t) -> book.readings(t.id) } }
                    .sortedBy { it.observedAt }.forEach { history.add(it.copy(account = account.name)) }
                members.flatMap { same -> same.flatMap { (book, t) -> book.spends(t.id).entries }.groupBy({ it.key }, { it.value }).map { (hour, some) -> hour to some.max() } }
                    .groupBy({ it.first }, { it.second }).mapTo(usage) { (hour, tokens) -> Spend(account.provider, hour, tokens.sum(), account.name) }
                ranOut += RanOut.join(members.flatMap { same -> same.flatMap { (book, t) -> book.ranOut(t.id) } }.map { it.copy(account = account.name) })
                val stuck = recent.first().takeIf { recent.all { it.trouble != null } }
                Line(account, members.map { it.first().second.id }, recent.firstNotNullOfOrNull { it.plan }, stuck?.trouble, stuck?.from, recent.mapNotNull { it.from }.distinct())
            }
            val order = Account.orderOf(lines.map { it.account })
            return Ledger(lines.sortedWith(compareBy(order) { it.account }), history.all, usage.sortedBy { it.hour }, ranOut.sortedBy { it.at })
        }
    }
}
