package app.yuliang.model

import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

object Format {
    /** 从周一排起。 */
    internal val WEEKDAYS = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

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
        return if (minutes < 24 * 60) "${minutes / 60}:${two(minutes % 60)}" else "${minutes / (24 * 60)} 天"
    }

    /**
     * 当天只写时刻，明天写“明天 09:00”，一周内写“周一 09:00”，更远只写日子“2 月 1 日”。
     * [then] 是跟在后面的词，比如“重置”，数字和汉字之间空一格。
     */
    fun clock(at: Instant, now: Instant, zone: TimeZone = TimeZone.currentSystemDefault(), then: String = ""): String {
        val t = at.toLocalDateTime(zone)
        val time = hourMinute(t)
        val gap = if (then.isEmpty()) "" else " "
        val days = t.date.toEpochDays() - now.toLocalDateTime(zone).date.toEpochDays()
        return when {
            days <= 0 -> time + gap
            days == 1L -> "明天 $time$gap"
            days < 7 -> "${WEEKDAYS[t.date.dayOfWeek.isoDayNumber - 1]} $time$gap"
            else -> "${t.date.month.number} 月 ${t.date.day} 日"
        } + then
    }

    /** 过去的某一刻：今天 16:12、昨天 23:40、1 月 2 日 09:00。 */
    fun past(at: Instant, now: Instant, zone: TimeZone = TimeZone.currentSystemDefault()): String {
        val t = at.toLocalDateTime(zone)
        return when (now.toLocalDateTime(zone).date.toEpochDays() - t.date.toEpochDays()) {
            0L -> "今天"
            1L -> "昨天"
            else -> "${t.date.month.number} 月 ${t.date.day} 日"
        } + " " + hourMinute(t)
    }

    /** 数据有多新：刚刚更新、24 分钟前更新。 */
    fun ago(at: Instant, now: Instant): String = if (now - at < 2.minutes) "刚刚更新" else "${duration(now - at)}前更新"

    /** 剩余百分比向下取整，宁可少说；不到 1% 但没用完时显示 1。 */
    fun percent(left: Double): Int = if (left > 0 && left < 1) 1 else floor(left + 1e-6).roundToInt()

    fun money(amount: Double, unit: String): String {
        val cents = (amount * 100).roundToLong()
        val whole = kotlin.math.abs(cents)
        val body = (if (cents < 0) "-" else "") + "${whole / 100}.${two(whole % 100)}"
        return when (unit) {
            "USD" -> "$$body"
            "CNY" -> "¥$body"
            else -> "$body $unit"
        }
    }

    /** 9,321、1.6 万、1,112 万、1.2 亿。看用量知道个大概就够。 */
    fun tokens(n: Long): String = when {
        n < 10_000 -> grouped(n)
        n < 100_000 -> "${n / 10_000}.${n % 10_000 / 1_000} 万"
        n < 100_000_000 -> "${grouped(n / 10_000)} 万"
        else -> "${n / 100_000_000}.${n % 100_000_000 / 10_000_000} 亿"
    }

    /** 1,000 */
    fun grouped(n: Long): String = n.toString().reversed().chunked(3).joinToString(",").reversed()

    fun hourMinute(t: LocalDateTime): String = "${two(t.hour.toLong())}:${two(t.minute.toLong())}"

    private fun two(n: Long) = n.toString().padStart(2, '0')
}
