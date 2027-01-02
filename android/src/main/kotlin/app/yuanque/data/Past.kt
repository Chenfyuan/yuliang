package app.yuanque.data

import app.yuliang.model.Account
import app.yuliang.model.Provider
import app.yuliang.model.Reading
import app.yuliang.model.Source
import app.yuliang.model.WindowKind
import java.io.File
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

/**
 * 走势的存档。手头那本账只留 9 天，更早的挪到这里：最近 35 天每小时留一条，再早的每天留一条，留 400 天。
 * 一行一条，用制表符隔开：时间、服务、名字、哪个额度、用掉百分之几、余额、单位、重置时间。没有 Key，也没有账号信息。
 */
class Past(private val file: File) {
    @Synchronized fun all(): List<Reading> = runCatching { file.readLines().mapNotNull(::read) }.getOrDefault(emptyList())

    /** 接着往后写。太长了就顺便整理一遍。 */
    @Synchronized fun add(some: List<Reading>, now: Instant) {
        val rows = thin(some, now)
        if (rows.isEmpty()) return
        runCatching { file.parentFile?.mkdirs(); file.appendText(rows.joinToString("") { line(it) + "\n" }) }
        if (file.length() > LONG) save(thin(all(), now))
    }

    /** 备份时带走的那几个账户的存档，还是一行一条。 */
    fun text(accounts: Set<Account>): String = all().filter { it.owner in accounts }.joinToString("") { line(it) + "\n" }

    /** 从备份里加回来。只收 [accounts] 里的，别的账户这台手机上已经有自己的了。 */
    fun take(text: String, accounts: Set<Account>, now: Instant) = add(text.lineSequence().mapNotNull(::read).filter { it.owner in accounts }.toList(), now)

    @Synchronized fun drop(account: Account) { if (file.exists()) save(all().filter { it.owner != account }) }

    private fun save(rows: List<Reading>) { runCatching { File(file.path + ".tmp").let { it.writeText(rows.joinToString("") { r -> line(r) + "\n" }); it.renameTo(file) } } }

    companion object {
        private val KEEP = 400.days
        private val FINE = 35.days
        private const val LONG = 1_500_000L

        /** 同一个账户、同一个额度，每小时（太早的每天）只留最后一条。 */
        fun thin(some: List<Reading>, now: Instant): List<Reading> = some.filter { it.observedAt > now - KEEP && (it.usedShare != null || it.balance != null) }
            .groupBy { r -> listOf(r.owner, r.window, r.unit.takeIf { r.balance != null }, slot(r.observedAt, if (r.observedAt > now - FINE) 1.hours else 1.days)) }
            .values.map { same -> same.maxBy { it.observedAt } }.sortedBy { it.observedAt }

        private fun slot(at: Instant, size: Duration): Long = at.epochSeconds.floorDiv(size.inWholeSeconds) * size.inWholeSeconds

        private fun line(r: Reading) = listOf(r.observedAt.epochSeconds, r.provider.name, r.account?.replace('\t', ' ')?.replace('\n', ' '), r.window.name, if (r.balance == null) r.usedShare else null, r.balance, r.unit.takeIf { r.balance != null }, r.resetsAt?.epochSeconds).joinToString("\t") { it?.toString().orEmpty() }

        private fun read(row: String): Reading? = row.split('\t').takeIf { it.size == 8 }?.let { c ->
            runCatching { Reading(Provider.valueOf(c[1]), WindowKind.valueOf(c[3]), Instant.fromEpochSeconds(c[0].toLong()), Source.OFFICIAL_API, usedPercent = c[4].toDoubleOrNull(), balance = c[5].toDoubleOrNull(), unit = c[6].takeIf { c[5].isNotEmpty() }, resetsAt = c[7].toLongOrNull()?.let(Instant::fromEpochSeconds), account = c[2].ifEmpty { null }) }.getOrNull()
        }
    }
}
