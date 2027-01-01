package app.yuliang.forecast

import app.yuliang.model.Account
import app.yuliang.model.Provider
import app.yuliang.words.Wording
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

/**
 * 首屏、托盘和小组件共用的一句话结论：还能用多久，该换哪个。由 [Wording.headline] 按语言拼好。
 * 完整的一句是 [title]。要把时间放大时用 [value]，它是 [title] 里的一截，前后是 [label] 和 [after]；没有可放大的时 [value] 是空的。
 */
data class Headline(val title: String, val value: String, val detail: String, val about: Account?) {
    data class Figure(val number: String, val unit: String)

    val label: String get() = if (value.isEmpty()) title else title.substringBefore(value).trim()
    /** 中文里没有，英文是 left 这样的。 */
    val after: String get() = if (value.isEmpty()) "" else title.substringAfter(value).trim()

    /** 和 [title] 一样。 */
    val line: String get() = title
    val tool: Provider? get() = about?.provider

    /** 把 [value] 拆成一个个数字和单位：1 小时、2 分。 */
    val figures: List<Figure> get() = Regex("""(\d+)\s*([^\d\s]+)""").findAll(value).map { Figure(it.groupValues[1], it.groupValues[2]) }.toList()

    companion object {
        /** 只有中文。安卓换成 [Wording.headline] 以后删掉。 */
        fun of(overview: Overview, now: Instant, zone: TimeZone = TimeZone.currentSystemDefault()): Headline = Wording.ZH.headline(overview, now, zone)
    }
}
