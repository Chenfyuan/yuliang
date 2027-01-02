package app.yuanque.data

import app.yuliang.model.Reading
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

/** 查余额的账户每天花了多少，手机自己记。[days] 第一层是账户编号加币种，第二层是哪一天。留 31 天。 */
@Serializable
data class Purse(val days: Map<String, Map<LocalDate, Double>> = emptyMap()) {
    /** 余额比上次少了多少，就是花了多少；变多是充值，不算。 */
    fun note(id: String, before: List<Reading>, after: List<Reading>, zone: TimeZone = TimeZone.currentSystemDefault()): Purse {
        var all = days
        for (r in after) {
            val old = before.filter { it.unit == r.unit && it.balance != null && it.observedAt < r.observedAt }.maxByOrNull { it.observedAt } ?: continue
            val spent = old.balance!! - (r.balance ?: continue)
            if (spent <= 0) continue
            val day = r.observedAt.toLocalDateTime(zone).date
            val key = key(id, r.unit)
            val mine = all[key].orEmpty()
            all = all + (key to (mine + (day to (mine[day] ?: 0.0) + spent)).filterKeys { it > day.minus(31, DateTimeUnit.DAY) })
        }
        return if (all === days) this else Purse(all)
    }

    /** 换手机时带走和加回来的那一份。 */
    fun only(id: String) = Purse(days.filterKeys { it.substringBefore(' ') == id })
    fun with(id: String, spent: Map<String, Map<LocalDate, Double>>) = Purse(days + spent.filterKeys { it.substringBefore(' ') == id })

    fun without(id: String) = Purse(days.filterKeys { it.substringBefore(' ') != id })
    fun of(id: String, unit: String?): Map<LocalDate, Double> = days[key(id, unit)].orEmpty()

    private fun key(id: String, unit: String?) = "$id ${unit.orEmpty()}"
}

/** 余额最近花得多快。[lasts] 是照这样还能用多久，没花过就是空的。 */
data class Burn(val spent: Double, val lasts: Duration?) {
    companion object {
        /** 看最近 7 天。记了不到一天的先不算，一开始的几个小时说明不了什么。 */
        fun of(readings: List<Reading>, now: Instant): Burn? {
            val sorted = readings.filter { it.balance != null && it.observedAt <= now }.sortedBy { it.observedAt }
            val last = sorted.lastOrNull() ?: return null
            val from = now - 7.days
            val recent = sorted.dropWhile { it.observedAt < from }.let { some -> listOfNotNull(sorted.lastOrNull { it.observedAt < from }) + some }
            val start = maxOf(recent.first().observedAt, from)
            if (now - start < 20.hours) return null
            val spent = recent.zipWithNext { a, b -> (a.balance!! - b.balance!!).coerceAtLeast(0.0) }.sum()
            val left = last.balance!!
            return Burn(spent, if (spent <= 0.0 || left <= 0) null else (now - start) * (left / spent))
        }
    }
}
