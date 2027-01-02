package app.yuanque.data

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.serialization.Serializable

/**
 * 套餐哪天到期。各家都查不到，是用户自己填的，只存在手机里。
 * [date] 是填的那一天，自动续的从它一期一期往后数：31 号续的，到了二月就是月底那天，三月又回到 31 号。
 */
@Serializable
data class Renewal(
    val date: LocalDate,
    val every: Every = Every.ONCE,
    /** 提前几天提醒，0 是当天。不提醒的是空的。 */
    val ahead: Int? = 3,
    /** 哪天填的。刚填完自己心里有数，当天不提醒。 */
    val since: LocalDate? = null,
) {
    enum class Every { ONCE, MONTH, YEAR }

    /** 从 [today] 看，下一次是哪天。不自动续的就是填的那天，可能已经过了。 */
    fun next(today: LocalDate): LocalDate {
        if (every == Every.ONCE || date >= today) return date
        val months = (today.year - date.year) * 12 + today.month.ordinal - date.month.ordinal
        val step = if (every == Every.MONTH) 1 else 12
        var n = months / step
        while (date.plus(n * step, DateTimeUnit.MONTH) < today) n++
        return date.plus(n * step, DateTimeUnit.MONTH)
    }

    /** 这一次哪天提醒。不提醒的、已经到期的、今天填今天就到的是空的。 */
    fun call(today: LocalDate): LocalDate? {
        val next = next(today)
        if (ahead == null || next < today) return null
        val day = next.minus(ahead, DateTimeUnit.DAY)
        val first = since?.plus(1, DateTimeUnit.DAY) ?: return day
        return maxOf(day, first).takeIf { it <= next }
    }

    /** 该在卡片上写一声了：快到了，还没过。不提醒的也写，只是不响。 */
    fun near(today: LocalDate): Boolean = next(today).let { it >= today && it.minus(ahead ?: 3, DateTimeUnit.DAY) <= today }

    companion object {
        /** 能选的提前几天，空的是不提醒。 */
        val AHEAD = listOf(0, 1, 3, 7, null)
        /** 几点以后才提醒，不在一大早响。 */
        const val HOUR = 9
    }
}
