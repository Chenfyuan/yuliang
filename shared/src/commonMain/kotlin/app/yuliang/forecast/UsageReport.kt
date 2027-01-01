package app.yuliang.forecast

import app.yuliang.model.Account
import app.yuliang.model.Format
import app.yuliang.model.Spend
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.math.roundToInt
import kotlin.time.Instant

enum class UsageRange(val days: Int) { TODAY(1), WEEK(7), MONTH(30) }

/** 柱状图的一根。[parts] 的顺序和 [UsageReport.accounts] 一样，[label] 是空的就不写。 */
data class UsageBar(val label: String, val title: String, val parts: List<Long>) {
    val total: Long get() = parts.sum()
}

/** 用得最多的连续三个钟头：从 [from] 点起，占总数的 [share]。 */
data class Busiest(val from: Int, val share: Double) {
    /** 15:00 到 18:00 */
    val text: String get() = "${hour(from)} 到 ${hour((from + 3) % 24)}"
}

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
                (0..23).map { h -> UsageBar(if (h % 3 == 0) hour(h) else "", "${hour(h)} 到 ${hour(h + 1)}", parts { it.hour == h }) }
            } else {
                (0 until range.days).map { first.plus(it, DateTimeUnit.DAY) }.map { day ->
                    val weekday = Format.WEEKDAYS[day.dayOfWeek.isoDayNumber - 1]
                    val label = when {
                        day == today -> "今天"
                        range == UsageRange.WEEK -> weekday
                        (today.toEpochDays() - day.toEpochDays()) % 5 == 0L -> "${day.month.number}/${day.day}"
                        else -> ""
                    }
                    UsageBar(label, if (day == today) "今天" else "${day.month.number} 月 ${day.day} 日，$weekday", parts { it.day == day })
                }
            }
            val total = items.sumOf(Item::tokens)
            val hours = LongArray(24).also { all -> items.forEach { all[it.hour] += it.tokens } }
            val from = (0..23).maxBy { hours[it] + hours[(it + 1) % 24] + hours[(it + 2) % 24] }
            val busiest = if (total == 0L) null else Busiest(from, (hours[from] + hours[(from + 1) % 24] + hours[(from + 2) % 24]).toDouble() / total)
            return UsageReport(accounts, bars, total, total / range.days, busiest)
        }

        /** 四成、一半、几乎全部。 */
        fun tenths(share: Double): String = when (val n = (share * 10).roundToInt()) {
            in 10..Int.MAX_VALUE -> "几乎全部"
            5 -> "一半"
            in Int.MIN_VALUE..1 -> "一成"
            else -> "一二三四五六七八九"[n - 1] + "成"
        }
    }
}

private fun hour(h: Int) = "${h.toString().padStart(2, '0')}:00"
