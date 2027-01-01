package app.yuliang.forecast

import app.yuliang.model.Account
import app.yuliang.model.Format
import app.yuliang.model.Provider
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

/**
 * 首屏、托盘和小组件共用的一句话结论：还能用多久，该换哪个。
 * 完整的一句是 [title]；要把数字放大时用 [label] 和 [value] 两截，没有数字可放大时 [value] 是空的。
 */
data class Headline(val label: String, val value: String, val detail: String, val about: Account?) {
    data class Figure(val number: String, val unit: String)

    val title: String get() = if (value.isEmpty()) label else "$label $value"

    /** 和 [title] 一样。 */
    val line: String get() = title
    val tool: Provider? get() = about?.provider

    /** 把 [value] 拆成一个个数字和单位：1 小时、2 分。 */
    val figures: List<Figure> get() = Regex("""(\d+)\s*([^\d\s]+)""").findAll(value).map { Figure(it.groupValues[1], it.groupValues[2]) }.toList()

    companion object {
        fun of(overview: Overview, now: Instant, zone: TimeZone = TimeZone.currentSystemDefault()): Headline {
            val a = overview.advice
            val lost = overview.unreadable.takeIf { it.isNotEmpty() }
                ?.let { all -> all.dropLast(1).joinToString("") { it.title + "、" } + all.last().then("的额度暂时问不到") }
            val about = a.current
                ?: return if (lost != null) Headline(lost, "", "下面是上次读到的数字。", null) else Headline("还没有额度数据", "", "接入一个工具后，这里会显示还能用多久。", null)
            if (a.kind == AdviceKind.FINE) return calm(overview, about, lost)

            val back = a.backAt?.takeIf { it > now }
            val reset = back?.let { Format.clock(it, now, zone, "重置") + "。" }.orEmpty()
            val out = a.runsOutAt?.takeIf { it > now }
            val next = when {
                a.next != null -> (if (out == null) "现在先用 " else "中间先换 ") + a.next.title + "。"
                overview.readable.size < 2 -> ""
                else -> "其他工具也不够用。"
            }
            return when {
                out != null -> Headline(about.then("还能用"), Format.duration(out - now), Format.clock(out, now, zone, "用完") + (if (reset.isEmpty()) "。" else "，$reset") + next, about)
                back != null -> Headline(about.then("用完了，还要等"), Format.duration(back - now), reset + next, about)
                else -> Headline(about.then("用完了"), "", next, about)
            }
        }

        /** 不用操心的时候：说够用，顺便说还剩多少。 */
        private fun calm(overview: Overview, about: Account, lost: String?): Headline {
            val tools = overview.readable
            val tight = overview.tool(about)?.tightest
            val left = tight?.leftPercent?.let(Format::percent)
            // 平时在用的那个问不到，先说眼下能用哪个
            if (lost != null) return Headline("先用 ${about.title}" + (left?.let { "，${tight.kind.quota}还剩 $it%" } ?: ""), "", "$lost。", about)
            if (tools.all { t -> t.windows.all { it.idle } }) return Headline("额度是满的", "", "还没开始用。用起来以后，这里会告诉你几点用完。", about)
            val facts = left?.let { about.then("的") + "${tight.kind.spaced}还剩 $it%，" }.orEmpty()
            if (tight?.forecast?.outlook == Outlook.UNKNOWN) {
                return if (left != null && left <= 20) Headline(about.then("还剩"), "$left%", "再用一会儿，就能估出几点用完。", about)
                else Headline("额度够用", "", facts + "再用一会儿就能估出几点用完。", about)
            }
            val trouble = tools.any { t -> t.tightest?.forecast?.outlook.let { it == Outlook.EXHAUSTED || it == Outlook.RUNS_OUT } }
            return Headline(if (trouble) about.then("够用") else "额度够用", "", facts + if (facts.isEmpty()) "按现在的速度，撑得到重置。" else "按现在的速度撑得到重置。", about)
        }
    }
}
