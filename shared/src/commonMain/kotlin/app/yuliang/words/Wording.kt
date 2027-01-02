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
import app.yuliang.forecast.VerdictKind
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
import kotlinx.datetime.TimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** 通知的标题和正文。 */
data class Notice(val title: String, val text: String)

/**
 * 把语言表里的话拼成完整的句子。计算那边只给取值和数字，句子都在这里出，
 * 电脑、手机、托盘和提醒说的就是同一句话。规则在 docs/文案.md，话在 docs/words.json。
 */
class Wording private constructor(val language: Language) {
    private val zh = language == Language.ZH

    /** 一条完整的话，能单独放在一行上。英文里第一个字母大写。 */
    operator fun get(word: Word, vararg fill: Pair<String, Any>): String = start(mid(word, *fill))

    /** 分单复数的，[n] 顺便填进 {n}。 */
    fun count(word: Word, n: Int, vararg fill: Pair<String, Any>): String = start(fill(if (!zh && n == 1) word.one ?: word.en else if (zh) word.zh else word.en, arrayOf("n" to n, *fill)))

    /** 放在句子中间的话，第一个字母不改大写。 */
    fun mid(word: Word, vararg fill: Pair<String, Any>): String = fill(if (zh) word.zh else word.en, fill)

    private fun fill(template: String, fill: Array<out Pair<String, Any>>): String = fill.fold(template) { text, (name, value) ->
        val mark = "{$name}"
        val at = text.indexOf(mark)
        if (at < 0) return@fold text
        val put = value.toString()
        val before = text.substring(0, at)
        var after = text.substring(at + mark.length)
        // 中文的规矩：汉字后面跟着数字空一格（的 5 小时额度），“1 月 12 日”后面不空格（1 月 12 日重置）
        val gap = if (zh && before.lastOrNull()?.isHan() == true && put.firstOrNull()?.isDigit() == true) " " else ""
        if (zh && put.lastOrNull() == '日') after = after.removePrefix(" ")
        before + gap + put + after
    }

    private fun Char.isHan() = this in '\u4e00'..'\u9fff'
    private fun start(text: String) = if (zh) text else text.replaceFirstChar { it.uppercase() }

    /** 几个小句连成一行，空的跳过：中文用“，”，英文用逗号，后面的小句小写开头。 */
    private fun clauses(vararg parts: String): String = parts.filter { it.isNotEmpty() }.joinToString(if (zh) "，" else ", ")

    /** 几句完整的话连着写：中文直接接上，英文空一格。 */
    fun sentences(vararg parts: String?): String = parts.filterNot { it.isNullOrEmpty() }.joinToString(if (zh) "" else " ")

    // ---- 名字 ----
    fun name(provider: Provider): String = when (provider) {
        Provider.SILICONFLOW -> get(W.PROVIDER_SILICONFLOW)
        Provider.GLM -> get(W.PROVIDER_GLM)
        Provider.MIMO -> get(W.PROVIDER_MIMO)
        Provider.STEPFUN -> get(W.PROVIDER_STEPFUN)
        else -> provider.displayName
    }
    fun shortName(provider: Provider): String = if (provider == Provider.SILICONFLOW || provider == Provider.STEPFUN) name(provider) else provider.shortName

    /** Claude Code，起了名字的是 Claude Code · 公司。 */
    fun title(account: Account): String = named(name(account.provider), account.name)

    /** 地方小的时候用：Claude · 公司。 */
    fun shortTitle(account: Account): String = named(shortName(account.provider), account.name)

    private fun named(base: String, name: String?) = if (name == null) base else get(W.NAME_SHORT, "provider" to base, "name" to name)

    /** A、B 和 C 几个账户的名字。 */
    fun names(accounts: List<Account>): String = accounts.map(::title).let { all ->
        if (zh) all.joinToString("、") else if (all.size < 2) all.joinToString() else all.dropLast(1).joinToString(", ") + " and " + all.last()
    }

    /** 5 小时、每周、本月、余额。 */
    fun window(kind: WindowKind): String = start(windowWord(kind))

    /** 5 小时额度、每周额度。小米 MiMo 的一期可能是一年，New API 说的是一个 Key 的总数，都不能说“本月”，所以给得出服务的要给 [of]。 */
    fun quota(kind: WindowKind, of: Provider? = null): String = start(quotaWord(kind, of))

    private fun windowWord(kind: WindowKind, of: Provider? = null) = mid(if (of in BY_PLAN) W.WINDOW_PLAN_QUOTA else if (of == Provider.NEW_API) W.WINDOW_KEY_QUOTA else when (kind) {
        WindowKind.FIVE_HOUR -> W.WINDOW_FIVE_HOUR
        WindowKind.WEEK -> W.WINDOW_WEEK
        WindowKind.MONTH -> W.WINDOW_MONTH
        WindowKind.BALANCE -> W.QUOTA_BALANCE
    })

    private fun quotaWord(kind: WindowKind, of: Provider? = null) = mid(if (of in BY_PLAN) W.WINDOW_PLAN_QUOTA else if (of == Provider.NEW_API) W.WINDOW_KEY_QUOTA else when (kind) {
        WindowKind.FIVE_HOUR -> W.WINDOW_FIVE_HOUR_QUOTA
        WindowKind.WEEK -> W.WINDOW_WEEK_QUOTA
        WindowKind.MONTH -> W.WINDOW_MONTH_QUOTA
        WindowKind.BALANCE -> W.WINDOW_BALANCE_QUOTA
    })

    fun region(region: Region): String = get(if (region == Region.CHINA) W.ACCOUNT_KEY_CN else W.ACCOUNT_KEY_GLOBAL)

    /** [name] 是用户填的那个。 */
    fun nameProblem(problem: NameProblem, name: String): String = when (problem) {
        NameProblem.NEEDED -> get(W.ACCOUNT_NAME_NEEDED)
        NameProblem.TOO_LONG -> get(W.ACCOUNT_NAME_TOO_LONG)
        NameProblem.TAKEN -> get(W.ACCOUNT_NAME_TAKEN, "name" to name.trim())
    }

    // ---- 时间和数字 ----
    /** 48 分钟、1 小时 26 分、3 天。天以上只说天，够用。 */
    fun duration(d: Duration): String {
        val minutes = d.inWholeMinutes.coerceAtLeast(0).toInt()
        val (h, m) = minutes / 60 to minutes % 60
        return when {
            minutes < 1 -> mid(W.DURATION_ZERO)
            minutes < 60 -> mid(W.DURATION_MINUTES, "m" to m)
            h < 24 -> if (m == 0) mid(W.DURATION_HOURS, "h" to h) else mid(W.DURATION_HOURS_MINUTES, "h" to h, "m" to m)
            else -> count(W.DURATION_DAYS, h / 24)
        }
    }

    /** 将来的时刻：18:03、明天 09:00、周三 09:00、1 月 12 日；at 18:03、Wed at 09:00、on Jan 12。 */
    fun whenAt(at: Instant, now: Instant, zone: TimeZone = TimeZone.currentSystemDefault()): String {
        val t = at.toLocalDateTime(zone)
        val days = days(at, now, zone)
        val time = "time" to Format.hourMinute(t)
        return when {
            days <= 0 -> mid(W.WHEN_TODAY, time)
            days == 1 -> mid(W.WHEN_TOMORROW, time)
            days < 7 -> mid(W.WHEN_WEEKDAY, "weekday" to weekday(t.date), time)
            else -> mid(W.WHEN_DATE, "date" to day(t.date))
        }
    }

    /** 过去的时刻：今天 16:12、昨天 23:40、1 月 2 日 09:00。 */
    fun past(at: Instant, now: Instant, zone: TimeZone = TimeZone.currentSystemDefault()): String {
        val t = at.toLocalDateTime(zone)
        val time = "time" to Format.hourMinute(t)
        return when (days(at, now, zone)) {
            0 -> mid(W.PAST_TODAY, time)
            -1 -> mid(W.PAST_YESTERDAY, time)
            else -> mid(W.PAST_DATE, "date" to day(t.date), time)
        }
    }

    private fun days(at: Instant, now: Instant, zone: TimeZone) = (at.toLocalDateTime(zone).date.toEpochDays() - now.toLocalDateTime(zone).date.toEpochDays()).toInt()

    /** 15:46 重置。 */
    fun resets(at: Instant, now: Instant, zone: TimeZone = TimeZone.currentSystemDefault()): String = get(W.RESETS, "when" to whenAt(at, now, zone))
    fun runsOut(at: Instant, now: Instant, zone: TimeZone = TimeZone.currentSystemDefault()): String = get(W.RUNS_OUT, "when" to whenAt(at, now, zone))
    private fun midResets(at: Instant, now: Instant, zone: TimeZone) = mid(W.RESETS, "when" to whenAt(at, now, zone))
    private fun midRunsOut(at: Instant, now: Instant, zone: TimeZone) = mid(W.RUNS_OUT, "when" to whenAt(at, now, zone))

    /** 数据有多新：刚刚更新、24 分钟前更新。 */
    fun updated(at: Instant, now: Instant): String = if (now - at < 2.minutes) get(W.UPDATED_NOW) else get(W.UPDATED_AGO, "duration" to duration(now - at))

    /** 现在问不到时：上次读到：今天 16:12。 */
    fun lastRead(at: Instant, now: Instant, zone: TimeZone = TimeZone.currentSystemDefault()): String = get(W.UPDATED_LAST, "past" to past(at, now, zone))

    fun weekday(day: LocalDate): String = mid(W.WEEKDAYS).split(' ')[day.dayOfWeek.isoDayNumber % 7]

    /** 1 月 15 日、Jan 15。 */
    fun day(day: LocalDate): String = mid(W.DATE_MONTH_DAY, "month" to mid(W.MONTHS).split(' ')[day.month.number - 1], "day" to day.day)

    /** token 数，往下取整：1.2 万、1,112 万、1.2 亿；12.3K、456K、1.2M。 */
    fun tokens(n: Long): String {
        fun one(unit: Long, mark: String) = "${Format.grouped(n / unit)}.${n % unit / (unit / 10)}$mark"
        fun whole(unit: Long, mark: String) = Format.grouped(n / unit) + mark
        return if (zh) when {
            n < 10_000 -> Format.grouped(n)
            n < 100_000 -> one(10_000, " 万")
            n < 100_000_000 -> whole(10_000, " 万")
            else -> one(100_000_000, " 亿")
        } else when {
            n < 1_000 -> "$n"
            n < 100_000 -> one(1_000, "K")
            n < 1_000_000 -> whole(1_000, "K")
            n < 100_000_000 -> one(1_000_000, "M")
            n < 1_000_000_000 -> whole(1_000_000, "M")
            else -> one(1_000_000_000, "B")
        }
    }

    /** 占多少，到一成为止：四成、half、60%。 */
    fun share(share: Double): String = mid(W.USAGE_TENTHS).split('|')[(share * 10).roundToInt().coerceIn(1, 10) - 1]

    fun percent(left: Double?): String = left?.let { "${Format.percent(it)}%" } ?: get(W.QUOTA_UNKNOWN)

    /** 15:00 到 18:00 */
    fun hours(from: Int, to: Int): String = get(W.USAGE_HOURS, "from" to Format.hour(from), "to" to Format.hour(to))

    // ---- 结论和提醒 ----
    fun headline(overview: Overview, now: Instant, zone: TimeZone = TimeZone.currentSystemDefault()): Headline = headline(Verdict.of(overview, now), now, zone)

    fun headline(v: Verdict, now: Instant, zone: TimeZone = TimeZone.currentSystemDefault()): Headline {
        val name = "name" to v.about?.let(::title).orEmpty()
        val names = "names" to names(v.lost)
        val known = v.window != null && v.left != null
        val facts = arrayOf(name, "quota" to v.window?.let { quotaWord(it, v.about?.provider) }.orEmpty(), "left" to (v.left ?: 0))
        fun say(title: String, detail: String, value: String = "") = Headline(title, value, detail, v.about)
        return when (v.kind) {
            VerdictKind.EMPTY -> say(get(W.HEADLINE_EMPTY_TITLE), get(W.HEADLINE_EMPTY_DETAIL))
            VerdictKind.UNREADABLE -> say(get(W.HEADLINE_UNREADABLE_TITLE, names), get(W.HEADLINE_UNREADABLE_DETAIL))
            VerdictKind.RUNS_OUT -> {
                val (out, back) = v.runsOutAt!! to v.backAt
                val runsOut = "runsOut" to midRunsOut(out, now, zone)
                val detail = if (back == null) get(W.HEADLINE_RUNS_OUT_DETAIL_NO_RESET, runsOut) else get(W.HEADLINE_RUNS_OUT_DETAIL, runsOut, "resets" to midResets(back, now, zone))
                val left = duration(out - now)
                say(get(W.HEADLINE_RUNS_OUT_TITLE, name, "duration" to left), sentences(detail, next(v, W.HEADLINE_SWITCH_BETWEEN)), left)
            }
            VerdictKind.GONE -> {
                val next = next(v, W.HEADLINE_SWITCH_NOW)
                val back = v.backAt ?: return say(get(W.HEADLINE_OUT_TITLE_NO_RESET, name), next.orEmpty())
                val wait = duration(back - now)
                say(get(W.HEADLINE_OUT_TITLE, name, "duration" to wait), sentences(get(W.HEADLINE_OUT_DETAIL, "resets" to midResets(back, now, zone)), next), wait)
            }
            // 平时在用的那个问不到，先说眼下能用哪个
            VerdictKind.INSTEAD -> say(if (known) get(W.HEADLINE_USE_FIRST_TITLE, *facts) else get(W.HEADLINE_USE_FIRST_TITLE_SHORT, name), get(W.HEADLINE_USE_FIRST_DETAIL, names))
            VerdictKind.FULL -> say(get(W.HEADLINE_FULL_TITLE), get(W.HEADLINE_FULL_DETAIL))
            VerdictKind.UNSURE_LOW -> say(get(W.HEADLINE_LOW_TITLE, *facts), get(W.HEADLINE_LOW_DETAIL), "${v.left}%")
            VerdictKind.UNSURE -> say(get(W.HEADLINE_FINE_TITLE), if (v.idle) get(W.HEADLINE_IDLE_DETAIL, *facts) else if (known) get(W.HEADLINE_UNKNOWN_DETAIL, *facts) else get(W.HEADLINE_LOW_DETAIL))
            VerdictKind.ENOUGH -> say(
                if (v.othersShort) get(W.HEADLINE_FINE_TITLE_ONE, name) else get(W.HEADLINE_FINE_TITLE),
                if (v.idle) get(W.HEADLINE_IDLE_DETAIL, *facts) else if (known) get(W.HEADLINE_FINE_DETAIL, *facts) else get(W.HEADLINE_FINE_DETAIL_SHORT),
            )
        }
    }

    private fun next(v: Verdict, switch: Word): String? = if (v.next != null) get(switch, "name" to title(v.next)) else if (v.nothingElse) get(W.HEADLINE_NONE_LEFT) else null

    fun alert(alert: Alert, overview: Overview, now: Instant, zone: TimeZone = TimeZone.currentSystemDefault()): Notice {
        val name = "name" to title(alert.owner)
        val quota = "quota" to quotaWord(alert.window, alert.provider)
        val window = overview.tool(alert.owner)?.windows?.firstOrNull { it.kind == alert.window }
        val resets = alert.resetsAt?.takeIf { it > now }?.let { midResets(it, now, zone) }.orEmpty()
        val other = overview.advice.next?.takeIf { it != alert.owner }?.let { "name" to title(it) }
        return when (alert.level) {
            AlertEngine.BACK -> Notice(get(W.ALERT_BACK_TITLE, name), get(W.ALERT_BACK_TEXT, quota))
            AlertEngine.GONE -> Notice(get(W.ALERT_OUT_TITLE, name), sentences(stated(mid(W.ALERT_USED_UP, quota), resets), other?.let { get(W.ALERT_SWITCH_NOW, it) }))
            else -> {
                // 两次读数之间可能一下跳过好几个点，通知里写真实的剩余，不写档位
                val left = "left" to Format.percent(window?.leftPercent ?: (100.0 - alert.level))
                val pace = window?.forecast?.takeIf { it.outlook == Outlook.RUNS_OUT }?.runsOutAt?.let { mid(W.ALERT_PACE, "runsOut" to midRunsOut(it, now, zone)) }.orEmpty()
                Notice(
                    if (alert.level == AlertEngine.LOW) get(W.ALERT_LOW_TITLE, name, left) else get(W.ALERT_SOON_TITLE, name),
                    sentences(stated(mid(W.ALERT_LEFT, quota, left), pace, resets), other?.let { get(W.ALERT_SWITCH_BETWEEN, it) }),
                )
            }
        }
    }

    /** 提醒里的几个分句：中文用“，”连成一句，英文每个自成一句。 */
    private fun stated(vararg parts: String): String = parts.filter { it.isNotEmpty() }.let { if (zh) it.joinToString("，") + "。" else it.joinToString(" ") { p -> start(p) + "." } }

    // ---- 一个额度窗口 ----
    fun left(percent: Int): String = get(W.QUOTA_LEFT, "left" to percent)

    /** 每周剩 63%，一行里挨着写几个窗口时用。 */
    fun windowsLeft(windows: List<WindowState>, of: Provider? = null): String =
        start(clauses(*windows.map { mid(W.QUOTA_WINDOW_LEFT, "window" to windowWord(it.kind, of), "left" to Format.percent(it.leftPercent ?: 0.0)) }.toTypedArray()))

    /** 剩 410，共 1,000。没有总数时是空的。 */
    fun amount(w: WindowState): String =
        if (w.used == null || w.limit == null) "" else get(W.QUOTA_LEFT_OF, "left" to Format.grouped((w.limit - w.used).roundToLong()), "total" to Format.grouped(w.limit.roundToLong()))

    /** 卡片上的一句：快用完时说几点用完，不然说几点重置。[old] 是上次读到的旧数字，这时不预测。 */
    fun hint(w: WindowState, now: Instant, old: Boolean = false, zone: TimeZone = TimeZone.currentSystemDefault()): String {
        val reset = w.resetsAt?.let { midResets(it, now, zone) }.orEmpty()
        val fate = fate(w, now, old, zone)
        return start(when {
            w.idle -> mid(W.QUOTA_IDLE)
            w.forecast.outlook == Outlook.RUNS_OUT && !old -> fate
            else -> reset.ifEmpty { fate.ifEmpty { amount(w) } }
        })
    }

    /** 详情页上说全：几点用完，几点重置。 */
    fun detail(w: WindowState, now: Instant, old: Boolean = false, zone: TimeZone = TimeZone.currentSystemDefault()): String =
        if (w.idle) get(W.QUOTA_IDLE_LONG) else start(clauses(fate(w, now, old, zone).ifEmpty { amount(w) }, w.resetsAt?.let { midResets(it, now, zone) }.orEmpty()))

    private fun fate(w: WindowState, now: Instant, old: Boolean, zone: TimeZone): String = when {
        old -> ""
        w.forecast.outlook == Outlook.EXHAUSTED -> mid(W.QUOTA_OUT)
        w.forecast.outlook == Outlook.RUNS_OUT -> midRunsOut(w.forecast.runsOutAt!!, now, zone)
        else -> ""
    }

    // ---- 读不到 ----
    /** 这台设备自己读不到时怎么说。 */
    fun troubleHere(trouble: Trouble, account: Account): String = get(when (trouble) {
        Trouble.OTHER_PROVIDER -> W.TROUBLE_HERE_OTHER_PROVIDER
        Trouble.SIGNED_OUT -> W.TROUBLE_HERE_SIGNED_OUT
        Trouble.NOT_INSTALLED -> W.TROUBLE_HERE_NOT_INSTALLED
        Trouble.TOO_OLD -> W.TROUBLE_HERE_TOO_OLD
        Trouble.BAD_KEY -> W.TROUBLE_HERE_BAD_KEY
        Trouble.NO_PLAN -> W.TROUBLE_HERE_NO_PLAN
        Trouble.FAILED -> W.TROUBLE_HERE_FAILED
    }, "name" to title(account), "provider" to name(account.provider))

    /** 别的电脑读不到，在这台设备上看时怎么说。[computer] 是出问题的那台电脑的名字。 */
    fun troubleThere(trouble: Trouble, account: Account, computer: String): String = get(when (trouble) {
        Trouble.OTHER_PROVIDER -> W.TROUBLE_THERE_OTHER_PROVIDER
        Trouble.SIGNED_OUT -> W.TROUBLE_THERE_SIGNED_OUT
        Trouble.NOT_INSTALLED -> W.TROUBLE_THERE_NOT_INSTALLED
        Trouble.TOO_OLD -> W.TROUBLE_THERE_TOO_OLD
        Trouble.BAD_KEY -> W.TROUBLE_THERE_BAD_KEY
        Trouble.NO_PLAN -> W.TROUBLE_THERE_NO_PLAN
        Trouble.FAILED -> W.TROUBLE_THERE_FAILED
    }, "name" to title(account), "provider" to name(account.provider), "computer" to computer)

    fun addressProblem(problem: AddressProblem): String = get(if (problem == AddressProblem.PUBLIC_HTTP) W.SERVER_ADDRESS_PUBLIC else W.SERVER_ADDRESS_INVALID)

    /** 端回了出错的状态码。按状态码说自己的话，不显示返回的文字。 */
    fun serverStatus(status: Int): String = when (status) {
        401, 403 -> get(W.SERVER_ERROR_DISCONNECTED)
        404 -> get(W.SERVER_ERROR_NOT_FOUND)
        else -> get(W.SERVER_ERROR_STATUS, "status" to status)
    }

    // ---- 时间线和图表 ----
    /** 给读屏软件念的一条。 */
    fun lane(lane: Lane, now: Instant, zone: TimeZone = TimeZone.currentSystemDefault()): String {
        val parts = lane.gaps.flatMap { gap ->
            listOfNotNull(gap.from?.let { midRunsOut(it, now, zone) }, gap.to?.let { mid(W.USABLE_AGAIN, "when" to whenAt(it, now, zone)) } ?: mid(W.TIMELINE_NOT_BACK))
        }.ifEmpty { listOf(mid(W.TIMELINE_ALL_FREE)) }
        return get(W.TIMELINE_SPOKEN, "name" to title(lane.owner), "what" to clauses(*parts.toTypedArray()))
    }

    fun tick(tick: Tick): String = if (tick.byDay) day(tick.time.date) else Format.hourMinute(tick.time)

    /** 柱子下面的字，空的就不写。 */
    fun barLabel(bar: UsageBar, range: UsageRange): String = when {
        bar.hour != null -> if (bar.hour % 3 == 0) Format.hour(bar.hour) else ""
        bar.daysAgo == 0 -> get(W.USAGE_TODAY)
        range == UsageRange.WEEK -> weekday(bar.day)
        bar.daysAgo % 5 == 0 -> "${bar.day.month.number}/${bar.day.day}"
        else -> ""
    }

    /** 停在柱子上时的标题。 */
    fun barTitle(bar: UsageBar): String = when {
        bar.hour != null -> hours(bar.hour, bar.hour + 1)
        bar.daysAgo == 0 -> get(W.USAGE_TODAY)
        else -> clauses(day(bar.day), weekday(bar.day))
    }

    companion object {
        private val BY_PLAN = setOf(Provider.MIMO, Provider.FIRECRAWL)

        val ZH = Wording(Language.ZH)
        val EN = Wording(Language.EN)

        fun of(language: Language): Wording = if (language == Language.ZH) ZH else EN
    }
}
