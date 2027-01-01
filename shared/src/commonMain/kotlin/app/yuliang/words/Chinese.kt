package app.yuliang.words

import app.yuliang.forecast.Alert
import app.yuliang.forecast.AlertEngine
import app.yuliang.forecast.Headline
import app.yuliang.forecast.Lane
import app.yuliang.forecast.Overview
import app.yuliang.forecast.Verdict
import app.yuliang.forecast.VerdictKind
import app.yuliang.model.Format
import app.yuliang.model.NameProblem
import app.yuliang.model.Trouble
import app.yuliang.model.WindowKind
import app.yuliang.net.AddressProblem
import app.yuliang.parse.Region
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** 简体中文。汉字和字母、数字之间空一格。 */
internal object Chinese : Wording() {
    override fun window(kind: WindowKind) = when (kind) {
        WindowKind.FIVE_HOUR -> "5 小时"
        WindowKind.WEEK -> "每周"
        WindowKind.MONTH -> "本月"
        WindowKind.BALANCE -> "余额"
    }

    override fun quota(kind: WindowKind) = window(kind) + "额度"
    override fun region(region: Region) = if (region == Region.CHINA) "国内版" else "国际版"
    override fun nameProblem(problem: NameProblem) = if (problem == NameProblem.TOO_LONG) "名字最多 12 个字" else "已经有一个叫这个名字的了"

    override fun duration(d: Duration): String {
        val minutes = d.inWholeMinutes.coerceAtLeast(0)
        return when {
            minutes < 1 -> "不到 1 分钟"
            minutes < 60 -> "$minutes 分钟"
            minutes < 24 * 60 -> if (minutes % 60 == 0L) "${minutes / 60} 小时" else "${minutes / 60} 小时 ${minutes % 60} 分"
            else -> "${minutes / (24 * 60)} 天"
        }
    }

    override fun clock(at: Instant, now: Instant, zone: TimeZone): String {
        val t = at.toLocalDateTime(zone)
        val days = daysUntil(t, now, zone)
        return when {
            days <= 0 -> Format.hourMinute(t)
            days == 1 -> "明天 ${Format.hourMinute(t)}"
            days < 7 -> "${weekday(t.date)} ${Format.hourMinute(t)}"
            else -> day(t.date)
        }
    }

    override fun event(event: Event, at: Instant, now: Instant, zone: TimeZone): String {
        val word = when (event) { Event.RESET -> "重置"; Event.RUN_OUT -> "用完"; Event.BACK -> "又能用" }
        // 数字后面空一格，“2 月 1 日重置”不用空
        return clock(at, now, zone).let { if (it.last().isDigit()) "$it $word" else it + word }
    }

    override fun past(at: Instant, now: Instant, zone: TimeZone): String {
        val t = at.toLocalDateTime(zone)
        return when (daysUntil(t, now, zone)) { 0 -> "今天"; -1 -> "昨天"; else -> day(t.date) } + " " + Format.hourMinute(t)
    }

    override fun ago(at: Instant, now: Instant) = if (now - at < 2.minutes) "刚刚更新" else "${duration(now - at)}前更新"

    override fun tokens(n: Long) = when {
        n < 10_000 -> Format.grouped(n)
        n < 100_000 -> "${n / 10_000}.${n % 10_000 / 1_000} 万"
        n < 100_000_000 -> "${Format.grouped(n / 10_000)} 万"
        else -> "${n / 100_000_000}.${n % 100_000_000 / 10_000_000} 亿"
    }

    override fun weekday(day: LocalDate) = "周" + "一二三四五六日"[day.dayOfWeek.isoDayNumber - 1]
    override fun day(day: LocalDate) = "${day.month.number} 月 ${day.day} 日"
    override fun shortDay(day: LocalDate) = "${day.month.number}/${day.day}"
    override val today = "今天"
    override val unknown = "未知"
    override fun left(percent: Int) = "剩 $percent%"
    override fun list(items: List<String>) = items.joinToString("、")
    override fun join(vararg parts: String) = parts.filter { it.isNotEmpty() }.joinToString("，")
    override fun amount(used: Double, limit: Double) = "剩 ${Format.grouped((limit - used).roundToLong())}，共 ${Format.grouped(limit.roundToLong())}"
    override val usedUp = "用完了"
    override val idle = "用了才计时" to "还没开始用，用了才计时"

    /** 接在“的”后面时，汉字和数字之间空一格：的 5 小时额度、的每周额度。 */
    private fun of(kind: WindowKind) = if (kind == WindowKind.FIVE_HOUR) "的 ${quota(kind)}" else "的${quota(kind)}"

    override fun headline(verdict: Verdict, now: Instant, zone: TimeZone): Headline {
        val v = verdict
        val name = v.about?.let(::title).orEmpty()
        val lost = if (v.lost.isEmpty()) "" else list(v.lost.map(::title)) + " 的额度暂时问不到"
        val facts = if (v.window != null && v.left != null) "$name ${of(v.window)}还剩 ${v.left}%，" else ""
        fun say(label: String, detail: String, value: String = "") = Headline(label, value, detail, v.about)
        return when (v.kind) {
            VerdictKind.EMPTY -> say("还没有额度数据", "接入一个工具后，这里会显示还能用多久。")
            VerdictKind.UNREADABLE -> say(lost, "下面是上次读到的数字。")
            VerdictKind.RUNS_OUT, VerdictKind.GONE -> {
                val reset = v.backAt?.let { event(Event.RESET, it, now, zone) + "。" }.orEmpty()
                val next = when {
                    v.next != null -> (if (v.kind == VerdictKind.GONE) "现在先用 " else "中间先换 ") + title(v.next) + "。"
                    v.nothingElse -> "其他工具也不够用。"
                    else -> ""
                }
                when {
                    v.runsOutAt != null -> say("$name 还能用", event(Event.RUN_OUT, v.runsOutAt, now, zone) + (if (reset.isEmpty()) "。" else "，$reset") + next, duration(v.runsOutAt - now))
                    v.backAt != null -> say("$name 用完了，还要等", reset + next, duration(v.backAt - now))
                    else -> say("$name 用完了", next)
                }
            }
            // 平时在用的那个问不到，先说眼下能用哪个
            VerdictKind.INSTEAD -> say("先用 $name" + if (v.window != null && v.left != null) "，${quota(v.window)}还剩 ${v.left}%" else "", "$lost。")
            VerdictKind.FULL -> say("额度是满的", "还没开始用。用起来以后，这里会告诉你几点用完。")
            VerdictKind.UNSURE_LOW -> say("$name 还剩", "再用一会儿，就能估出几点用完。", "${v.left}%")
            VerdictKind.UNSURE -> say("额度够用", facts + "再用一会儿就能估出几点用完。")
            VerdictKind.ENOUGH -> say(if (v.othersShort) "$name 够用" else "额度够用", facts + if (facts.isEmpty()) "按现在的速度，撑得到重置。" else "按现在的速度撑得到重置。")
        }
    }

    override fun alert(alert: Alert, overview: Overview, now: Instant, zone: TimeZone): Notice {
        val name = title(alert.owner)
        val quota = quota(alert.window)
        val back = alert.resetsAt?.takeIf { it > now }?.let { event(Event.RESET, it, now, zone) }.orEmpty()
        val other = otherThan(alert, overview)?.let(::title)
        return when (alert.level) {
            AlertEngine.BACK -> Notice("$name 额度回来了", "${quota}已重置，可以接着用。")
            AlertEngine.GONE -> Notice("$name 用完了", join("${quota}用完了", back) + "。" + other?.let { "可以先换 $it。" }.orEmpty())
            else -> {
                val left = leftOf(alert, overview)
                val out = outOf(alert, overview)?.let { "照现在的速度 " + event(Event.RUN_OUT, it, now, zone) }.orEmpty()
                Notice("$name " + if (alert.isLow) "只剩 $left% 了" else "快用完了", join("${quota}剩 $left%", out, back) + "。" + other?.let { "中间可以先换 $it。" }.orEmpty())
            }
        }
    }

    override fun elsewhere(trouble: Trouble, computer: String?): String {
        val there = computer?.let { "“$it”" } ?: "电脑"
        return when (trouble) {
            Trouble.OTHER_PROVIDER -> "在${there}上切回官方登录就恢复"
            Trouble.SIGNED_OUT -> "要在${there}上重新登录"
            Trouble.NOT_INSTALLED -> "要在${there}上装好"
            Trouble.TOO_OLD -> "要在${there}上更新"
            Trouble.BAD_KEY -> "要在${there}上换一个 Key"
            Trouble.NO_PLAN -> "这个账号没有订阅额度"
            Trouble.FAILED -> "暂时读不到，会自动再试"
        }
    }

    override fun addressProblem(problem: AddressProblem) = when (problem) {
        AddressProblem.NOT_AN_ADDRESS -> "地址要以 https:// 开头"
        AddressProblem.PUBLIC_HTTP -> "公网地址要用 https，不然令牌会明文传输"
    }

    override fun serverStatus(status: Int) = when (status) {
        401, 403 -> "令牌不对，或者已经被吊销"
        404 -> "这个地址上没有圆缺后端"
        else -> "后端返回 $status"
    }

    override fun lane(lane: Lane, now: Instant, zone: TimeZone): String = title(lane.owner) + "：" + lane.gaps.flatMap { gap ->
        listOfNotNull(gap.from?.let { event(Event.RUN_OUT, it, now, zone) }, gap.to?.let { event(Event.BACK, it, now, zone) } ?: "6 小时内回不来")
    }.joinToString("，").ifEmpty { "接下来 6 小时都能用" }

    override fun hours(from: Int, to: Int) = "${Format.hour(from)} 到 ${Format.hour(to)}"

    override fun share(share: Double) = when (val n = (share * 10).roundToInt()) {
        in 10..Int.MAX_VALUE -> "几乎全部"
        5 -> "一半"
        in Int.MIN_VALUE..1 -> "一成"
        else -> "一二三四五六七八九"[n - 1] + "成"
    }
}
