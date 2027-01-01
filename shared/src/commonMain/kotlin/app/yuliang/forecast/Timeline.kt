package app.yuliang.forecast

import app.yuliang.model.Account
import app.yuliang.model.Format
import app.yuliang.model.Reading
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atTime
import kotlinx.datetime.number
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

enum class StretchKind {
    /** 有得用。 */
    FREE,
    /** 有得用，但照现在的速度会用完。 */
    TIGHT,
    /** 用完了，等重置。 */
    GONE,
}

/** 时间线上的一段，位置是 0 到 1。 */
data class Stretch(val from: Double, val to: Double, val kind: StretchKind)

/** [spoken] 是给读屏软件念的。 */
data class Lane(val owner: Account, val stretches: List<Stretch>, val spoken: String)

/** 横轴上的一个刻度，位置是 0 到 1。 */
data class Tick(val at: Double, val text: String)

/** 接下来 6 小时，每个账户什么时候有得用，什么时候要等。 */
data class Timeline(val lanes: List<Lane>, val ticks: List<Tick>) {
    companion object {
        val SPAN = 6.hours

        fun of(overview: Overview, now: Instant, zone: TimeZone = TimeZone.currentSystemDefault()) =
            Timeline(overview.readable.map { lane(it, now, zone) }, ticks(now, zone))

        private fun lane(tool: ToolState, now: Instant, zone: TimeZone): Lane {
            val end = now + SPAN
            fun at(t: Instant) = ((t - now) / SPAN).coerceIn(0.0, 1.0)
            val stretches = mutableListOf<Stretch>()
            val spoken = mutableListOf<String>()
            var at = now
            for ((from, to) in gaps(tool, now, end)) {
                if (from > at) {
                    stretches += Stretch(at(at), at(from), if (stretches.isEmpty()) StretchKind.TIGHT else StretchKind.FREE)
                    spoken += Format.clock(from, now, zone, "用完")
                }
                stretches += Stretch(at(from), at(to), StretchKind.GONE)
                spoken += if (to < end) Format.clock(to, now, zone, "又能用") else "6 小时内回不来"
                at = to
            }
            if (at < end) stretches += Stretch(at(at), 1.0, StretchKind.FREE)
            return Lane(tool.owner, stretches, tool.owner.title + "：" + if (spoken.isEmpty()) "接下来 6 小时都能用" else spoken.joinToString("，"))
        }

        /** 用不了的几段。两个额度同时用完时，等的是晚的那个。 */
        private fun gaps(tool: ToolState, now: Instant, end: Instant): List<Pair<Instant, Instant>> = tool.windows.mapNotNull { w ->
            val from = when (w.forecast.outlook) {
                Outlook.EXHAUSTED -> now
                Outlook.RUNS_OUT -> w.forecast.runsOutAt
                else -> null
            } ?: return@mapNotNull null
            val to = minOf(w.resetsAt ?: end, end)
            if (from < end && to > from) from to to else null
        }.sortedBy { it.first }.fold(mutableListOf()) { all, (from, to) ->
            val last = all.lastOrNull()
            if (last != null && from <= last.second) all[all.lastIndex] = last.first to maxOf(last.second, to) else all += from to to
            all
        }

        /** 每两小时一个刻度，紧挨着“现在”的不写。 */
        private fun ticks(now: Instant, zone: TimeZone): List<Tick> = (1..6).map { hourOf(now, zone) + it.hours }.mapNotNull { t ->
            val local = t.toLocalDateTime(zone)
            val x = (t - now) / SPAN
            if (local.hour % 2 == 0 && x > 0.1 && x < 0.97) Tick(x, Format.hourMinute(local)) else null
        }

        internal fun hourOf(at: Instant, zone: TimeZone): Instant {
            val t = at.toLocalDateTime(zone)
            return LocalDateTime(t.date, LocalTime(t.hour, 0)).toInstant(zone)
        }
    }
}

/** 一个额度过去是怎么走的，画折线用。[x] 是 0 到 1，[left] 是剩余百分比。 */
data class TrendPoint(val x: Double, val left: Double)

object Trend {
    fun of(history: List<Reading>, from: Instant, now: Instant): List<TrendPoint> {
        val points = mutableListOf<TrendPoint>()
        fun add(at: Instant, left: Double) { if (at in from..now) points += TrendPoint((at - from) / (now - from), left) }
        fun left(r: Reading) = 100 - (r.usedShare ?: 0.0)
        var before: Reading? = null
        for (r in history.filter { it.usedShare != null && it.observedAt <= now }.sortedBy { it.observedAt }) {
            before?.let { old ->
                // 起点之前的最后一条，挪到起点上
                if (old.observedAt < from && r.observedAt >= from) add(from, left(old.at(from)))
                val reset = old.resetsAt
                if (reset != null && reset > old.observedAt && reset <= r.observedAt) {
                    add(reset, left(old)); add(reset, 100.0)
                } else if (left(r) > left(old) + 0.5) {
                    // 提前重置或者换了套餐：直上直下，不画成慢慢涨回来
                    add(r.observedAt, left(old))
                }
            }
            add(r.observedAt, left(r))
            before = r
        }
        val last = before ?: return emptyList()
        if (last.observedAt < from) add(from, left(last.at(from)))
        if (last.resetsAt != null && last.resetsAt > last.observedAt && last.resetsAt <= now) { add(last.resetsAt, left(last)); add(last.resetsAt, 100.0) }
        add(now, left(last.at(now)))
        return points
    }

    /** 横轴上的刻度：两天以内按小时，更长按天。 */
    fun ticks(from: Instant, now: Instant, zone: TimeZone = TimeZone.currentSystemDefault()): List<Tick> {
        val byDay = now - from > 2.days
        val step: Duration = if (byDay) 24.hours else 1.hours
        val start = if (byDay) from.toLocalDateTime(zone).date.atTime(0, 0).toInstant(zone) else Timeline.hourOf(from, zone)
        return generateSequence(start) { it + step }.takeWhile { it < now }.mapNotNull { t ->
            val local = t.toLocalDateTime(zone)
            val x = (t - from) / (now - from)
            if (x < 0 || x > 0.94 || (!byDay && local.hour % 3 != 0)) null
            else Tick(x, if (byDay) "${local.date.month.number}/${local.date.day}" else Format.hourMinute(local))
        }.toList()
    }
}
