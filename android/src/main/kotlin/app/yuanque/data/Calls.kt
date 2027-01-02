package app.yuanque.data

import app.yuliang.forecast.Alert
import app.yuliang.forecast.AlertEngine
import app.yuliang.forecast.Overview
import app.yuliang.model.Account
import app.yuliang.model.Format
import app.yuliang.model.WindowKind
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** 该说的一件事。怎么说见 [app.yuanque.live.Notices]。 */
sealed interface Call {
    val account: Account

    /** 快用完、只剩 5%、用完了、回来了：各平台共用 shared 里的规则。 */
    data class Near(val alert: Alert) : Call { override val account get() = alert.owner }
    /** 到了用户自己定的那条线。 */
    data class Line(override val account: Account, val window: WindowKind, val resetsAt: Instant?) : Call
    /** 快重置了还剩很多，可以放开用。 */
    data class Spare(override val account: Account, val window: WindowKind, val left: Int, val resetsAt: Instant) : Call
    /** 今天分到的份额用完了。 */
    data class Today(override val account: Account, val portion: Portion) : Call
    /** 余额低了：低于用户定的数 [floor]，或者照现在的花法只够 [lasts]。 */
    data class Money(override val account: Account, val amount: Double, val unit: String, val floor: Double?, val lasts: Duration?) : Call
    /** Key 不能用了。 */
    data class Dead(override val account: Account) : Call
    /** 网页登录快到期了，[at] 是哪天。 */
    data class Renew(override val account: Account, val at: Instant) : Call
    /** 用户自己填的到期日快到了，[day] 是哪天，[auto] 是到了就自动续费。 */
    data class Plan(override val account: Account, val day: LocalDate, val auto: Boolean) : Call
}

/** 圆缺安卓版自己多出来的几种提醒。[told] 记住哪件事说过了，同一件事只说一次。 */
object Calls {
    /** 余额只够这么久就提醒。 */
    val SHORT = 3.days
    /** 快重置了还剩这么多才值得说；几乎没用过的账户不说，多半是不想用。 */
    private val MANY = 30..90

    fun evaluate(s: Snapshot, overview: Overview, near: List<Alert>, told: Map<String, Instant>, now: Instant, zone: TimeZone = TimeZone.currentSystemDefault()): Pair<Map<String, Instant>, List<Call>> {
        val marks = told.toMutableMap()
        val calls = mutableListOf<Call>()
        val hour = now.toLocalDateTime(zone).hour

        /** 没说过才说。同一个窗口的重置时间会抖几分钟。 */
        fun once(key: String, mark: Instant, call: () -> Call?) {
            if (marks[key]?.let { (it - mark).absoluteValue < 10.minutes } == true) return
            marks[key] = mark
            call()?.let { calls += it }
        }

        for (tool in overview.readable) {
            val id = tool.owner.key
            for (w in tool.windows) {
                val left = w.leftPercent ?: continue
                val line = "line $id ${w.kind}"
                if (w.resetsAt == null && left > s.settings.line + 15) marks -= line
                // 只剩 5% 和用完了由共用的规则说，这里不重复；刚说过“快用完”的也算说过了
                if (s.settings.line > 5 && left <= s.settings.line && left > 5) once(line, w.resetsAt ?: Instant.DISTANT_PAST) { if (near.any { it.owner == tool.owner && it.window == w.kind }) null else Call.Line(tool.owner, w.kind, w.resetsAt) }
                val reset = w.resetsAt ?: continue
                val soon = when (w.kind) { WindowKind.WEEK -> 24.hours; WindowKind.MONTH -> 3.days; else -> continue }
                // 这件事不急，白天再说
                if (!w.idle && reset - now <= soon && Format.percent(left) in MANY && hour in 9..20) once("spare $id ${w.kind}", reset) { Call.Spare(tool.owner, w.kind, Format.percent(left), reset) }
            }
            s.portion(tool.owner, now, zone)?.takeIf { it.over }?.let { p -> once("today $id", now.toLocalDateTime(zone).date.atStartOfDayIn(zone)) { Call.Today(tool.owner, p) } }
        }
        for (key in s.settings.keys) {
            val a = key.tracked.account
            val dead = "dead ${a.key}"
            if (!key.dead) marks -= dead else if (dead !in marks) { marks[dead] = now; calls += Call.Dead(a) }
            key.ending(now)?.let { at -> once("renew ${a.key}", at) { Call.Renew(a, at) } }
        }
        val day = now.toLocalDateTime(zone).date
        if (hour >= Renewal.HOUR) for (line in s.ledger.lines) s.settings.renewals[line.account.key]?.let { r ->
            if (r.call(day)?.let { it <= day } == true) once("plan ${line.account.key}", r.next(day).atStartOfDayIn(zone)) { Call.Plan(line.account, r.next(day), r.every != Renewal.Every.ONCE) }
        }
        for (one in overview.balances.groupBy { it.owner }.values.mapNotNull { it.singleOrNull() }) {
            val mark = "money ${one.owner.key}"
            val floor = s.settings.floors[one.owner.key]
            val lasts = s.burn(one.owner, now)?.lasts
            val low = one.amount <= 0 || floor != null && one.amount < floor || lasts != null && lasts < SHORT
            // 充了值、又够用一阵子了，才算这件事过去了
            val fine = one.amount > (floor ?: 0.0) * 1.1 && (lasts == null || lasts > SHORT + 1.days)
            if (low && mark !in marks && now - one.observedAt < 60.minutes) { marks[mark] = now; calls += Call.Money(one.owner, one.amount, one.unit, floor?.takeIf { one.amount < it }, lasts) } else if (fine) marks -= mark
        }
        val known = s.ledger.lines.map { it.account.key }
        return marks.filterKeys { k -> known.any { k.substringAfter(' ').let { rest -> rest == it || rest.startsWith("$it ") } } } to calls
    }

    /** 用户自己关掉的几种不说。 */
    fun wanted(call: Call, settings: Settings): Boolean = call is Call.Plan || call.account.key.let { it !in settings.muted && it !in settings.hidden } && when (call) {
        is Call.Near -> if (call.alert.level == AlertEngine.BACK) settings.back else settings.alerts
        is Call.Line, is Call.Dead, is Call.Renew -> settings.alerts
        is Call.Spare -> settings.spare
        is Call.Today -> settings.today
        is Call.Money -> settings.money
        // 不看账户藏没藏、关没关提醒：不用了的套餐，更该记得去退
        is Call.Plan -> true
    }
}

/** 夜里不打扰的时段，写的是几点。23 点到 8 点这样跨过零点的也行。 */
fun Settings.hushed(now: Instant, zone: TimeZone = TimeZone.currentSystemDefault()): Boolean {
    if (!quiet || quietFrom == quietTo) return false
    val h = now.toLocalDateTime(zone).hour
    return if (quietFrom < quietTo) h in quietFrom until quietTo else h >= quietFrom || h < quietTo
}
