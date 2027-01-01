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

/** 英文。照意思写，不逐字翻。 */
internal object English : Wording() {
    override fun name(provider: Provider) = if (provider == Provider.SILICONFLOW) "SiliconFlow" else super.name(provider)
    override fun shortName(provider: Provider) = if (provider == Provider.SILICONFLOW) "SiliconFlow" else super.shortName(provider)

    override fun window(kind: WindowKind) = when (kind) {
        WindowKind.FIVE_HOUR -> "5-hour"
        WindowKind.WEEK -> "Weekly"
        WindowKind.MONTH -> "Monthly"
        WindowKind.BALANCE -> "Balance"
    }

    override fun quota(kind: WindowKind) = if (kind == WindowKind.BALANCE) "Balance" else window(kind) + " limit"
    private fun within(kind: WindowKind) = quota(kind).replaceFirstChar { it.lowercase() }
    override fun region(region: Region) = if (region == Region.CHINA) "China" else "International"
    override fun nameProblem(problem: NameProblem) = if (problem == NameProblem.TOO_LONG) "Use 12 characters or fewer" else "That name is already in use"

    override fun duration(d: Duration): String {
        val minutes = d.inWholeMinutes.coerceAtLeast(0)
        val days = minutes / (24 * 60)
        return when {
            minutes < 1 -> "under 1 min"
            minutes < 60 -> "$minutes min"
            days < 1 -> if (minutes % 60 == 0L) "${minutes / 60} hr" else "${minutes / 60} hr ${minutes % 60} min"
            else -> if (days == 1L) "1 day" else "$days days"
        }
    }

    override fun clock(at: Instant, now: Instant, zone: TimeZone): String {
        val t = at.toLocalDateTime(zone)
        val days = daysUntil(t, now, zone)
        return when {
            days <= 0 -> Format.hourMinute(t)
            days == 1 -> "tomorrow ${Format.hourMinute(t)}"
            days < 7 -> "${weekday(t.date)} ${Format.hourMinute(t)}"
            else -> day(t.date)
        }
    }

    /** 句子中间用小写开头，单独成行时由 [up] 改成大写。 */
    override fun event(event: Event, at: Instant, now: Instant, zone: TimeZone) = up(mid(event, at, now, zone))

    private fun mid(event: Event, at: Instant, now: Instant, zone: TimeZone): String {
        val t = at.toLocalDateTime(zone)
        val time = when (val days = daysUntil(t, now, zone)) {
            in Int.MIN_VALUE..0 -> "at ${Format.hourMinute(t)}"
            1 -> "tomorrow at ${Format.hourMinute(t)}"
            else -> if (days < 7) "${weekday(t.date)} at ${Format.hourMinute(t)}" else "on ${day(t.date)}"
        }
        return when (event) { Event.RESET -> "resets"; Event.RUN_OUT -> "runs out"; Event.BACK -> "back" } + " " + time
    }

    private fun up(text: String) = text.replaceFirstChar { it.uppercase() }

    override fun past(at: Instant, now: Instant, zone: TimeZone): String {
        val t = at.toLocalDateTime(zone)
        return when (daysUntil(t, now, zone)) { 0 -> "today"; -1 -> "yesterday"; else -> day(t.date) } + " at " + Format.hourMinute(t)
    }

    override fun ago(at: Instant, now: Instant) = if (now - at < 2.minutes) "Updated just now" else "Updated ${duration(now - at)} ago"

    override fun tokens(n: Long): String {
        fun short(unit: Long, mark: String) = if (n < unit * 100) "${n / unit}.${n % unit / (unit / 10)}$mark" else "${n / unit}$mark"
        return when {
            n < 10_000 -> Format.grouped(n)
            n < 1_000_000 -> short(1_000, "K")
            n < 1_000_000_000 -> short(1_000_000, "M")
            else -> short(1_000_000_000, "B")
        }
    }

    override fun weekday(day: LocalDate) = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")[day.dayOfWeek.isoDayNumber - 1]
    override fun day(day: LocalDate) = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")[day.month.number - 1] + " ${day.day}"
    override fun shortDay(day: LocalDate) = day(day)
    override val today = "Today"
    override val unknown = "Unknown"
    override fun left(percent: Int) = "$percent% left"
    override fun list(items: List<String>) = if (items.size < 2) items.joinToString() else items.dropLast(1).joinToString(", ") + " and " + items.last()

    /** 第二段开始改成小写开头：Runs out at 15:20, resets at 15:46。数字和专有名词开头的不受影响。 */
    override fun join(vararg parts: String) = parts.filter { it.isNotEmpty() }.mapIndexed { i, p -> if (i > 0 && p.substringBefore(' ') in LOWERED) p.replaceFirstChar { it.lowercase() } else p }.joinToString(", ")
    private val LOWERED = setOf("Resets", "Runs", "Back")

    override fun amount(used: Double, limit: Double) = "${Format.grouped((limit - used).roundToLong())} of ${Format.grouped(limit.roundToLong())} left"
    override val usedUp = "Used up"
    override val idle = "Starts when you use it" to "Not in use yet. The clock starts when you use it"

    override fun headline(verdict: Verdict, now: Instant, zone: TimeZone): Headline {
        val v = verdict
        val name = v.about?.let(::title).orEmpty()
        val lost = if (v.lost.isEmpty()) "" else "Can't read ${list(v.lost.map(::title))} right now"
        val facts = if (v.window != null && v.left != null) "$name has ${v.left}% of its ${within(v.window)} left. " else ""
        fun say(label: String, detail: String, value: String = "") = Headline(label, value, detail, v.about)
        return when (v.kind) {
            VerdictKind.EMPTY -> say("No usage data yet", "Add a tool to see how long you can keep going.")
            VerdictKind.UNREADABLE -> say(lost, "These are the last numbers we got.")
            VerdictKind.RUNS_OUT, VerdictKind.GONE -> {
                val next = when {
                    v.next != null -> if (v.kind == VerdictKind.GONE) "Use ${title(v.next)} for now." else "Switch to ${title(v.next)} in between."
                    v.nothingElse -> "Your other tools are short too."
                    else -> ""
                }
                fun sentence(vararg parts: String) = (join(*parts) + ". " + next).trim()
                val reset = v.backAt?.let { event(Event.RESET, it, now, zone) }.orEmpty()
                when {
                    v.runsOutAt != null -> say("$name lasts", sentence(event(Event.RUN_OUT, v.runsOutAt, now, zone), reset), duration(v.runsOutAt - now))
                    v.backAt != null -> say("$name is used up, back in", sentence(reset), duration(v.backAt - now))
                    else -> say("$name is used up", next)
                }
            }
            VerdictKind.INSTEAD -> say("Use $name" + if (v.window != null && v.left != null) ", ${v.left}% of its ${within(v.window)} left" else "", "$lost.")
            VerdictKind.FULL -> say("You have your full limits", "Nothing used yet. Once you start, you'll see when it runs out.")
            VerdictKind.UNSURE_LOW -> say("$name is down to", "Keep going a little and you'll see when it runs out.", "${v.left}%")
            VerdictKind.UNSURE -> say("You have enough left", facts + "Keep going a little and you'll see when it runs out.")
            VerdictKind.ENOUGH -> say(if (v.othersShort) "$name has enough left" else "You have enough left", facts + "At this pace it lasts until the reset.")
        }
    }

    override fun alert(alert: Alert, overview: Overview, now: Instant, zone: TimeZone): Notice {
        val name = title(alert.owner)
        val back = alert.resetsAt?.takeIf { it > now }?.let { event(Event.RESET, it, now, zone) }.orEmpty()
        val other = otherThan(alert, overview)?.let(::title)
        val quota = quota(alert.window)
        return when (alert.level) {
            AlertEngine.BACK -> Notice("$name is back", "Your ${within(alert.window)} has reset. You can pick up where you left off.")
            AlertEngine.GONE -> Notice("$name is used up", join("$quota used up", back) + "." + other?.let { " Switch to $it for now." }.orEmpty())
            else -> {
                val left = leftOf(alert, overview)
                val out = outOf(alert, overview)?.let { "runs out ${mid(Event.RUN_OUT, it, now, zone).removePrefix("runs out ")} at this pace" }.orEmpty()
                Notice("$name " + if (alert.isLow) "has only $left% left" else "is running low", join("$quota: $left% left", out, back) + "." + other?.let { " Switch to $it in between." }.orEmpty())
            }
        }
    }

    override fun elsewhere(trouble: Trouble, computer: String?): String {
        val there = computer?.let { "“$it”" } ?: "your computer"
        return when (trouble) {
            Trouble.OTHER_PROVIDER -> "Switch back to the official login on $there"
            Trouble.SIGNED_OUT -> "Sign in again on $there"
            Trouble.NOT_INSTALLED -> "Install it on $there"
            Trouble.TOO_OLD -> "Update it on $there"
            Trouble.BAD_KEY -> "Replace the key on $there"
            Trouble.NO_PLAN -> "This account has no subscription limits"
            Trouble.FAILED -> "Can't read it right now. It will try again"
        }
    }

    override fun addressProblem(problem: AddressProblem) = when (problem) {
        AddressProblem.NOT_AN_ADDRESS -> "The address must start with https://"
        AddressProblem.PUBLIC_HTTP -> "Use https for a public address, or the token is sent in plain text"
    }

    override fun serverStatus(status: Int) = when (status) {
        401, 403 -> "The token is wrong or has been revoked"
        404 -> "There is no Yuanque server at this address"
        else -> "The server answered $status"
    }

    override fun lane(lane: Lane, now: Instant, zone: TimeZone): String = title(lane.owner) + ": " + join(*lane.gaps.flatMap { gap ->
        listOfNotNull(gap.from?.let { mid(Event.RUN_OUT, it, now, zone) }, gap.to?.let { mid(Event.BACK, it, now, zone) } ?: "not back within 6 hours")
    }.toTypedArray()).ifEmpty { "available for the next 6 hours" }

    override fun hours(from: Int, to: Int) = "${Format.hour(from)} to ${Format.hour(to)}"

    override fun share(share: Double) = when (val n = (share * 10).roundToInt()) {
        in 10..Int.MAX_VALUE -> "almost all"
        5 -> "half"
        else -> "${n.coerceAtLeast(1) * 10}%"
    }
}
