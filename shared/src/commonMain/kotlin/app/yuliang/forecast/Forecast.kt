package app.yuliang.forecast

import app.yuliang.model.Provider
import app.yuliang.model.Reading
import app.yuliang.model.WindowKind
import kotlinx.serialization.Serializable
import kotlin.math.pow
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

@Serializable
enum class Outlook {
    /** 已经用完。 */
    EXHAUSTED,
    /** 按现在的速度，重置前会用完。 */
    RUNS_OUT,
    /** 撑得到重置。 */
    LASTS,
    /** 数据不够，不猜。 */
    UNKNOWN,
}

@Serializable
data class Forecast(val outlook: Outlook, val runsOutAt: Instant? = null, val percentPerHour: Double? = null)

object Forecaster {
    private class Span(val lookback: Duration, val halfLife: Duration, val minimum: Duration)

    private fun spanOf(kind: WindowKind) = when (kind) {
        WindowKind.FIVE_HOUR -> Span(60.minutes, 20.minutes, 5.minutes)
        WindowKind.WEEK -> Span(2.days, 1.days, 3.hours)
        else -> Span(7.days, 3.days, 12.hours)
    }

    /** [history] 是同一工具、同一窗口的读数，顺序不限。 */
    fun forecast(history: List<Reading>, now: Instant): Forecast {
        val latest = history.filter { it.observedAt <= now }.maxByOrNull { it.observedAt } ?: return Forecast(Outlook.UNKNOWN)
        val current = latest.at(now)
        val used = current.usedShare ?: return Forecast(Outlook.UNKNOWN)
        if (used >= 100.0) return Forecast(Outlook.EXHAUSTED, runsOutAt = latest.observedAt)
        // 窗口刚重置过，旧速度不再适用
        if (latest.resetsAt != null && current.resetsAt == null) return Forecast(Outlook.LASTS, percentPerHour = 0.0)

        val rate = recentRate(history, latest, now) ?: averageRate(latest, now) ?: return Forecast(Outlook.UNKNOWN)
        if (rate < 0.01) return Forecast(Outlook.LASTS, percentPerHour = 0.0)
        val left = ((100.0 - used) / rate * 3_600_000).milliseconds
        val out = now + left
        val reset = current.resetsAt
        return when {
            reset == null -> Forecast(Outlook.UNKNOWN, percentPerHour = rate)
            out < reset -> Forecast(Outlook.RUNS_OUT, out, rate)
            else -> Forecast(Outlook.LASTS, percentPerHour = rate)
        }
    }

    /**
     * 最近一段时间的加权平均速度，越近的权重越大，单位是百分点每小时。
     * 最后一次读数到现在没有新数据，说明没在用，这段按零消耗算进去。
     */
    private fun recentRate(history: List<Reading>, latest: Reading, now: Instant): Double? {
        val span = spanOf(latest.window)
        val points = history
            .filter { it.observedAt <= now && sameWindow(it, latest) && it.usedShare != null }
            .sortedBy { it.observedAt }
        // 多取一个回看期之前的点，否则第一段消耗会丢
        val from = points.indexOfLast { now - it.observedAt >= span.lookback }.coerceAtLeast(0)
        val recent = points.drop(from)
        if (recent.size < 2 || now - recent.first().observedAt < span.minimum) return null

        var spent = 0.0
        var hours = 0.0
        fun add(start: Instant, end: Instant, percent: Double) {
            val begin = maxOf(start, now - span.lookback)
            val length = end - begin
            if (length <= Duration.ZERO) return
            val share = length / (end - start)
            val weight = 0.5.pow((now - (begin + length / 2)) / span.halfLife)
            spent += percent.coerceAtLeast(0.0) * share * weight
            hours += length / 1.hours * weight
        }
        recent.zipWithNext { a, b -> if (b.observedAt > a.observedAt) add(a.observedAt, b.observedAt, b.usedShare!! - a.usedShare!!) }
        add(recent.last().observedAt, now, 0.0)
        return if (hours > 0) spent / hours else null
    }

    /** 样本不够时，用整个窗口到目前为止的平均速度。窗口刚开始的一成时间里不猜。 */
    private fun averageRate(latest: Reading, now: Instant): Double? {
        // 这两家的一期可能是一年，不知道从哪天开始的，按一个月算会把速度说得太快
        if (latest.provider == Provider.MIMO || latest.provider == Provider.FIRECRAWL) return null
        val length = latest.window.length ?: return null
        val reset = latest.resetsAt ?: return null
        val elapsed = now - (reset - length)
        if (elapsed < length / 10) return null
        return latest.usedShare!! / (elapsed / 1.hours)
    }

    /** 重置时间相差几分钟以内算同一个窗口，各家给的时间会抖动。 */
    private fun sameWindow(a: Reading, b: Reading): Boolean {
        val x = a.resetsAt
        val y = b.resetsAt
        if (x == null || y == null) return x == y
        return (x - y).absoluteValue < 10.minutes
    }
}
