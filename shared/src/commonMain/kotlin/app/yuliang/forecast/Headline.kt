package app.yuliang.forecast

import app.yuliang.model.Format
import app.yuliang.model.Provider
import kotlinx.datetime.TimeZone
import kotlin.time.Duration
import kotlin.time.Instant

/** 首屏、托盘和小组件共用的一句话结论。figures 是大号数字和它的单位。 */
data class Headline(val label: String, val figures: List<Figure>, val detail: String, val tool: Provider?) {
    data class Figure(val number: String, val unit: String)

    /** 合成一行，给托盘标题和通知用。 */
    val line: String get() = (label + " " + figures.joinToString(" ") { if (it.unit == "%") it.number + "%" else it.number + " " + it.unit }).trim()

    companion object {
        fun of(overview: Overview, now: Instant, zone: TimeZone = TimeZone.currentSystemDefault()): Headline {
            val a = overview.advice
            val name = a.tool?.displayName.orEmpty()
            val back = a.backAt?.takeIf { it > now }
            val reset = back?.let { "${Format.clock(it, now, zone)} 重置。" }.orEmpty()
            val exhausted = a.runsOutAt == null || a.runsOutAt <= now
            val alone = overview.tools.size < 2
            return when (a.kind) {
                AdviceKind.EMPTY -> Headline("还没有额度数据", emptyList(), "接入一个工具后，这里会显示还能用多久。", null)
                AdviceKind.FINE -> {
                    val tight = overview.tools.firstOrNull { it.provider == a.tool }?.tightest
                    val left = tight?.leftPercent
                    Headline(
                        label = "$name 还剩",
                        figures = if (left == null) emptyList() else listOf(Figure(Format.percent(left).toString(), "%")),
                        detail = when {
                            tight?.forecast?.outlook == Outlook.UNKNOWN -> "再用一会儿，就能估出几点用完。"
                            alone || overview.tools.any { t -> t.tightest?.forecast?.outlook.let { it == Outlook.EXHAUSTED || it == Outlook.RUNS_OUT } } -> "按现在的速度，撑得到重置。"
                            else -> "按现在的速度，都撑得到重置。"
                        },
                        tool = a.tool,
                    )
                }
                else -> {
                    val next = when {
                        a.switchTo != null && exhausted -> "现在先用 ${a.switchTo.shortName}。"
                        a.switchTo != null -> "中间先换 ${a.switchTo.shortName}。"
                        alone -> ""
                        else -> "其他工具也不够用。"
                    }
                    if (exhausted) {
                        Headline(if (back != null) "$name 用完了，还要等" else "$name 用完了", back?.let { figures(it - now) }.orEmpty(), reset + next, a.tool)
                    } else {
                        val out = "${Format.clock(a.runsOutAt!!, now, zone)} 用完"
                        Headline("$name 还能用", figures(a.runsOutAt - now), (if (reset.isEmpty()) "$out。" else "$out，$reset") + next, a.tool)
                    }
                }
            }
        }

        private fun figures(d: Duration): List<Figure> {
            val minutes = d.inWholeMinutes.coerceAtLeast(1)
            return when {
                minutes < 60 -> listOf(Figure("$minutes", "分钟"))
                minutes < 24 * 60 -> listOf(Figure("${minutes / 60}", "小时")) + if (minutes % 60 > 0) listOf(Figure("${minutes % 60}", "分")) else emptyList()
                else -> listOf(Figure("${minutes / (24 * 60)}", "天"))
            }
        }
    }
}
