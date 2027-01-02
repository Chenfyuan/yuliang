package app.yuanque.data

import app.yuliang.model.Reading
import app.yuliang.model.WindowKind
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/**
 * 每周、每月的额度按天分开，今天分到多少、已经用了多少。数字都是整个额度的百分之几。
 * 每天零点照剩下的重新分一次：昨天用多了，今天就少一点；昨天没用完，今天就多一点。
 */
data class Portion(val window: WindowKind, val share: Double, val spent: Double, /** 今天是周末，周末不分。 */ val rest: Boolean = false) {
    val left: Double get() = (share - spent).coerceAtLeast(0.0)
    /** 今天分到的用完了。 */
    val over: Boolean get() = !rest && spent >= share - 0.05
    /** 今天分到的快用完了。剩下的零头写成百分之零点几，看了也没用。 */
    val near: Boolean get() = !rest && !over && left < share * 0.15
    /** 一天本来就只分到一点点，得省着用。 */
    val thin: Boolean get() = !rest && !over && !near && left < 1

    companion object {
        /** [readings] 是同一个账户同一个窗口的读数。[workdays] 是只分给周一到周五。算不出来的返回空。 */
        fun of(readings: List<Reading>, now: Instant, workdays: Boolean = false, zone: TimeZone = TimeZone.currentSystemDefault()): Portion? {
            val known = readings.filter { it.observedAt <= now && it.usedShare != null }.sortedBy { it.observedAt }
            val last = known.lastOrNull() ?: return null
            if (last.window != WindowKind.WEEK && last.window != WindowKind.MONTH) return null
            // 一年期的套餐也按“每月”这一格放着，分到一天没有意义
            val reset = last.resetsAt?.takeIf { it > now && it - now < 45.days } ?: return null
            // 一点没用时，重置时间总在往后挪，不能当真
            if (last.usedShare == 0.0 && last.window == WindowKind.WEEK && (reset - last.observedAt - 7.days).absoluteValue < 2.minutes) return null

            val day = now.toLocalDateTime(zone).date
            val midnight = day.atStartOfDayIn(zone)
            val same = known.filter { it.resetsAt?.let { r -> (r - reset).absoluteValue < 10.minutes } == true }
            val eve = same.lastOrNull { it.observedAt < midnight }?.takeIf { midnight - it.observedAt < 6.hours }
            val first = same.first { it.observedAt >= midnight || it === last }
            // 今天才重置的，从重置那一刻的满额算起
            val fresh = known.lastOrNull { it.observedAt < first.observedAt }?.takeIf { it.resetsAt != null && it.resetsAt!! <= first.observedAt && it.resetsAt!! >= midnight }
            val start = when { fresh != null -> 100.0; eve != null -> 100 - eve.usedShare!!; else -> 100 - first.usedShare!! }
            if (start <= 0) return null
            val from = fresh?.resetsAt ?: midnight
            val tomorrow = day.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone)

            fun span(a: Instant, b: Instant, work: Boolean): Duration {
                var sum = Duration.ZERO
                var date = a.toLocalDateTime(zone).date
                while (true) {
                    val x = maxOf(a, date.atStartOfDayIn(zone))
                    if (x >= b) return sum
                    val next = date.plus(1, DateTimeUnit.DAY)
                    if (!work || !date.dayOfWeek.weekend) sum += minOf(b, next.atStartOfDayIn(zone)) - x
                    date = next
                }
            }
            val spent = (start - (100 - last.usedShare!!)).coerceAtLeast(0.0)
            // 重置前只剩周末了，就照平常分
            val work = workdays && span(from, reset, true) > Duration.ZERO
            val today = span(from, minOf(tomorrow, reset), work)
            if (today == Duration.ZERO) return Portion(last.window, 0.0, spent, rest = true)
            return Portion(last.window, start * (today / span(from, reset, work)), spent)
        }

        private val DayOfWeek.weekend: Boolean get() = this == DayOfWeek.SATURDAY || this == DayOfWeek.SUNDAY
    }
}
