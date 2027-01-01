package app.yuliang.model

import app.yuliang.words.Wording
import kotlinx.datetime.LocalDateTime
import kotlin.math.absoluteValue
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.roundToLong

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
}
