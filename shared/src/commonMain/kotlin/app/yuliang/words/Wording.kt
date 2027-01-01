package app.yuliang.words

import app.yuliang.forecast.Alert
import app.yuliang.forecast.AlertEngine
import app.yuliang.forecast.Headline
import app.yuliang.forecast.Lane
import app.yuliang.forecast.Outlook
import app.yuliang.forecast.Overview
import app.yuliang.forecast.Tick
import app.yuliang.forecast.UsageBar
import app.yuliang.forecast.UsageRange
import app.yuliang.forecast.Verdict
import app.yuliang.forecast.WindowState
import app.yuliang.model.Account
import app.yuliang.model.Format
import app.yuliang.model.NameProblem
import app.yuliang.model.Provider
import app.yuliang.model.Trouble
import app.yuliang.model.WindowKind
import app.yuliang.net.AddressProblem
import app.yuliang.parse.Region
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration
import kotlin.time.Instant

/** 会发生在某一刻的事。中文说“15:46 重置”，英文说“resets at 15:46”，前后次序不一样，所以不能拿词去拼。 */
enum class Event { RESET, RUN_OUT, BACK }

/** 通知的标题和正文。 */
data class Notice(val title: String, val text: String)

/**
 * 界面上的话，每种语言一份。计算那边只给取值和数字，句子都在这里拼，
 * 电脑、手机、托盘和提醒说的就是同一句话。加一种语言就再写一份，少一句都编译不过。
 */
abstract class Wording {
    // ---- 名字 ----
    open fun name(provider: Provider): String = provider.displayName
    open fun shortName(provider: Provider): String = provider.shortName

    /** Claude Code，起了名字的是 Claude Code · 公司。 */
    fun title(account: Account): String = named(name(account.provider), account)

    /** 地方小的时候用：Claude · 公司。 */
    fun shortTitle(account: Account): String = named(shortName(account.provider), account)

    private fun named(base: String, account: Account) = if (account.name == null) base else "$base · ${account.name}"

    abstract fun window(kind: WindowKind): String
    /** 5 小时额度、5-hour limit。 */
    abstract fun quota(kind: WindowKind): String
    abstract fun region(region: Region): String
    abstract fun nameProblem(problem: NameProblem): String

    // ---- 时间和数字 ----
    /** 48 分钟、1 小时 26 分、3 天。天以上只说天，够用。 */
    abstract fun duration(d: Duration): String
    /** 15:46、明天 09:00、周一 09:00、2 月 1 日。 */
    abstract fun clock(at: Instant, now: Instant, zone: TimeZone = TimeZone.currentSystemDefault()): String
    /** 15:46 重置、resets at 15:46。 */
    abstract fun event(event: Event, at: Instant, now: Instant, zone: TimeZone = TimeZone.currentSystemDefault()): String
    /** 过去的某一刻：今天 16:12、昨天 23:40、1 月 2 日 09:00。 */
    abstract fun past(at: Instant, now: Instant, zone: TimeZone = TimeZone.currentSystemDefault()): String
    /** 数据有多新：刚刚更新、24 分钟前更新。 */
    abstract fun ago(at: Instant, now: Instant): String
    /** 看用量知道个大概就够：1.6 万、16K。 */
    abstract fun tokens(n: Long): String
    abstract fun weekday(day: LocalDate): String
    /** 1 月 15 日、Jan 15。 */
    abstract fun day(day: LocalDate): String
    /** 刻度上用的短写：1/15、Jan 15。 */
    abstract fun shortDay(day: LocalDate): String
    abstract val today: String
    abstract val unknown: String
    /** 剩 61%、61% left。 */
    abstract fun left(percent: Int): String
    abstract fun list(items: List<String>): String
    /** 两句短的连成一句，空的跳过。 */
    abstract fun join(vararg parts: String): String
    /** 剩 410，共 1,000。 */
    abstract fun amount(used: Double, limit: Double): String
    fun percent(left: Double?): String = left?.let { "${Format.percent(it)}%" } ?: unknown

    // ---- 结论和提醒 ----
    abstract fun headline(verdict: Verdict, now: Instant, zone: TimeZone = TimeZone.currentSystemDefault()): Headline
    fun headline(overview: Overview, now: Instant, zone: TimeZone = TimeZone.currentSystemDefault()): Headline = headline(Verdict.of(overview, now), now, zone)
    abstract fun alert(alert: Alert, overview: Overview, now: Instant, zone: TimeZone = TimeZone.currentSystemDefault()): Notice

    // ---- 一个额度窗口 ----
    protected abstract val usedUp: String
    /** 还没开始计时，卡片上短的和详情页长的。 */
    protected abstract val idle: Pair<String, String>

    /** 卡片上的一句：快用完时说几点用完，不然说几点重置。[old] 是上次读到的旧数字，这时不预测。 */
    fun hint(w: WindowState, now: Instant, old: Boolean = false, zone: TimeZone = TimeZone.currentSystemDefault()): String {
        val reset = w.resetsAt?.let { event(Event.RESET, it, now, zone) }.orEmpty()
        val fate = fate(w, now, old, zone)
        return when {
            w.idle -> idle.first
            w.forecast.outlook == Outlook.RUNS_OUT && !old -> fate
            else -> reset.ifEmpty { fate.ifEmpty { amountOf(w) } }
        }
    }

    /** 详情页上说全：几点用完，几点重置。 */
    fun detail(w: WindowState, now: Instant, old: Boolean = false, zone: TimeZone = TimeZone.currentSystemDefault()): String =
        if (w.idle) idle.second else join(fate(w, now, old, zone).ifEmpty { amountOf(w) }, w.resetsAt?.let { event(Event.RESET, it, now, zone) }.orEmpty())

    private fun fate(w: WindowState, now: Instant, old: Boolean, zone: TimeZone): String = when {
        old -> ""
        w.forecast.outlook == Outlook.EXHAUSTED -> usedUp
        w.forecast.outlook == Outlook.RUNS_OUT -> event(Event.RUN_OUT, w.forecast.runsOutAt!!, now, zone)
        else -> ""
    }

    private fun amountOf(w: WindowState) = if (w.used != null && w.limit != null) amount(w.used, w.limit) else ""

    // ---- 读不到 ----
    /** 在别的设备上看时该怎么说。[computer] 是出问题的那台电脑。 */
    abstract fun elsewhere(trouble: Trouble, computer: String?): String

    abstract fun addressProblem(problem: AddressProblem): String
    /** 自己的后端回了出错的状态码。 */
    abstract fun serverStatus(status: Int): String

    // ---- 时间线和图表 ----
    /** 给读屏软件念的一条。 */
    abstract fun lane(lane: Lane, now: Instant, zone: TimeZone = TimeZone.currentSystemDefault()): String
    fun tick(tick: Tick): String = if (tick.byDay) shortDay(tick.time.date) else Format.hourMinute(tick.time)

    /** 15:00 到 18:00 */
    abstract fun hours(from: Int, to: Int): String
    /** 四成、about 40%。 */
    abstract fun share(share: Double): String

    /** 柱子下面的字，空的就不写。 */
    fun barLabel(bar: UsageBar, range: UsageRange): String = when {
        bar.hour != null -> if (bar.hour % 3 == 0) Format.hour(bar.hour) else ""
        bar.daysAgo == 0 -> today
        range == UsageRange.WEEK -> weekday(bar.day)
        bar.daysAgo % 5 == 0 -> shortDay(bar.day)
        else -> ""
    }

    /** 停在柱子上时的标题。 */
    fun barTitle(bar: UsageBar): String = when {
        bar.hour != null -> hours(bar.hour, bar.hour + 1)
        bar.daysAgo == 0 -> today
        else -> join(day(bar.day), weekday(bar.day))
    }

    protected fun daysUntil(at: LocalDateTime, now: Instant, zone: TimeZone) = (at.date.toEpochDays() - now.toLocalDateTime(zone).date.toEpochDays()).toInt()
    protected fun otherThan(alert: Alert, overview: Overview): Account? = overview.advice.next?.takeIf { it != alert.owner }
    protected fun windowOf(alert: Alert, overview: Overview): WindowState? = overview.tool(alert.owner)?.windows?.firstOrNull { it.kind == alert.window }

    /** 两次读数之间可能一下跳过好几个点，通知里写真实的剩余，不写档位。 */
    protected fun leftOf(alert: Alert, overview: Overview): Int = Format.percent(windowOf(alert, overview)?.leftPercent ?: (100.0 - alert.level))
    protected fun outOf(alert: Alert, overview: Overview): Instant? = windowOf(alert, overview)?.forecast?.takeIf { it.outlook == Outlook.RUNS_OUT }?.runsOutAt
    protected val Alert.isLow get() = level == AlertEngine.LOW

    companion object {
        val ZH: Wording = Chinese
        val EN: Wording = English

        /** 系统语言是中文就用中文，别的都用英文。[tag] 是 zh-CN、en-US 这样的。 */
        fun of(tag: String): Wording = if (tag.startsWith("zh", ignoreCase = true)) ZH else EN
    }
}
