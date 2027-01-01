package app.yuliang.model

import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.time.Duration
import kotlin.time.Instant

object Format {
    /** 48 分钟、1 小时 26 分、3 天。天以上只说天，够用。 */
    fun duration(d: Duration): String {
        val minutes = d.inWholeMinutes.coerceAtLeast(0)
        return when {
            minutes < 1 -> "不到 1 分钟"
            minutes < 60 -> "$minutes 分钟"
            minutes < 24 * 60 -> if (minutes % 60 == 0L) "${minutes / 60} 小时" else "${minutes / 60} 小时 ${minutes % 60} 分"
            else -> "${minutes / (24 * 60)} 天"
        }
    }

    /** 托盘和小组件用的短写：1:26、3 天。 */
    fun shortDuration(d: Duration): String {
        val minutes = d.inWholeMinutes.coerceAtLeast(0)
        return if (minutes < 24 * 60) "${minutes / 60}:${(minutes % 60).toString().padStart(2, '0')}" else "${minutes / (24 * 60)} 天"
    }

    /** 当天只写时刻，明天写“明天 09:00”，更远写“1 月 8 日 09:00”。 */
    fun clock(at: Instant, now: Instant, zone: TimeZone = TimeZone.currentSystemDefault()): String {
        val t = at.toLocalDateTime(zone)
        val time = "${t.hour.toString().padStart(2, '0')}:${t.minute.toString().padStart(2, '0')}"
        val days = t.date.toEpochDays() - now.toLocalDateTime(zone).date.toEpochDays()
        return when (days) {
            0L -> time
            1L -> "明天 $time"
            else -> "${t.date.month.ordinal + 1} 月 ${t.date.day} 日 $time"
        }
    }

    /** 剩余百分比向下取整，宁可少说；不到 1% 但没用完时显示 1。 */
    fun percent(left: Double): Int = if (left > 0 && left < 1) 1 else floor(left + 1e-6).roundToInt()

    fun money(amount: Double, unit: String): String {
        val cents = (amount * 100).roundToLong()
        val body = "${cents / 100}.${(kotlin.math.abs(cents) % 100).toString().padStart(2, '0')}"
        return when (unit) {
            "USD" -> "$$body"
            "CNY" -> "¥$body"
            else -> "$body $unit"
        }
    }
}
