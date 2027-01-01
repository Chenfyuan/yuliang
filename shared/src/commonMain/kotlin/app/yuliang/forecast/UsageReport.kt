package app.yuliang.forecast

import app.yuliang.model.Account
import app.yuliang.model.Spend
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

enum class UsageRange(val days: Int) { TODAY(1), WEEK(7), MONTH(30) }

/** 柱状图的一根：一天，或者今天的一个钟头 [hour]。[parts] 的顺序和 [UsageReport.accounts] 一样。 */
data class UsageBar(val day: LocalDate, val daysAgo: Int, val hour: Int?, val parts: List<Long>) {
    val total: Long get() = parts.sum()
}

/** 用得最多的连续三个钟头：从 [from] 点起，占总数的 [share]。 */
data class Busiest(val from: Int, val share: Double) { val to: Int get() = (from + 3) % 24 }

data class UsageReport(val accounts: List<Account>, val bars: List<UsageBar>, val total: Long, val dailyAverage: Long, val busiest: Busiest?) {
    companion object {
        private class Item(val owner: Account, val day: LocalDate, val hour: Int, val tokens: Long)

        fun of(spends: List<Spend>, range: UsageRange, now: Instant, zone: TimeZone = TimeZone.currentSystemDefault(), order: Comparator<Account> = Account.ORDER): UsageReport {
            val today = now.toLocalDateTime(zone).date
            val first = today.minus(range.days - 1, DateTimeUnit.DAY)
            val items = spends.map { s -> s.hour.toLocalDateTime(zone).let { Item(s.owner, it.date, it.hour, s.tokens) } }.filter { it.day in first..today }
            val accounts = items.map { it.owner }.distinct().sortedWith(order)
            fun parts(match: (Item) -> Boolean) = items.filter(match).let { some -> accounts.map { a -> some.filter { it.owner == a }.sumOf(Item::tokens) } }

            val bars = if (range == UsageRange.TODAY) {
                (0..23).map { h -> UsageBar(today, 0, h, parts { it.hour == h }) }
            } else {
                (range.days - 1 downTo 0).map { ago -> today.minus(ago, DateTimeUnit.DAY).let { day -> UsageBar(day, ago, null, parts { it.day == day }) } }
            }
            val total = items.sumOf(Item::tokens)
            val hours = LongArray(24).also { all -> items.forEach { all[it.hour] += it.tokens } }
            val from = (0..23).maxBy { hours[it] + hours[(it + 1) % 24] + hours[(it + 2) % 24] }
            val busiest = if (total == 0L) null else Busiest(from, (hours[from] + hours[(from + 1) % 24] + hours[(from + 2) % 24]).toDouble() / total)
            return UsageReport(accounts, bars, total, total / range.days, busiest)
        }
    }
}
