package app.yuliang.model

import app.yuliang.words.Wording
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlin.math.absoluteValue
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.time.Duration
import kotlin.time.Instant

/** 各种语言写法都一样的数字和时刻。分语言的在 [Wording]。 */
object Format {
    /** 剩余百分比向下取整，宁可少说；不到 1% 但没用完时显示 1。 */
    fun percent(left: Double): Int = if (left > 0 && left < 1) 1 else floor(left + 1e-6).roundToInt()

    fun money(amount: Double, unit: String): String {
        val cents = (amount * 100).roundToLong()
        val whole = cents.absoluteValue
        val body = "${whole / 100}.${two(whole % 100)}"
        return (if (cents < 0) "-" else "") + when (unit) {
            "USD" -> "$$body"
            "CNY" -> "¥$body"
            else -> "$body $unit"
        }
    }

    /** 1,000 */
    fun grouped(n: Long): String = (if (n < 0) "-" else "") + n.absoluteValue.toString().reversed().chunked(3).joinToString(",").reversed()

    fun hourMinute(t: LocalDateTime): String = "${two(t.hour.toLong())}:${two(t.minute.toLong())}"

    /** 15:00 */
    fun hour(h: Int): String = "${two(h.toLong())}:00"

    private fun two(n: Long) = n.toString().padStart(2, '0')

    // ---- 下面几个只有中文，安卓换成 Wording 以后删掉 ----

    fun duration(d: Duration): String = Wording.ZH.duration(d)

    /** 小组件用的短写：1:26、3 天。 */
    fun shortDuration(d: Duration): String = d.inWholeMinutes.coerceAtLeast(0).let { if (it < 24 * 60) "${it / 60}:${two(it % 60)}" else duration(d) }

    fun clock(at: Instant, now: Instant, zone: TimeZone = TimeZone.currentSystemDefault()): String = Wording.ZH.whenAt(at, now, zone)
}
