package app.yuanque.view

import app.yuanque.R
import app.yuanque.data.End
import app.yuanque.data.Fault
import app.yuanque.data.Burn
import app.yuanque.data.Portal
import app.yuanque.data.Snapshot
import app.yuanque.data.Tier
import app.yuanque.data.accountOf
import app.yuanque.data.Store
import app.yuanque.data.key
import app.yuanque.ui.Bar
import app.yuanque.ui.TrendLine
import app.yuanque.words.A
import app.yuanque.words.down
import app.yuanque.words.tight
import app.yuanque.words.up
import app.yuliang.words.Language
import app.yuliang.words.W
import app.yuliang.words.Word
import app.yuliang.words.Wording
import app.yuliang.forecast.Outlook
import app.yuliang.forecast.Overview
import app.yuliang.forecast.StretchKind
import app.yuliang.forecast.Timeline
import app.yuliang.forecast.ToolState
import app.yuliang.forecast.Trend
import app.yuliang.forecast.UsageRange
import app.yuliang.forecast.UsageReport
import app.yuliang.forecast.Verdict
import app.yuliang.forecast.VerdictKind
import app.yuliang.forecast.WindowState
import app.yuliang.model.Account
import app.yuliang.model.Format
import app.yuliang.model.Line
import app.yuliang.model.Provider
import app.yuliang.model.Reading
import app.yuliang.model.Trouble
import app.yuliang.model.WindowKind
import app.yuliang.parse.Region
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime
import kotlin.math.roundToInt
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

fun glyphOf(provider: Provider): Int = when (provider) {
    Provider.CLAUDE_CODE -> R.drawable.g_prompt
    Provider.CODEX -> R.drawable.g_code
    Provider.GROK -> R.drawable.g_bolt
    Provider.COPILOT -> R.drawable.g_branch
    Provider.KIRO -> R.drawable.g_spec
    Provider.MINIMAX -> R.drawable.g_layers
    Provider.GLM -> R.drawable.g_nodes
    Provider.KIMI_CODE -> R.drawable.g_moon
    Provider.MIMO -> R.drawable.g_wave
    Provider.MOONSHOT -> R.drawable.g_chat
    Provider.SILICONFLOW -> R.drawable.g_chip
    Provider.OPENROUTER -> R.drawable.g_route
    Provider.DEEPSEEK -> R.drawable.g_coin
}

/** 把数据变成界面上的话和图形。算法都在 shared 里，这里只管怎么摆、怎么说。 */
class Maker(private val say: Wording, private val zone: TimeZone = TimeZone.currentSystemDefault()) {
    private val zh = say.language == Language.ZH
    private val comma = if (zh) "，" else ", "

    /** 概览里藏起来的账户不参与结论，也不进时间线。 */
    private fun Snapshot.seen(now: Instant): Overview = overview(now).let { all ->
        if (settings.hidden.isEmpty()) all
        else Overview.from(ledger.readings.filter { it.owner.key !in settings.hidden }, now, ledger.order) { a -> ledger.line(a)?.let { lost(it, now) } ?: false }
    }

    fun board(s: Snapshot, now: Instant): Board {
        val all = s.overview(now)
        val seen = s.seen(now)
        val views = s.ledger.lines.map { it to account(s, it, all, now) }.sortedBy { (line, v) ->
            if (!line.account.provider.metered) 3 else if (v.quotas.isEmpty()) 2 else if (v.faded) 1 else 0
        }.map { it.second }
        val (hidden, shown) = views.partition { it.id in s.settings.hidden }
        val line = Timeline.of(seen, now, zone)
        // 手机屏幕窄，账户多时先画会断的那几条
        val picked = if (line.lanes.size <= LANES) line.lanes else line.lanes.filter { it.gaps.isNotEmpty() }.let { busy -> busy + line.lanes.filter { it !in busy }.take((LANES - busy.size).coerceAtLeast(0)) }.sortedBy { line.lanes.indexOf(it) }
        return Board(
            head = head(s, seen, shown, now).let { it.copy(first = it.first.tight(), second = it.second?.tight(), detail = it.detail.tight(), brief = it.brief.tight(), rough = it.rough.tight()) },
            lanes = picked.map { lane(it, now) },
            ticks = line.ticks.map { Mark(it.at.toFloat(), say.tick(it)) },
            more = (line.lanes.size - picked.size).takeIf { it > 0 }?.let { say.count(A.LANES_MORE, it) },
            accounts = shown, hidden = hidden, notice = notice(s, seen, shown, now), sample = s.sample,
        )
    }

    // ---- 结论 ----

    private fun head(s: Snapshot, seen: Overview, shown: List<AccountView>, now: Instant): Head {
        // 额度全都靠没动静的电脑，说的就是电脑，不是哪个工具
        val quiet = seen.tools.map { s.quiet(it.owner, now) }
        if (seen.tools.isNotEmpty() && seen.readable.isEmpty() && quiet.all { it != null }) {
            val computer = quiet.maxBy { s.aliveAt(it!!) ?: Instant.DISTANT_PAST }!!
            val at = s.aliveAt(computer) ?: seen.tools.maxOf { it.observedAt }
            return Head(computer, say[A.QUIET_SECOND, "duration" to say.duration(now - at)], say[A.QUIET_DETAIL, "past" to say.past(at, now, zone)])
        }
        val verdict = Verdict.of(seen, now)
        val h = say.headline(verdict, now, zone)
        // 刚连上还没拿到数据，或者只加了查余额的 Key
        if (seen.tools.isEmpty()) return onlyMoney(s, shown, now) ?: Head(h.title, null, h.detail)
        val about = verdict.about
        val (first, second) = split(h.title, about?.let(say::title))
        fun rough(word: Word, at: Instant) = say[word, "name" to say.title(about!!), "duration" to about(at - now)].replace(" 约 ", "约 ")
        return Head(first, second, h.detail, about?.key, rough = when {
            verdict.kind == VerdictKind.RUNS_OUT -> rough(W.HEADLINE_RUNS_OUT_TITLE, verdict.runsOutAt!!)
            verdict.kind == VerdictKind.GONE && verdict.backAt != null -> rough(W.HEADLINE_OUT_TITLE, verdict.backAt!!)
            else -> h.title
        })
    }

    private fun onlyMoney(s: Snapshot, shown: List<AccountView>, now: Instant): Head? {
        val money = shown.filter { it.money != null }
        if (money.isEmpty()) return if (s.settings.ends.any { it.okAt == null && it.fault == null }) Head(say[A.FIRST_SYNC_TITLE], null, say[A.FIRST_SYNC_DETAIL]) else null
        // 先说最快花完的那个，都算不出来就说排在最前的
        val one = money.filter { it.moneyFate != null }.minByOrNull { lasting(s, it.id, now) ?: Duration.INFINITE } ?: money.first()
        val second = if (one.moneyFate != null) say[A.MONEY_LASTS, "duration" to one.moneyFate] else say[A.MONEY_NOW, "amount" to one.money!!]
        return Head(one.title, second, one.moneyStory, one.id)
    }

    /** 标题分两行：有逗号就从逗号断，没有就把账户名单放一行。 */
    private fun split(title: String, name: String?): Pair<String, String?> {
        val comma = title.indexOfAny(charArrayOf('，', ','))
        if (comma in 1 until title.lastIndex) return title.substring(0, comma) to title.substring(comma + 1).trim().up()
        if (name != null && title.startsWith(name) && title.length > name.length) return name to title.substring(name.length).trimStart(' ', ':').up()
        return title to null
    }

    private fun notice(s: Snapshot, seen: Overview, shown: List<AccountView>, now: Instant): Notice? {
        if (s.sample) return null
        val quiet = s.ledger.lines.filter { it.account.key !in s.settings.hidden }.mapNotNull { s.quiet(it.account, now) }.distinct()
        if (quiet.isNotEmpty()) {
            if (s.offline) return Notice(say[A.OFFLINE_TITLE], say[A.OFFLINE_NOTE])
            val computer = quiet.maxBy { s.aliveAt(it) ?: Instant.DISTANT_PAST }
            val near = s.settings.ends.firstOrNull { it.name == computer && !it.server }
            if (near != null) serious(near)?.let { return Notice(it, say[A.END_STAYS]) }
            val all = seen.readable.isEmpty()
            val title = if (all) say[A.QUIET_TITLE] else say[A.QUIET_ONE_TITLE, "computer" to computer, "duration" to say.duration(now - (s.aliveAt(computer) ?: now))]
            val own = s.ledger.lines.map { it.account }.filter { a -> shown.any { it.id == a.key && it.keyed && !it.faded } }
            return Notice(title, if (near != null) say[A.QUIET_WIFI] else if (own.isEmpty() || !all) say[A.QUIET_NOTE] else say[if (own.size == 1) A.QUIET_NOTE_KEY else A.QUIET_NOTE_KEYS, "names" to say.names(own)].tight())
        }
        // 偶尔一次没读到、数字还新的，只在账户里说；Key 真的不能用了，等也没用，马上说
        shown.firstOrNull { it.trouble != null && (it.dead || it.faded || it.main == null && it.money == null) }?.trouble?.let { return it }
        return s.settings.ends.firstNotNullOfOrNull(::serious)?.let { Notice(it, say[A.END_STAYS]) }
    }

    // ---- 账户 ----

    private fun account(s: Snapshot, line: Line, all: Overview, now: Instant): AccountView {
        val a = line.account
        val tool = all.tool(a)
        val money = all.balances.filter { it.owner == a }
        val faded = s.lost(line, now)
        val seenAt = tool?.observedAt ?: money.maxOfOrNull { it.observedAt }
        val quotas = tool?.let { quotas(s, it, all, faded, now) }.orEmpty()
        val feeds = s.feeds[a].orEmpty()
        val origin = if (s.sample) say[A.WIDGET_SAMPLE] else feeds.maxByOrNull { it.readAt ?: Instant.DISTANT_PAST }?.computer
        val ago = seenAt?.let { say.updated(it, now).down() } ?: say[A.NO_NUMBER].down()
        val trouble = line.trouble?.let { trouble(it, line, a, seenAt, now) }
        val purse = if (faded) null else burn(s, a, now)
        val empty = money.isNotEmpty() && money.all { it.amount <= 0 }
        return AccountView(
            id = a.key, name = say.name(a.provider), label = a.name, short = say.shortTitle(a), glyph = glyphOf(a.provider),
            plan = line.plan, quotas = quotas,
            money = money.takeIf { it.isNotEmpty() }?.let { some -> some.joinToString(comma) { Format.money(it.amount, it.unit) } },
            moneyFate = purse?.lasts?.let(::long),
            moneyStory = when {
                money.isEmpty() || faded -> ""
                empty -> say[A.MONEY_OUT]
                purse == null -> say[A.MONEY_SOON]
                purse.lasts == null -> say[A.MONEY_IDLE]
                else -> say[A.MONEY_STORY, "duration" to long(purse.lasts)]
            },
            moneyMood = if (empty) Mood.OUT else if (purse?.lasts?.let { it < 3.days } == true) Mood.LOW else Mood.OK,
            note = when {
                seenAt == null -> trouble?.title ?: if (a.provider == Provider.OPENROUTER) say[A.NO_CAP] else say[A.NO_NUMBER]
                faded || now - seenAt > Reading.STALE_AFTER -> say.lastRead(seenAt, now, zone)
                tool != null -> note(tool)
                else -> say.quota(WindowKind.BALANCE)
            },
            faded = faded,
            from = if (origin == null) say[A.FROM_PHONE, "ago" to ago] else say[A.FROM_COMPUTER, "computer" to origin, "ago" to ago],
            origin = origin ?: say[A.FROM_PHONE_SHORT],
            trouble = trouble, keyed = s.keyed(a) != null, dead = s.keyed(a)?.dead == true,
        )
    }

    /** 只有一种币的余额才算得出花得多快；几种币混着用的说不准先扣哪个。 */
    private fun burn(s: Snapshot, a: Account, now: Instant): Burn? =
        s.ledger.readings(a, WindowKind.BALANCE).groupBy { it.unit }.values.singleOrNull()?.let { Burn.of(it, now) }

    private fun lasting(s: Snapshot, id: String, now: Instant): Duration? = accountOf(id)?.let { burn(s, it, now)?.lasts }

    /** 余额能用多久只说个大概：几个钟头、几天，两个月以上就不细算了。 */
    private fun long(d: Duration): String = when {
        d >= 60.days -> say[A.MONEY_LONG]
        d >= 1.days -> say.mid(A.ABOUT_DURATION, "duration" to say.duration((d / 1.days).roundToInt().days))
        else -> about(d)
    }

    private fun trouble(trouble: Trouble, line: Line, a: Account, seenAt: Instant?, now: Instant): Notice {
        // 手机自己查的没有电脑名
        val title = line.troubleAt?.let { say.troubleThere(trouble, a, it) }
            // 以前查得到、现在说不对，就是不能用了
            ?: (if (trouble == Trouble.BAD_KEY && seenAt != null) say[if (a.provider == Provider.COPILOT) A.DEAD_TOKEN else A.DEAD_KEY, "name" to say.title(a)] else say.troubleHere(trouble, a).tight())
        return Notice(title, if (trouble == Trouble.OTHER_PROVIDER) say[W.TROUBLE_SWITCHED_DETAIL] else if (trouble == Trouble.BAD_KEY && line.troubleAt == null) say[A.DEAD_NOTE] else seenAt?.let { say[W.TROUBLE_STALE_THERE, "past" to say.past(it, now, zone)] }.orEmpty())
    }

    /** 名字下面那行，补充右边大数字没说的。 */
    private fun note(tool: ToolState): String {
        val main = tool.tightest ?: return ""
        val rest = tool.windows.filter { it !== main && it.leftPercent != null }
        return when {
            rest.isNotEmpty() -> rest.first().let { say.windowsLeft(listOf(it), tool.owner.provider) }
            main.used != null && main.limit != null -> say.amount(main)
            else -> say.quota(main.kind, tool.owner.provider)
        }
    }

    private fun quotas(s: Snapshot, tool: ToolState, all: Overview, faded: Boolean, now: Instant): List<QuotaView> {
        val main = tool.tightest
        return tool.windows.sortedBy { it !== main }.map { quota(s, tool, it, all, faded, now) }
    }

    private fun quota(s: Snapshot, tool: ToolState, state: WindowState, all: Overview, faded: Boolean, now: Instant): QuotaView {
        val last = s.ledger.readings(tool.owner, state.kind).lastOrNull()
        // 问不到的账户过了重置时间，也不知道后来用没用，写上次的数字，不当成满的
        val past = faded && last?.resetsAt?.let { it <= now } == true
        val left = (if (past) last?.usedShare?.let { 100 - it } else state.leftPercent)?.let(Format::percent)
        val out = !faded && (state.forecast.outlook == Outlook.EXHAUSTED || left == 0)
        val low = !faded && !out && (state.forecast.outlook == Outlook.RUNS_OUT || (left != null && left <= 5))
        val resets = if (past) say[A.WAS_LEFT] else state.resetsAt?.let { say.resets(it, now, zone) }.orEmpty()
        val title = say.quota(state.kind, tool.owner.provider)
        val (lead, hero, tail) = hero(tool, state, all, faded, left, resets, now)
        return QuotaView(
            title = title, left = left, percent = left?.let { "$it%" } ?: say[W.QUOTA_UNKNOWN],
            mood = if (out) Mood.OUT else if (low) Mood.LOW else Mood.OK,
            fate = if (past) resets else say.hint(state, now, faded, zone),
            story = if (past) resets else say.detail(state, now, faded, zone),
            resets = resets, hero = hero, lead = lead, tail = tail,
        )
    }

    /** 小组件的三行字。后台一刻钟才更新一次，所以大字写个约数，准的时刻写在下面。 */
    private fun hero(tool: ToolState, q: WindowState, all: Overview, faded: Boolean, left: Int?, resets: String, now: Instant): Triple<String, String, String> {
        val title = say.quota(q.kind, tool.owner.provider)
        val percent = left?.let { "$it%" } ?: say[W.QUOTA_UNKNOWN]
        val next = all.advice.takeIf { it.current == tool.owner }?.next?.let(say::shortTitle)
        val f = q.forecast
        return when {
            faded -> Triple(title, percent, say.lastRead(tool.observedAt, now, zone))
            f.outlook == Outlook.EXHAUSTED || left == 0 -> Triple(
                say[A.LEAD_BACK], q.resetsAt?.let { about(it - now).up() } ?: percent,
                if (next != null && resets.isNotEmpty()) say[A.TAIL_USE, "back" to resets, "next" to next].tight() else resets.ifEmpty { title },
            )
            f.outlook == Outlook.RUNS_OUT -> say.runsOut(f.runsOutAt!!, now, zone).let { out ->
                Triple(say[A.LEAD_LASTS], about(f.runsOutAt!! - now).up(), if (next != null) say[A.TAIL_SWITCH, "out" to out, "next" to next].tight() else out)
            }
            q.idle -> Triple(say[A.LEAD_FULL], percent, title)
            f.outlook == Outlook.LASTS && q.resetsAt != null -> Triple(say[A.LEAD_FINE], moment(q.resetsAt!!, now), say[A.LIVE_LEFT, "quota" to title, "left" to (left ?: 0)])
            else -> Triple(title, percent, resets)
        }
    }

    /** 单独放大写的时刻：今天的只写几点，英文里不带 at。 */
    private fun moment(at: Instant, now: Instant): String {
        val t = at.toLocalDateTime(zone)
        return if (t.date == now.toLocalDateTime(zone).date) Format.hourMinute(t) else say.whenAt(at, now, zone).up()
    }

    private fun about(d: Duration): String {
        val m = d.inWholeMinutes.coerceAtLeast(0)
        val round = when {
            m < 10 -> m
            m < 60 -> (m / 5.0).roundToInt() * 5L
            m < 24 * 60 -> (m / 60.0).roundToInt() * 60L
            else -> m
        }
        return if (round == m) say.duration(d) else say.mid(A.ABOUT_DURATION, "duration" to say.duration(round.minutes))
    }

    private fun lane(lane: app.yuliang.forecast.Lane, now: Instant) = Lane(
        say.shortTitle(lane.owner).takeIf { lane.owner.name != null } ?: say.name(lane.owner.provider),
        lane.stretches.map { s ->
            Stretch(s.from.toFloat(), s.to.toFloat(), when (s.kind) { StretchKind.FREE -> Stretch.Kind.FREE; StretchKind.TIGHT -> Stretch.Kind.TIGHT; StretchKind.GONE -> Stretch.Kind.GONE })
        },
        say.lane(lane, now, zone),
    )

    // ---- 账户页 ----

    fun detail(s: Snapshot, id: String, now: Instant): AccountDetail = shape(s, id, now).copy(host = accountOf(id)?.let(s::keyed)?.let { Portal.host(it.tracked.provider, it.region) })

    private fun shape(s: Snapshot, id: String, now: Instant): AccountDetail {
        val all = s.overview(now)
        val line = s.ledger.lines.firstOrNull { it.account.key == id } ?: return AccountDetail()
        val tool = all.tool(line.account)
        if (!line.account.provider.metered) return purse(s, line.account, now)
        val kind = if (tool == null) null else if (tool.windows.any { it.kind == WindowKind.FIVE_HOUR }) WindowKind.FIVE_HOUR else tool.tightest?.kind
        val short = kind == WindowKind.FIVE_HOUR
        val from = now - if (short) 12.hours else 7.days
        val points = if (kind == null) emptyList() else Trend.of(s.ledger.readings(line.account, kind), from, now)
        val title = if (kind == null) "" else say[if (short) W.TREND_LAST12 else W.TREND_LAST7, "quota" to say.quota(kind, line.account.provider)]
        return AccountDetail(
            trendTitle = title,
            trend = if (points.size > 2) TrendLine(say.title(line.account), points.map { it.x.toFloat() to it.left.toFloat() }, 0) else null,
            marks = Trend.ticks(from, now, zone).map { Mark(it.at.toFloat(), say.tick(it)) },
            spoken = if (points.isEmpty()) "" else say[W.TREND_SAID, "title" to title, "from" to Format.percent(points.first().left), "to" to Format.percent(points.last().left)],
            alerts = id !in s.settings.muted, shown = id !in s.settings.hidden, alertsAllowed = s.settings.alerts,
            watch = watchable(s, line, tool, now),
        )
    }

    /** 查余额的账户：余额最近 7 天怎么变的，花了多少。 */
    private fun purse(s: Snapshot, a: Account, now: Instant): AccountDetail {
        val id = a.key
        val from = now - 7.days
        val same = s.ledger.readings(a, WindowKind.BALANCE).groupBy { it.unit }.entries.singleOrNull()
        val readings = same?.value.orEmpty().filter { it.balance != null && it.observedAt <= now }.sortedBy { it.observedAt }
        val recent = listOfNotNull(readings.lastOrNull { it.observedAt < from }?.copy(observedAt = from)) + readings.filter { it.observedAt >= from }
        val top = recent.maxOfOrNull { it.balance!! } ?: 0.0
        val burn = burn(s, a, now)
        val title = say[W.TREND_LAST7, "quota" to say.quota(WindowKind.BALANCE)]
        fun money(r: Reading) = Format.money(r.balance!!, r.unit ?: "USD")
        return AccountDetail(
            trendTitle = title,
            trend = if (burn == null || top <= 0 || recent.size < 3) null
            else TrendLine(say.title(a), recent.map { ((it.observedAt - from) / 7.days).toFloat() to (it.balance!! / top * 100).toFloat().coerceAtLeast(0f) } + (1f to (recent.last().balance!! / top * 100).toFloat().coerceAtLeast(0f)), 0),
            marks = Trend.ticks(from, now, zone).map { Mark(it.at.toFloat(), say.tick(it)) },
            spoken = if (recent.isEmpty()) "" else say[A.MONEY_TREND, "title" to title, "from" to money(recent.first()), "to" to money(recent.last())],
            shown = id !in s.settings.hidden, alertsAllowed = s.settings.alerts,
            spent = burn?.let { Format.money(it.spent, same?.key ?: "USD") },
        )
    }

    /** 能盯的：最先卡住你的那个额度会用完或者已经用完，而且半天以内重置。 */
    private fun watchable(s: Snapshot, line: Line, tool: ToolState?, now: Instant): Watch? {
        val on = s.settings.watching?.account == line.account.key
        val q = tool?.tightest ?: return null
        val reset = q.resetsAt ?: return null
        if (!on && (s.sample || s.lost(line, now) || reset - now > 12.hours || (q.forecast.outlook != Outlook.RUNS_OUT && q.forecast.outlook != Outlook.EXHAUSTED))) return null
        return Watch(on, say[if (android.os.Build.VERSION.SDK_INT >= 36) A.WATCH_NOTE else A.WATCH_NOTE_OLD, "reset" to say.whenAt(reset, now, zone)])
    }

    // ---- 用量 ----

    fun usage(s: Snapshot, range: Range, now: Instant): UsageView {
        val which = when (range) { Range.TODAY -> UsageRange.TODAY; Range.WEEK -> UsageRange.WEEK; Range.MONTH -> UsageRange.MONTH }
        val report = UsageReport.of(s.ledger.usage, which, now, zone, s.ledger.order)
        val known = s.ledger.usage.isNotEmpty()
        val top = nice(report.bars.maxOfOrNull { it.total } ?: 0)
        val from = now - 12.hours
        val lines = s.ledger.lines.filter { it.account.key !in s.settings.hidden }.mapNotNull { line ->
            val points = Trend.of(s.ledger.readings(line.account, WindowKind.FIVE_HOUR), from, now)
            if (points.size < 3) null else line.account to points
        }.take(4)
        fun color(a: Account) = report.accounts.indexOf(a).let { if (it >= 0) it else report.accounts.size + lines.map { l -> l.first }.filter { l -> l !in report.accounts }.indexOf(a) }
        val quota = say.quota(WindowKind.FIVE_HOUR)
        val day = now.toLocalDateTime(zone).date
        val first = day.minus(which.days - 1, DateTimeUnit.DAY)
        val purses = s.ledger.lines.filter { !it.account.provider.metered && it.account.key !in s.settings.hidden && s.keyed(it.account) != null }.flatMap { line ->
            s.ledger.readings(line.account, WindowKind.BALANCE).map { it.unit }.distinct().map { unit -> say.title(line.account) to Format.money(s.spent(line.account, unit).filterKeys { it in first..day }.values.sum(), unit ?: "USD") }
        }
        val began = s.ledger.readings.filter { !it.provider.metered }.minOfOrNull { it.observedAt }
        return UsageView(
            range = range,
            spent = purses,
            spentNote = began?.takeIf { it.toLocalDateTime(zone).date > first }?.let { sinceWhen(it, now) },
            metered = s.ledger.lines.any { it.account.provider.metered },
            total = if (known) say[W.USAGE_TOKENS, "n" to say.tokens(report.total)] else null,
            totalTitle = if (!known) say[if (s.settings.ends.isEmpty()) A.USAGE_EMPTY else A.USAGE_UNKNOWN] else say[when (range) { Range.TODAY -> W.USAGE_TODAY; Range.WEEK -> W.USAGE_WEEK_TOTAL; Range.MONTH -> W.USAGE_MONTH_TOTAL }],
            totalNote = when {
                !known -> say[if (s.settings.ends.isEmpty()) A.USAGE_EMPTY_NOTE else A.USAGE_UNKNOWN_NOTE]
                report.total == 0L -> say[if (range == Range.TODAY) W.USAGE_NONE_TODAY else W.USAGE_NONE]
                range == Range.TODAY -> say[W.USAGE_SO_FAR]
                else -> say[W.USAGE_AVERAGE, "tokens" to say.tokens(report.dailyAverage)]
            },
            bars = if (!known || report.total == 0L) emptyList() else report.bars.map { Bar(say.barLabel(it, which), it.parts, if (range == Range.TODAY) false else it.daysAgo == 0) },
            top = top, topText = say.tokens(top), names = report.accounts.map(say::title),
            barsSpoken = report.bars.filter { it.total > 0 }.joinToString(if (zh) "。" else ". ") { say[A.USAGE_BAR_SPOKEN, "when" to say.barTitle(it), "tokens" to say.tokens(it.total)] },
            trendTitle = say[W.TREND_LAST12, "quota" to quota],
            trends = lines.map { (a, points) -> TrendLine(say.title(a), points.map { it.x.toFloat() to it.left.toFloat() }, color(a)) },
            marks = Trend.ticks(from, now, zone).map { Mark(it.at.toFloat(), say.tick(it)) },
            trendSpoken = lines.joinToString { (a, points) -> say[W.TREND_SAID, "title" to say.title(a), "from" to Format.percent(points.first().left), "to" to Format.percent(points.last().left)] },
            ranOut = "", ranOutNote = null,
            busiest = report.busiest?.let { say.hours(it.from, it.to) },
            busiestNote = report.busiest?.let { say[if (range == Range.TODAY) W.USAGE_BUSIEST_TODAY else W.USAGE_BUSIEST_SHARE, "share" to say.share(it.share)] },
        ).let { ranOut(s, it, which, now) }
    }

    private fun ranOut(s: Snapshot, view: UsageView, range: UsageRange, now: Instant): UsageView {
        val from = now.toLocalDateTime(zone).date.minus(range.days - 1, DateTimeUnit.DAY).atStartOfDayIn(zone)
        val times = s.ledger.ranOut.filter { it.at >= from && it.owner.key !in s.settings.hidden }
        // 装上之前的不知道，要说清从哪天数起
        val since = (s.ledger.readings.map { it.observedAt } + s.ledger.ranOut.map { it.at }).minOrNull() ?: now
        val who = times.groupBy { it.owner }.entries.sortedByDescending { it.value.size }
        return view.copy(
            ranOut = say.count(W.USAGE_TIMES, times.size),
            ranOutNote = when {
                times.isEmpty() && since > from + 1.days -> sinceWhen(since, now)
                times.isEmpty() -> say[W.USAGE_NEVER_OUT]
                times.map { it.owner to it.window }.distinct().size == 1 -> say[W.USAGE_ALL_ONE, "name" to say.title(times[0].owner), "quota" to say.quota(times[0].window, times[0].provider).down()].tight()
                else -> who.joinToString(comma) { (a, some) -> say[W.USAGE_EACH, "name" to say.title(a), "times" to say.count(W.USAGE_TIMES, some.size)] }
            },
        )
    }

    private fun sinceWhen(since: Instant, now: Instant): String {
        val day = since.toLocalDateTime(zone).date
        return when (now.toLocalDateTime(zone).date.toEpochDays() - day.toEpochDays()) {
            0L -> say[W.USAGE_SINCE_TODAY]
            1L -> say[W.USAGE_SINCE_YESTERDAY]
            else -> say[W.USAGE_SINCE_DATE, "date" to say.day(day)]
        }
    }

    /** 刻度顶上的整数：比最高的柱子大一点的 1、1.2、1.6、2、2.4、3、4、5、6、8。 */
    private fun nice(n: Long): Long {
        var unit = 1L
        while (unit * 10 <= n) unit *= 10
        return listOf(10, 12, 16, 20, 24, 30, 40, 50, 60, 80, 100).map { it * unit / 10 }.firstOrNull { it >= n && it > 0 } ?: 1
    }

    // ---- 添加账户 ----

    fun services(s: Snapshot): List<Service> = Store.KEYED.map { p ->
        val added = s.settings.keys.count { it.tracked.provider == p }
        val what = if (p == Provider.MIMO) say.quota(WindowKind.MONTH, p) else say[when (p) { Provider.COPILOT -> A.SERVICE_MONTH; Provider.MINIMAX, Provider.GLM -> A.SERVICE_PLAN; Provider.KIMI_CODE -> A.SERVICE_MEMBER; Provider.MOONSHOT -> A.SERVICE_API_BALANCE; Provider.SILICONFLOW -> A.SERVICE_GLOBAL; else -> A.SERVICE_BALANCE }]
        val copilot = p == Provider.COPILOT
        val regions = Store.regions(p)
        Service(
            p.name, say.name(p), if (added > 0) say[A.SERVICE_ADDED, "what" to what, "n" to added] else what, glyphOf(p), added,
            step = if (copilot) say[A.KEY_STEP_COPILOT] else say[if (p == Provider.MINIMAX || p == Provider.MIMO) A.KEY_STEP_PLAN else A.KEY_STEP, "name" to say.name(p)].tight(),
            stepNote = say[when (p) { Provider.COPILOT -> A.KEY_STEP_COPILOT_NOTE; Provider.MINIMAX, Provider.MIMO -> A.KEY_STEP_PLAN_NOTE; else -> A.KEY_STEP_NOTE }],
            help = when (p) { Provider.COPILOT -> say[A.KEY_COPILOT_OWN]; Provider.MINIMAX -> say[W.ACCOUNT_KEY_MINIMAX]; Provider.GLM -> say[A.KEY_GLM]; Provider.KIMI_CODE -> say[A.KEY_KIMI_CODE]; Provider.MIMO -> say[A.KEY_MIMO]; Provider.MOONSHOT -> say[W.ACCOUNT_KEY_MOONSHOT]; Provider.OPENROUTER -> say[A.KEY_OPENROUTER]; Provider.SILICONFLOW -> say[A.KEY_SILICONFLOW]; else -> null },
            choices = if (copilot) Tier.entries.map { it.label } else if (regions.size > 1) regions.map(say::region) else emptyList(),
            choiceTitle = if (copilot) say[A.KEY_TIER] else if (regions.size > 1) say[W.ACCOUNT_KEY_REGION] else "",
            pages = regions.mapNotNull { Portal.page(p, it) },
            site = if (copilot) "GitHub" else say.name(p),
            secret = if (copilot) say[A.KEY_TOKEN] else "Key", paste = if (copilot) say[A.KEY_TOKEN_PASTE] else say[W.ACCOUNT_KEY_PASTE],
            hosts = regions.map { Portal.host(p, it) }, caution = if (p in Store.UNPUBLISHED) say[A.KEY_UNPUBLISHED] else null,
        )
    }

    /** 换 Key 时，原来选的是第几个。 */
    fun choice(s: Snapshot, id: String): Int = accountOf(id)?.let(s::keyed)?.let { k -> (k.tier?.ordinal ?: Store.regions(k.tracked.provider).indexOf(k.region)).coerceAtLeast(0) } ?: 0

    /** Claude Code 和 Codex：手机不能直接查，去官方用量页看。 */
    fun official(): List<Official> = Store.OFFICIAL.map { (p, page) -> Official(p.name, say.name(p), glyphOf(p), say[if (p == Provider.CODEX) A.OFFICIAL_CODEX else A.OFFICIAL_CLAUDE], page) }

    // ---- 设置 ----

    fun settings(s: Snapshot, now: Instant, version: String, blocked: Boolean, napping: Boolean = false) = SettingsView(
        alerts = s.settings.alerts, back = s.settings.back, look = s.settings.look, wallpaper = s.settings.wallpaper, face = s.settings.face,
        version = version, blocked = blocked, napping = napping && s.working,
        endpoints = s.settings.ends.map { e ->
            val what = if (e.server) say[A.END_YOURS] else system(e.os)
            EndpointView(
                e.id, e.name, e.okAt?.let { say[A.END_NOTE, "what" to what, "ago" to say.updated(it, now).down()] } ?: say[A.END_NEVER], e.server, e.host, fault(e),
                if (e.server) e.devices.map { d -> d.name to (d.seenAt?.let { say.updated(it, now) } ?: "") } else emptyList(),
                when (e.fault) { Fault.REVOKED, Fault.EXPIRED, Fault.VAULT -> EndpointView.Fix.RESCAN; Fault.LOCAL_NETWORK -> EndpointView.Fix.ALLOW; else -> EndpointView.Fix.RETRY },
            )
        },
    )

    /** 该不该在概览里问一句要不要允许后台刷新：手机自己有东西要查，系统还没允许，也没问过。 */
    fun nap(s: Snapshot, napping: Boolean): Boolean = napping && s.working && !s.sample && !s.settings.askedBackground

    private fun system(os: String) = when (os) { "windows" -> "Windows"; "mac" -> "Mac"; "linux" -> "Linux"; else -> os }

    /** 要用户动手才好的问题。一时连不上不算，等没动静久了再说。 */
    private fun serious(e: End): String? = if (e.fault == Fault.UNREACHABLE || e.fault == Fault.OTHER) null else fault(e)

    private fun fault(e: End): String? = e.fault?.let { fault(it, e.name, e.server) }

    fun fault(fault: Fault, name: String, server: Boolean = false): String = when (fault) {
        Fault.UNREACHABLE -> if (server) say[A.KEY_OFFLINE, "name" to name] else say[W.SYNC_ERROR_REACH, "computer" to name]
        Fault.REVOKED -> say[W.SYNC_ERROR_REVOKED, "computer" to name]
        Fault.OLD -> say[A.LINK_OLD]
        Fault.EXPIRED -> say[W.SYNC_ERROR_CODE]
        Fault.ADDRESS -> say[A.ADDRESS_PUBLIC]
        Fault.LOCAL_NETWORK -> say[A.LINK_LAN]
        Fault.VAULT -> say[A.LINK_VAULT]
        Fault.OTHER -> say[A.LINK_OTHER]
    }

    private companion object {
        /** 时间线最多画几条，再多就要滚半屏才看得到账户。 */
        const val LANES = 5
    }
}
