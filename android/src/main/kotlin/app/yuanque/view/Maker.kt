package app.yuanque.view

import app.yuanque.R
import app.yuanque.data.Door
import app.yuanque.data.End
import app.yuanque.data.Fault
import app.yuanque.data.Burn
import app.yuanque.data.Aisle
import app.yuanque.data.Shelf
import app.yuanque.data.Settings
import app.yuanque.data.Snapshot
import app.yuanque.data.Matter
import app.yuanque.data.Newer
import app.yuanque.data.Order
import app.yuanque.data.Renewal
import app.yuanque.data.Tier
import app.yuanque.data.Urgent
import app.yuanque.data.accountOf
import app.yuanque.data.Visit
import app.yuanque.data.hushed
import app.yuanque.data.key
import app.yuanque.ui.Bar
import app.yuanque.ui.TrendLine
import app.yuanque.words.A
import app.yuanque.words.amount
import app.yuanque.words.down
import app.yuanque.words.inDays
import app.yuanque.words.tight
import app.yuanque.words.up
import app.yuliang.words.Language
import app.yuliang.words.W
import app.yuliang.words.Word
import app.yuliang.words.Wording
import app.yuliang.forecast.BalanceState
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
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.daysUntil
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
    Provider.OLLAMA -> R.drawable.g_cloud
    Provider.NANO_GPT -> R.drawable.g_atom
    Provider.NEW_API -> R.drawable.g_hub
    Provider.APIYI -> R.drawable.g_key
    Provider.DEEPINFRA -> R.drawable.g_cube
    Provider.FIRECRAWL -> R.drawable.g_page
    Provider.PPIO -> R.drawable.g_rack
    Provider.NOVITA -> R.drawable.g_star
    Provider.STEPFUN -> R.drawable.g_steps
    Provider.VERCEL -> R.drawable.g_gate
    Provider.POE -> R.drawable.g_talk
    Provider.KILO -> R.drawable.g_weight
}

/** 把数据变成界面上的话和图形。算法都在 shared 里，这里只管怎么摆、怎么说。 */
class Maker(private val say: Wording, val zone: TimeZone = TimeZone.currentSystemDefault(), /** 画在圆缺外面：小组件、通知、快捷设置、屏保。 */ private val outside: Boolean = false, private val bare: Boolean = false) {
    private val zh = say.language == Language.ZH
    private val comma = if (zh) "，" else ", "

    /** 不遮金额的那一份，用户点了“看一眼”才用。 */
    fun bare(): Maker = Maker(say, zone, outside, bare = true)

    private fun veiled(s: Snapshot) = !bare && s.settings.veiled(outside)

    /** 写一个金额，该遮的时候遮住。 */
    private fun cash(s: Snapshot, amount: Double, unit: String): String = if (veiled(s)) VEIL else say.amount(amount, unit)

    private fun balances(s: Snapshot, some: List<BalanceState>): String = if (veiled(s)) VEIL else some.joinToString(comma) { say.amount(it.amount, it.unit) }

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
        }.map { it.second }.let { all -> Order.of(all, s.settings.order) { it.id } }
        val (hidden, shown) = views.partition { it.id in s.settings.hidden }
        val line = Timeline.of(seen, now, zone)
        val lanes = Order.of(line.lanes, s.settings.order) { it.owner.key }
        return Board(
            head = head(s, seen, shown, now).let { it.copy(first = it.first.tight(), second = it.second?.tight(), detail = it.detail.tight(), brief = it.brief.tight(), rough = it.rough.tight()) },
            lanes = lanes.map { lane(it, now) },
            ticks = line.ticks.map { Mark(it.at.toFloat(), say.tick(it)) },
            accounts = shown, hidden = hidden, notice = notice(s, seen, shown, now), sample = s.sample, read = read(s, seen, now),
        )
    }

    private fun read(s: Snapshot, seen: Overview, now: Instant): String {
        // 额度全是旧的，标题里已经写了是几点的，别再写一个不一样的
        if (seen.tools.isNotEmpty() && seen.readable.isEmpty()) return ""
        val (old, fine) = s.ledger.lines.filter { it.account.key !in s.settings.hidden }.partition { s.lost(it, now) }
            .let { (a, b) -> a.mapNotNull { seen.readAt(it.account) } to b.mapNotNull { seen.readAt(it.account) } }
        return (fine.minOrNull() ?: old.maxOrNull())?.let { say[A.READ_AT, "past" to clock(it, now)] }.orEmpty()
    }

    private fun Overview.readAt(a: Account): Instant? = tool(a)?.observedAt ?: balances.filter { it.owner == a }.maxOfOrNull { it.observedAt }

    // ---- 结论 ----

    private fun head(s: Snapshot, seen: Overview, shown: List<AccountView>, now: Instant): Head {
        // 额度全都靠没动静的电脑，说的就是电脑，不是哪个工具
        val quiet = seen.tools.map { s.quiet(it.owner, now) }
        if (seen.tools.isNotEmpty() && seen.readable.isEmpty() && quiet.all { it != null }) {
            val computer = quiet.maxBy { s.aliveAt(it!!) ?: Instant.DISTANT_PAST }!!
            val at = s.aliveAt(computer) ?: seen.tools.maxOf { it.observedAt }
            return Head(computer, say[A.QUIET_SECOND, "duration" to say.duration(now - at)], say[A.QUIET_DETAIL, "past" to say.past(at, now, zone)])
        }
        // 刚连上还没拿到数据，或者只加了查余额的 Key
        if (seen.tools.isEmpty()) return onlyMoney(s, shown, now) ?: say.headline(Verdict.of(seen, now), now, zone).let { Head(it.title, null, it.detail) }
        val urgent = Urgent.of(s, seen, now)
        val first = urgent.firstOrNull() ?: return calm(s, seen, now)
        return if (first.window == null) purse(s, seen, first, urgent, now) else pressing(s, seen, first, first.window, urgent, now)
    }

    /** 一天以内会用完的额度，或者在用的那个已经用完了：还能用多久，换去哪个。 */
    private fun pressing(s: Snapshot, seen: Overview, m: Matter, w: WindowState, all: List<Matter>, now: Instant): Head {
        val next = Urgent.next(s, seen, m.account, m.at)
        val verdict = Verdict(
            if (m.gone) VerdictKind.GONE else VerdictKind.RUNS_OUT, m.account, m.at.takeIf { !m.gone }, w.resetsAt?.takeIf { it > now }, next, window = w.kind, left = w.leftPercent?.let(Format::percent),
        )
        val instead = if (next != null) null else instead(s, seen, m, now)
        val also = also(all, next, now)
        return tell(verdict, now, instead, also, if (also == null && !m.gone) spare(s, m.account, verdict, now) else null)
    }

    private fun tell(verdict: Verdict, now: Instant, vararg more: String?): Head {
        val h = say.headline(verdict, now, zone)
        val about = verdict.about
        val (first, second) = split(h.title, about?.let(say::title))
        fun rough(word: Word, at: Instant) = say[word, "name" to say.title(about!!), "duration" to about(at - now)].replace(" 约 ", "约 ")
        return Head(first, second, say.sentences(h.detail, *more), about?.key, rough = when {
            verdict.kind == VerdictKind.RUNS_OUT -> rough(W.HEADLINE_RUNS_OUT_TITLE, verdict.runsOutAt!!)
            verdict.kind == VerdictKind.GONE && verdict.backAt != null -> rough(W.HEADLINE_OUT_TITLE, verdict.backAt!!)
            else -> h.title
        })
    }

    /** 余额一天以内会花完。 */
    private fun purse(s: Snapshot, seen: Overview, m: Matter, all: List<Matter>, now: Instant): Head {
        val left = balances(s, seen.balances.filter { it.owner == m.account })
        val next = Urgent.next(s, seen, m.account, m.at) ?: Urgent.purse(s, seen, m.account, now, m.at)
        return Head(
            say.title(m.account), say[A.MONEY_LASTS, "duration" to about(m.at - now)],
            say.sentences(say[A.HEAD_MONEY, "amount" to left], next?.let { say[A.HEAD_THEN, "name" to say.title(it)] }, also(all, next, now)), m.account.key,
        )
    }

    /** 没有别的套餐可换时说的话：还有余额的先用余额；都没有，就说谁最早回来。只有这一家的不用说。 */
    private fun instead(s: Snapshot, seen: Overview, m: Matter, now: Instant): String? {
        Urgent.purse(s, seen, m.account, now, m.at)?.let { a ->
            return say[A.HEAD_PURSE, "name" to say.title(a), "amount" to balances(s, seen.balances.filter { it.owner == a })]
        }
        val others = seen.readable.filter { it.owner != m.account }.ifEmpty { return null }
        val back = others.mapNotNull { t -> t.tightest?.resetsAt?.takeIf { it > now }?.let { t to it } }.minByOrNull { it.second }
        val own = m.window?.resetsAt
        return if (back == null || own != null && own <= back.second) say[A.HEAD_NONE] else say[A.HEAD_NONE_UNTIL, "name" to say.title(back.first.owner), "back" to say.resets(back.second, now, zone).down()]
    }

    /** 除了最急的，一天以内还有谁会用完。刚推荐换过去的不说。 */
    private fun also(all: List<Matter>, next: Account?, now: Instant): String? {
        val rest = all.drop(1).filter { it.account != next }
        val one = rest.singleOrNull() ?: return if (rest.isEmpty()) null else say.count(A.HEAD_MORE, rest.size)
        val name = "name" to say.title(one.account)
        return if (one.window == null) say[A.HEAD_ALSO_MONEY, name, "duration" to about(one.at - now)] else say[A.HEAD_ALSO, name, "out" to say.runsOut(one.at, now, zone).down()]
    }

    /** 一天以内没有会用完的。只有一家时照实说还能用几天；几家时说够用，再说最早用完的是谁。 */
    private fun calm(s: Snapshot, seen: Overview, now: Instant): Head {
        val verdict = Verdict.of(seen, now)
        val away = seen.readable.filter { it.tightest?.forecast?.outlook == Outlook.EXHAUSTED }
        // 早先用完的那个今天就回来，说一声
        val back = away.mapNotNull { t -> t.tightest?.resetsAt?.takeIf { it > now && it - now < 1.days }?.let { t.owner to it } }.minByOrNull { it.second }
            ?.let { (a, at) -> say[A.HEAD_BACK, "name" to say.title(a), "back" to say.resets(at, now, zone).down()] }
        val later = Urgent.later(seen)
        val w = later?.window
        if (w == null || seen.tools.size + seen.balances.size == 1) return tell(verdict, now, back ?: verdict.about?.takeIf { verdict.kind != VerdictKind.INSTEAD }?.let { spare(s, it, verdict, now) })
        val out = say.runsOut(later.at, now, zone).down()
        val first = if (w.resetsAt == null) say[A.HEAD_FIRST_OUT, "name" to say.title(later.account), "out" to out]
        else say[A.HEAD_FIRST, "name" to say.title(later.account), "out" to out, "back" to say.resets(w.resetsAt!!, now, zone).down()]
        // 有用完的、有问不到的，就不说“都”
        val best = if (away.isEmpty() && seen.unreadable.isEmpty()) null else seen.readable.filter { it !in away }.maxByOrNull { it.tightest?.leftPercent ?: 0.0 }?.owner
        val title = if (best == null) say[A.HEAD_CALM] else say[W.HEADLINE_FINE_TITLE_ONE, "name" to say.title(best)]
        val about = (best ?: seen.advice.current ?: later.account).key
        // 今天的份额用完了比哪天用完更要紧，今天可以多用还有份额的那个
        if (s.portion(later.account, now, zone)?.over == true) {
            val other = Urgent.next(s, seen, later.account, now)?.takeIf { s.portion(it, now, zone)?.over != true }
            return Head(title, null, say.sentences(say[A.HEAD_OVER_OF, "name" to say.title(later.account)], back ?: other?.let { say[A.HEAD_MORE_OF, "name" to say.title(it)] }), about)
        }
        return Head(title, null, say.sentences(first, back ?: spare(s, later.account, verdict.copy(kind = VerdictKind.RUNS_OUT, window = w.kind), now)), about)
    }

    /** 摆在桌边时看的那一屏。说的和首页是同一件事，只是把时刻放到最大。 */
    fun desk(s: Snapshot, b: Board, now: Instant): DeskView {
        val seen = s.seen(now)
        val all = Urgent.of(s, seen, now)
        // 只有一家时，几天以后用完也直接写那一天
        val m = all.firstOrNull() ?: Urgent.later(seen).takeIf { b.accounts.size == 1 }
        val about = m?.account?.key ?: b.head.account
        val rest = b.accounts.filter { it.id != about && (it.main != null || it.money != null) }.take(DESK)
        // 没开“夜里不打扰”的，也照那几个钟头调暗
        val night = s.settings.copy(quiet = true).hushed(now, zone)
        // 都够用、问不到、还没数据：首页那句话放大写
        if (m == null) return DeskView("", b.head.first, b.head.second.orEmpty(), b.head.detail, left = null, rest = if (b.head.second != null) rest else b.accounts.filter { it.main != null || it.money != null }.take(DESK), read = b.read, night = night)
        val name = "name" to say.title(m.account)
        val w = m.window
        val also = also(all, null, now)
        if (w == null) return DeskView(
            say[A.DESK_MONEY, name].tight(), about(m.at - now).up(), say[A.HEAD_MONEY, "amount" to b.account(m.account.key)?.money.orEmpty()].trimEnd('。', '.'),
            also.orEmpty().tight(), Mood.LOW, rest = rest, read = b.read, night = night,
        )
        val back = w.resetsAt?.takeIf { it > now }
        val next = if (m.at - now < 1.days) Urgent.next(s, seen, m.account, m.at) else null
        val use = next?.let { say[if (m.gone) W.HEADLINE_SWITCH_NOW else W.HEADLINE_SWITCH_BETWEEN, "name" to say.title(it)] } ?: if (m.at - now < 1.days) instead(s, seen, m, now) else null
        val left = w.leftPercent?.let(Format::percent)
        return if (m.gone) DeskView(
            (if (back == null) say.title(m.account) else say[A.DESK_OUT, name]).tight(), back?.let { moment(it, now) } ?: say[A.TODAY_OVER], back?.let { say[A.DESK_WAIT, "duration" to say.duration(it - now)] }.orEmpty(),
            say.sentences(use, also(all, next, now)).tight(), Mood.OUT, 0, rest, b.read, night,
        ) else DeskView(
            say[A.DESK_LASTS, name].tight(), moment(m.at, now), say[A.DESK_LEFT, "duration" to say.duration(m.at - now)],
            say.sentences(back?.let { say.resets(it, now, zone) + say[A.SENTENCE_END] }, use, also(all, next, now)).tight(), Mood.LOW, left, rest, b.read, night,
        )
    }

    /** 结论后面接的一句：今天还能放开用多少。说的额度和前一句不是同一个，就写出名字。 */
    private fun spare(s: Snapshot, a: Account, verdict: Verdict, now: Instant): String? {
        val p = s.portion(a, now, zone)?.takeIf { !it.rest } ?: return null
        if (verdict.kind == VerdictKind.GONE || verdict.kind == VerdictKind.RUNS_OUT && verdict.window != p.window) return null
        if (p.over) return say[A.HEAD_OVER]
        if (p.near) return say[A.HEAD_NEAR]
        if (p.thin) return say[A.HEAD_THIN]
        return if (p.window == verdict.window) say[A.HEAD_TODAY, "left" to Shares(p).left] else say[A.HEAD_TODAY_OF, "quota" to say.quota(p.window, a.provider), "left" to Shares(p).left]
    }

    private fun today(s: Snapshot, a: Account, tool: ToolState?, now: Instant): TodayView? {
        val p = s.portion(a, now, zone) ?: return null
        val quota = say.quota(p.window, a.provider)
        val n = Shares(p)
        val rest = tool?.windows?.firstOrNull { it.kind == p.window }?.let { say.windowsLeft(listOf(it), a.provider) }.orEmpty()
        return when {
            p.rest -> TodayView(say[A.TODAY_SHARE], say[A.TODAY_REST], if (p.spent < 0.05) say[A.TODAY_REST_NOTE] else say[A.TODAY_REST_SPENT, "spent" to n.spent], null, Mood.OK, null, rest)
            p.over -> TodayView(say[A.TODAY_SHARE], say[A.TODAY_OVER], say[A.TODAY_OVER_STORY, "quota" to quota, "share" to n.share, "spent" to n.spent], 0, Mood.LOW, say[A.ROW_OVER], rest)
            p.near -> TodayView(say[A.TODAY_SHARE], say[A.TODAY_NEAR], say[A.TODAY_STORY, "quota" to quota, "share" to n.share, "spent" to n.spent], (p.left / p.share * 100).roundToInt().coerceIn(1, 100), Mood.LOW, say[A.ROW_NEAR], rest)
            else -> TodayView(say[A.TODAY_LEFT], n.left, say[A.TODAY_STORY, "quota" to quota, "share" to n.share, "spent" to n.spent], (p.left / p.share * 100).roundToInt().coerceIn(1, 100), Mood.OK, if (p.thin) say[A.ROW_THIN] else say[A.ROW_TODAY, "left" to n.left], rest)
        }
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
        return s.settings.ends.firstNotNullOfOrNull(::serious)?.let { Notice(it, say[A.END_STAYS]) } ?: shown.firstNotNullOfOrNull { it.ending }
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
        val purse = if (faded) null else s.burn(a, now)
        val today = if (faded) null else today(s, a, tool, now)
        val empty = money.isNotEmpty() && money.all { it.amount <= 0 }
        return AccountView(
            id = a.key, name = say.name(a.provider), label = a.name, short = say.shortTitle(a), glyph = glyphOf(a.provider),
            plan = line.plan, quotas = quotas,
            money = money.takeIf { it.isNotEmpty() }?.let { balances(s, it) }, veiled = money.isNotEmpty() && veiled(s),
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
                seenAt == null -> trouble?.title ?: if (a.provider == Provider.OPENROUTER || a.provider == Provider.NEW_API) say[A.NO_CAP] else say[A.NO_NUMBER]
                faded || now - seenAt > Reading.STALE_AFTER -> say.lastRead(seenAt, now, zone)
                tool != null -> note(tool, today)
                else -> if (a.provider == Provider.POE) say[A.SERVICE_POINTS] else say.quota(WindowKind.BALANCE)
            },
            faded = faded,
            from = if (origin == null) say[A.FROM_PHONE, "ago" to ago] else say[A.FROM_COMPUTER, "computer" to origin, "ago" to ago],
            origin = origin ?: say[A.FROM_PHONE_SHORT],
            trouble = trouble, keyed = s.keyed(a) != null, dead = s.keyed(a)?.dead == true, token = s.keyed(a) != null && Shelf.token(a.provider), login = s.keyed(a)?.signedAt != null, today = today,
            ending = s.keyed(a)?.ending(now)?.let { Notice(say[A.LOGIN_SOON, "name" to say.title(a)].tight(), say[A.LOGIN_SOON_NOTE, "when" to say.whenAt(it, now, zone)].tight()) },
            read = seenAt?.let { say[A.READ_AT, "past" to clock(it, now)] }.orEmpty(), due = due(s, a, now),
            why = when (line.trouble) {
                // 只是这一次没读到，数字还当真的，不吓人
                null, Trouble.FAILED -> if (!faded) null else say[if (s.quiet(a, now) != null) A.WHY_QUIET else A.WHY_FAILED]
                Trouble.BAD_KEY -> say[if (Shelf.login(a.provider)) A.WHY_LOGIN else if (Shelf.token(a.provider)) A.WHY_TOKEN else A.WHY_KEY]
                Trouble.SIGNED_OUT -> say[A.WHY_SIGNED_OUT]
                Trouble.OTHER_PROVIDER -> say[A.WHY_SWITCHED]
                Trouble.NOT_INSTALLED -> say[A.WHY_MISSING]
                Trouble.TOO_OLD -> say[A.WHY_OLD]
                Trouble.NO_PLAN -> say[A.WHY_NO_PLAN]
            },
            spark = if (money.isEmpty() || faded) emptyList() else spark(s, a, now),
        )
    }

    private fun lasting(s: Snapshot, id: String, now: Instant): Duration? = accountOf(id)?.let { s.burn(it, now)?.lasts }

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
            ?: (if (trouble == Trouble.BAD_KEY && seenAt != null) say[if (Shelf.login(a.provider)) A.LOGIN_DEAD else if (Shelf.token(a.provider)) A.DEAD_TOKEN else A.DEAD_KEY, "name" to say.title(a)] else say.troubleHere(trouble, a)).tight()
        return Notice(title, if (trouble == Trouble.OTHER_PROVIDER) say[W.TROUBLE_SWITCHED_DETAIL] else if (trouble == Trouble.BAD_KEY && line.troubleAt == null) say[if (Shelf.login(a.provider)) A.LOGIN_DEAD_NOTE else A.DEAD_NOTE] else seenAt?.let { say[if (line.troubleAt == null) W.TROUBLE_STALE_HERE else W.TROUBLE_STALE_THERE, "past" to say.past(it, now, zone)] }.orEmpty())
    }

    /** 名字下面那行，补充右边大数字没说的：另一个窗口还剩多少，今天还能用多少。 */
    private fun note(tool: ToolState, today: TodayView?): String {
        val main = tool.tightest ?: return ""
        val rest = tool.windows.filter { it !== main && it.leftPercent != null }.firstOrNull()?.let { say.windowsLeft(listOf(it), tool.owner.provider) }
        return when {
            // 眼下已经用完、要等重置的，不说今天还能用多少
            today?.brief != null && main.forecast.outlook != Outlook.EXHAUSTED -> listOfNotNull(rest, if (rest == null) today.brief else if (zh) today.brief else today.brief.down()).joinToString(comma)
            rest != null -> rest
            main.used != null && main.limit != null -> say.amount(main)
            else -> say.quota(main.kind, tool.owner.provider)
        }
    }

    /** 读到的时刻，小组件上用：16:12、昨天 23:40。 */
    private fun clock(at: Instant, now: Instant): String = at.toLocalDateTime(zone).let { t -> if (t.date == now.toLocalDateTime(zone).date) Format.hourMinute(t) else say.past(at, now, zone).up() }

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
        // 好些天以后才用完的照样写出哪天，颜色先不变，免得满屏都是橙的
        val low = !faded && !out && (state.forecast.outlook == Outlook.RUNS_OUT && state.forecast.runsOutAt.let { it == null || it - now < SOON } || left != null && left <= 5)
        val resets = if (past) say[A.WAS_LEFT] else state.resetsAt?.let { say.resets(it, now, zone) }.orEmpty()
        val title = say.quota(state.kind, tool.owner.provider)
        val (lead, hero, tail) = hero(s, tool, state, all, faded, left, resets, now)
        return QuotaView(
            title = title, left = left, percent = left?.let { "$it%" } ?: say[W.QUOTA_UNKNOWN],
            mood = if (out) Mood.OUT else if (low) Mood.LOW else Mood.OK,
            fate = if (past) resets else say.hint(state, now, faded, zone),
            story = if (past) resets else say.detail(state, now, faded, zone),
            resets = resets, hero = hero, lead = lead, tail = tail,
        )
    }

    /** 小组件的三行字。后台一刻钟才更新一次，所以大字写个约数，准的时刻写在下面。 */
    private fun hero(s: Snapshot, tool: ToolState, q: WindowState, all: Overview, faded: Boolean, left: Int?, resets: String, now: Instant): Triple<String, String, String> {
        val title = say.quota(q.kind, tool.owner.provider)
        val percent = left?.let { "$it%" } ?: say[W.QUOTA_UNKNOWN]
        val f = q.forecast
        // 好几天以后才用完的，不急着说换谁
        val next = (f.runsOutAt ?: now).takeIf { it - now < 1.days }?.let { Urgent.next(s, all, tool.owner, it) }?.let(say::shortTitle)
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
        say.lane(lane, now, zone), lane.owner.key,
    )

    /** 余额最近 7 天怎么变的。记了不到一天、没几个数字的不画。 */
    private fun spark(s: Snapshot, a: Account, now: Instant): List<Pair<Float, Float>> {
        if (s.burn(a, now) == null) return emptyList()
        val from = now - WEEK
        val all = s.ledger.readings(a, WindowKind.BALANCE).filter { it.balance != null && it.observedAt <= now }.sortedBy { it.observedAt }
        val recent = listOfNotNull(all.lastOrNull { it.observedAt < from }?.copy(observedAt = from)) + all.filter { it.observedAt >= from }
        val top = recent.maxOfOrNull { it.balance!! } ?: 0.0
        if (recent.size < 3 || top <= 0) return emptyList()
        // 记了才两三天的，也从头画到尾，不挤在最右边一小截
        val start = recent.first().observedAt
        return recent.map { ((it.observedAt - start) / (now - start)).toFloat() to (it.balance!! / top * 100).toFloat().coerceAtLeast(0f) } + (1f to (recent.last().balance!! / top * 100).toFloat().coerceAtLeast(0f))
    }

    // ---- 账户页 ----

    /** [span] 是走势看哪一段，[past] 是连存档在内的全部走势，看 30 天时才要。 */
    fun detail(s: Snapshot, id: String, now: Instant, span: Int = 0, past: List<Reading> = emptyList()): AccountDetail = shape(s, id, now, span, past).copy(renewal = renewal(s, id, now)).let { d -> accountOf(id)?.let(s::keyed)?.let { k -> d.copy(host = Shelf.host(k.tracked.provider, k.region, k.site), until = k.until?.let { say.day(it.toLocalDateTime(zone).date) }) } ?: d }

    private fun shape(s: Snapshot, id: String, now: Instant, span: Int, past: List<Reading>): AccountDetail {
        val all = s.overview(now)
        val line = s.ledger.lines.firstOrNull { it.account.key == id } ?: return AccountDetail()
        val tool = all.tool(line.account)
        if (!line.account.provider.metered) return purse(s, line.account, now, span, past)
        val hasShort = tool?.windows?.any { it.kind == WindowKind.FIVE_HOUR } == true
        val spans = if (hasShort) listOf(SHORT, WEEK, MONTH) else listOf(WEEK, MONTH)
        val length = spans.getOrElse(span) { spans.first() }
        // 一天会重置好几次的，拉长了看是一片锯齿，所以长的一段看每周或每月的额度；只有 5 小时额度的照画
        val kind = if (tool == null) null else if (length == SHORT) WindowKind.FIVE_HOUR else long(tool) ?: WindowKind.FIVE_HOUR
        val from = now - length
        val points = if (kind == null) emptyList() else Trend.of(history(s, line.account, kind, length, past), from, now)
        val title = if (kind == null) "" else say.quota(kind, line.account.provider)
        return AccountDetail(
            trendTitle = title, spans = spans.map(::spanName), span = spans.indexOf(length),
            trend = if (points.size > 2) TrendLine(say.title(line.account), points.map { it.x.toFloat() to it.left.toFloat() }, 0) else null,
            marks = marks(from, now),
            spoken = if (points.isEmpty()) "" else say[W.TREND_SAID, "title" to title, "from" to Format.percent(points.first().left), "to" to Format.percent(points.last().left)],
            alerts = id !in s.settings.muted, shown = id !in s.settings.hidden, alertsAllowed = s.settings.alerts,
            watch = watchable(s, line, tool, now),
        )
    }

    // ---- 套餐到期 ----

    /** 1 月 28 日；不是今年的写上年份。 */
    private fun date(day: LocalDate, today: LocalDate): String = if (day.year == today.year) say.day(day) else say.mid(A.DATE_YEAR, "year" to day.year, "day" to say.day(day))

    /** 快到了才在卡片上写一句。 */
    private fun due(s: Snapshot, a: Account, now: Instant): String? {
        val r = s.settings.renewals[a.key]?.takeIf { !s.sample } ?: return null
        val today = now.toLocalDateTime(zone).date
        if (!r.near(today)) return null
        return say[if (r.every == Renewal.Every.ONCE) A.RENEW_SOON_ONCE else A.RENEW_SOON_AUTO, "when" to say.inDays(today.daysUntil(r.next(today)))]
    }

    private fun renewal(s: Snapshot, id: String, now: Instant): RenewalView {
        val r = s.settings.renewals[id] ?: return RenewalView(line = say[A.RENEW_NONE])
        val today = now.toLocalDateTime(zone).date
        val next = r.next(today)
        val over = next < today
        val call = r.call(today)
        val day = date(next, today)
        return RenewalView(
            r, when { over -> say[A.RENEW_LINE_OVER, "date" to day]; r.every == Renewal.Every.MONTH -> say[A.RENEW_LINE_MONTH, "date" to day]; r.every == Renewal.Every.YEAR -> say[A.RENEW_LINE_YEAR, "date" to day]; else -> day },
            over || r.near(today), next, day,
            when {
                over -> say[A.RENEW_NOTE_OVER]
                r.ahead == null -> say[A.RENEW_NOTE_SILENT]
                call == null -> if (next == today) say[A.RENEW_NOTE_TODAY] else say[A.RENEW_NOTE_NEXT, "date" to day]
                call < today -> say[A.RENEW_NOTE_NEXT, "date" to day]
                else -> say[A.RENEW_NOTE_CALL, "date" to day, "call" to date(call, today)]
            },
        )
    }

    /** 5 小时以外的额度里最先卡住的那个。 */
    private fun long(tool: ToolState): WindowKind? = tool.windows.map { it.kind }.filter { it != WindowKind.FIVE_HOUR }.let { some -> tool.tightest?.kind?.takeIf { it in some } ?: some.firstOrNull() }

    private fun history(s: Snapshot, a: Account, kind: WindowKind, length: Duration, past: List<Reading>) = if (length == MONTH && past.isNotEmpty()) past.filter { it.owner == a && it.window == kind } else s.ledger.readings(a, kind)

    private fun spanName(length: Duration): String = if (length == SHORT) say[A.SPAN_HOURS, "n" to 12] else say[A.SPAN_DAYS, "n" to length.inWholeDays]

    /** 30 天的刻度太密，每 7 天写一个。 */
    private fun marks(from: Instant, now: Instant): List<Mark> = Trend.ticks(from, now, zone).let { all -> if (now - from > 14.days) all.filterIndexed { i, _ -> i % 7 == 1 } else all }.map { Mark(it.at.toFloat(), say.tick(it)) }

    /** 查余额的账户：余额怎么变的，最近 7 天花了多少。 */
    private fun purse(s: Snapshot, a: Account, now: Instant, span: Int, past: List<Reading>): AccountDetail {
        val id = a.key
        val length = if (span == 1) MONTH else WEEK
        val from = now - length
        val same = history(s, a, WindowKind.BALANCE, length, past).groupBy { it.unit }.entries.singleOrNull()
        val readings = same?.value.orEmpty().filter { it.balance != null && it.observedAt <= now }.sortedBy { it.observedAt }
        val recent = listOfNotNull(readings.lastOrNull { it.observedAt < from }?.copy(observedAt = from)) + readings.filter { it.observedAt >= from }
        val top = recent.maxOfOrNull { it.balance!! } ?: 0.0
        val burn = s.burn(a, now)
        val title = say.quota(WindowKind.BALANCE)
        fun money(r: Reading) = cash(s, r.balance!!, r.unit ?: "USD")
        return AccountDetail(
            trendTitle = title, spans = listOf(WEEK, MONTH).map(::spanName), span = if (length == MONTH) 1 else 0,
            trend = if (burn == null || top <= 0 || recent.size < 3) null
            else TrendLine(say.title(a), recent.map { ((it.observedAt - from) / length).toFloat() to (it.balance!! / top * 100).toFloat().coerceAtLeast(0f) } + (1f to (recent.last().balance!! / top * 100).toFloat().coerceAtLeast(0f)), 0),
            marks = marks(from, now),
            spoken = if (recent.isEmpty()) "" else say[A.MONEY_TREND, "title" to title, "from" to money(recent.first()), "to" to money(recent.last())],
            shown = id !in s.settings.hidden, alertsAllowed = s.settings.money,
            spent = burn?.let { cash(s, it.spent, same?.key ?: "USD") }, alerts = id !in s.settings.muted,
            floors = same?.key?.let { unit -> listOf(say[A.FLOOR_NONE]) + floors(a.provider).map { say.amount(it, unit).replace(".00", "") } }.orEmpty(), floor = s.settings.floors[id]?.let { floors(a.provider).indexOf(it) + 1 } ?: 0,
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

    /** [past] 是连存档在内的全部走势，看 30 天时才要。 */
    fun usage(s: Snapshot, range: Range, now: Instant, past: List<Reading> = emptyList()): UsageView {
        val which = when (range) { Range.TODAY -> UsageRange.TODAY; Range.WEEK -> UsageRange.WEEK; Range.MONTH -> UsageRange.MONTH }
        val report = UsageReport.of(s.ledger.usage, which, now, zone, s.ledger.order)
        val known = s.ledger.usage.isNotEmpty()
        val top = nice(report.bars.maxOfOrNull { it.total } ?: 0)
        // 看今天的画 5 小时额度，看 7 天、30 天的画每周和每月的额度；没有这种额度的，还是画最近 12 小时
        val seen = Order.of(s.ledger.lines.map { it.account }, s.settings.order) { it.key }.filter { it.key !in s.settings.hidden && it.provider.metered }
        val long = if (range == Range.TODAY) emptyMap() else s.overview(now).tools.mapNotNull { tool -> long(tool)?.let { tool.owner to it } }.toMap()
        val length = if (long.isEmpty()) SHORT else if (range == Range.MONTH) MONTH else WEEK
        val from = now - length
        val lines = seen.mapNotNull { a ->
            val kind = if (long.isEmpty()) WindowKind.FIVE_HOUR else long[a] ?: return@mapNotNull null
            val points = Trend.of(history(s, a, kind, length, past), from, now)
            if (points.size < 3) null else a to points
        }.take(4)
        val kinds = lines.map { (a, _) -> long[a] }.distinct()
        fun color(a: Account) = report.accounts.indexOf(a).let { if (it >= 0) it else report.accounts.size + lines.map { l -> l.first }.filter { l -> l !in report.accounts }.indexOf(a) }
        val quota = say.quota(WindowKind.FIVE_HOUR)
        val day = now.toLocalDateTime(zone).date
        val first = day.minus(which.days - 1, DateTimeUnit.DAY)
        val purses = Order.of(s.ledger.lines, s.settings.order) { it.account.key }.filter { !it.account.provider.metered && it.account.key !in s.settings.hidden && s.keyed(it.account) != null }.flatMap { line ->
            s.ledger.readings(line.account, WindowKind.BALANCE).map { it.unit }.distinct().map { unit -> say.title(line.account) to cash(s, s.spent(line.account, unit).filterKeys { it in first..day }.values.sum(), unit ?: "USD") }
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
            trendTitle = if (long.isEmpty()) say[W.TREND_LAST12, "quota" to quota]
            else say[A.TREND_DAYS, "quota" to (kinds.singleOrNull()?.let { say.quota(it) } ?: say[A.TREND_LONG]), "n" to length.inWholeDays],
            exports = !s.sample && s.ledger.readings.isNotEmpty(),
            trends = lines.map { (a, points) -> TrendLine(say.title(a), points.map { it.x.toFloat() to it.left.toFloat() }, color(a)) },
            marks = marks(from, now),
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

    fun services(s: Snapshot): List<Service> = Shelf.all.map { g ->
        val p = g.provider
        val added = s.settings.keys.count { it.tracked.provider == p }
        // “余额”那一组的标题已经说了是余额，不一样的才写
        val what = when (p) {
            Provider.COPILOT -> say[A.SERVICE_MONTH]
            Provider.MINIMAX, Provider.GLM -> say[A.SERVICE_PLAN]
            Provider.KIMI_CODE -> say[A.SERVICE_MEMBER]
            Provider.NANO_GPT -> say.quota(WindowKind.WEEK)
            Provider.OLLAMA, Provider.MIMO, Provider.FIRECRAWL -> say[W.WINDOW_PLAN_QUOTA]
            Provider.NEW_API -> say[A.SERVICE_RELAY]
            Provider.MOONSHOT -> say[A.SERVICE_API_BALANCE]
            Provider.SILICONFLOW -> say[A.SERVICE_GLOBAL]
            Provider.POE -> say[A.SERVICE_POINTS]
            Provider.APIYI -> say[A.SERVICE_BALANCE]
            Provider.KILO -> say[A.SERVICE_LOGIN]
            else -> null
        }
        val copilot = p == Provider.COPILOT
        val relay = p == Provider.NEW_API
        val regions = Shelf.regions(p)
        Service(
            p.name, if (relay) say[A.NEW_API] else say.name(p), if (added > 0) say[A.SERVICE_ADDED, "what" to (what ?: say[A.SERVICE_BALANCE]), "n" to added] else what, glyphOf(p), added,
            group = say[when (g.aisle) { Aisle.PLAN -> A.AISLE_PLAN; Aisle.BALANCE -> A.AISLE_BALANCE; Aisle.RELAY -> A.AISLE_RELAY; Aisle.TOOL -> A.AISLE_TOOL }], also = "${p.displayName} ${g.also}",
            step = when (p) { Provider.COPILOT -> say[A.KEY_STEP_COPILOT]; Provider.NANO_GPT -> say[A.KEY_STEP_NANO]; Provider.APIYI -> say[A.KEY_STEP_APIYI]; Provider.DEEPINFRA -> say[A.KEY_STEP_DEEPINFRA]; Provider.NEW_API -> say[A.KEY_STEP_RELAY]; else -> say[if (p == Provider.MINIMAX || p == Provider.MIMO) A.KEY_STEP_PLAN else A.KEY_STEP, "name" to say.name(p)].tight() },
            stepNote = say[when (p) { Provider.COPILOT -> A.KEY_STEP_COPILOT_NOTE; Provider.NANO_GPT -> A.KEY_STEP_NANO_NOTE; Provider.APIYI -> A.KEY_STEP_APIYI_NOTE; Provider.DEEPINFRA -> A.KEY_STEP_DEEPINFRA_NOTE; Provider.NEW_API -> A.KEY_STEP_RELAY_NOTE; Provider.MINIMAX, Provider.MIMO -> A.KEY_STEP_PLAN_NOTE; else -> A.KEY_STEP_NOTE }],
            help = when (p) {
                Provider.COPILOT -> A.KEY_COPILOT_OWN; Provider.MINIMAX -> W.ACCOUNT_KEY_MINIMAX; Provider.GLM -> A.KEY_GLM; Provider.KIMI_CODE -> A.KEY_KIMI_CODE; Provider.MIMO -> A.KEY_MIMO
                Provider.MOONSHOT -> W.ACCOUNT_KEY_MOONSHOT; Provider.OPENROUTER -> A.KEY_OPENROUTER; Provider.SILICONFLOW -> A.KEY_SILICONFLOW; Provider.OLLAMA -> A.KEY_OLLAMA; Provider.NEW_API -> A.KEY_RELAY
                Provider.DEEPINFRA -> A.KEY_DEEPINFRA; Provider.FIRECRAWL -> A.KEY_FIRECRAWL; Provider.PPIO -> A.KEY_PPIO; Provider.NOVITA -> A.KEY_NOVITA; Provider.STEPFUN -> A.KEY_STEPFUN; Provider.VERCEL -> A.KEY_VERCEL; Provider.POE -> A.KEY_POE
                else -> null
            }?.let { say[it] },
            choices = if (copilot) Tier.entries.map { it.label } else if (regions.size > 1) regions.map(say::region) else emptyList(),
            choiceTitle = if (copilot) say[A.KEY_TIER] else if (regions.size > 1) say[W.ACCOUNT_KEY_REGION] else "",
            pages = if (relay) emptyList() else g.counters.map { it.page },
            site = if (copilot) "GitHub" else say.name(p), own = relay,
            secret = if (g.token) say[A.KEY_TOKEN] else "Key", paste = if (g.token) say[A.KEY_TOKEN_PASTE] else say[W.ACCOUNT_KEY_PASTE], spends = !g.limited,
            hosts = g.counters.map { it.host }, login = Door.of(p)?.let { LoginView(it.host, it.life.inWholeDays) }, caution = if (g.unpublished) say[A.KEY_UNPUBLISHED] else null,
        )
    }

    /** 换 Key 时，原来选的是第几个。 */
    fun choice(s: Snapshot, id: String): Int = accountOf(id)?.let(s::keyed)?.let { k -> (k.tier?.ordinal ?: Shelf.regions(k.tracked.provider).indexOf(k.region)).coerceAtLeast(0) } ?: 0

    /** Claude Code 和 Codex：手机不能直接查，去官方用量页看。 */
    fun official(): List<Official> = Shelf.official.map { (p, page) -> Official(p.name, say.name(p), glyphOf(p), say[if (p == Provider.CODEX) A.OFFICIAL_CODEX else A.OFFICIAL_CLAUDE], page, if (p == Provider.CODEX) "openai chatgpt gpt" else "anthropic") }

    // ---- 设置 ----

    fun settings(s: Snapshot, now: Instant, version: String, blocked: Boolean, napping: Boolean = false, secure: Boolean = true) = SettingsView(
        alerts = s.settings.alerts, back = s.settings.back, look = s.settings.look, wallpaper = s.settings.wallpaper, face = s.settings.face,
        version = version, blocked = blocked, napping = napping && s.working, rules = rules(s.settings), workdays = s.settings.workdays,
        lock = s.settings.lock, secure = secure, veil = s.settings.veil, news = s.settings.news,
        packable = s.settings.keys.count { it.signedAt == null }, leaves = s.settings.ends.isNotEmpty() || s.settings.keys.any { it.signedAt != null },
        endpoints = s.settings.ends.map { e ->
            val what = if (e.server) say[A.END_YOURS] else system(e.os)
            EndpointView(
                e.id, e.name, e.okAt?.let { say[A.END_NOTE, "what" to what, "ago" to say.updated(it, now).down()] } ?: say[A.END_NEVER], e.server, e.host, fault(e),
                if (e.server) e.devices.map { d -> d.name to (d.seenAt?.let { say.updated(it, now) } ?: "") } else emptyList(),
                when (e.fault) { Fault.REVOKED, Fault.EXPIRED, Fault.VAULT -> EndpointView.Fix.RESCAN; Fault.LOCAL_NETWORK -> EndpointView.Fix.ALLOW; else -> EndpointView.Fix.RETRY },
            )
        },
    )

    private fun rules(s: Settings): AlertRules {
        val on = listOf(s.alerts, s.back, s.today, s.spare, s.money).count { it }
        fun hour(h: Int) = Format.hour(h)
        return AlertRules(
            LINES.indexOf(s.line).coerceAtLeast(0), LINES.mapIndexed { i, n -> if (i == 0) say[A.LINE_NONE] else say[A.LINE_AT, "left" to n] },
            s.spare, s.today, s.money, s.quiet, FROM.indexOf(s.quietFrom).coerceAtLeast(0), FROM.map(::hour), TO.indexOf(s.quietTo).coerceAtLeast(0), TO.map(::hour),
            brief = if (on == 0) say[A.ALERTS_NONE] else listOfNotNull(say.count(A.ALERTS_ON, on), if (s.quiet) say.mid(A.ALERTS_QUIET) else null).joinToString(comma),
        )
    }

    // ---- 联网记录 ----

    /** [visits] 新的在前。网址是谁的，照各家的网址和连着的电脑来认。 */
    fun log(s: Snapshot, visits: List<Visit>, now: Instant): LogView {
        if (visits.isEmpty()) return LogView()
        val names = Shelf.all.flatMap { g -> g.counters.map { it.host to say.name(g.provider) } }.toMap() + s.settings.ends.associate { it.host to it.name } +
            s.settings.keys.associate { Shelf.host(it.tracked.provider, it.region, it.site) to if (it.site != null) say.title(it.tracked.account) else say.name(it.tracked.provider) }
            .let { all -> all + (Newer.HOST to listOfNotNull(all[Newer.HOST].takeIf { s.settings.keys.any { k -> k.tracked.provider == Provider.COPILOT } }, say[A.NEWS_HOST]).joinToString(if (zh) "、" else ", ")) }
        val day = now.toLocalDateTime(zone).date
        val today = visits.filter { it.at.toLocalDateTime(zone).date == day }
        val bad = today.count { !it.fine }
        return LogView(
            if (bad == 0) say.count(A.LOG_TODAY, today.size) else say.count(A.LOG_TODAY_BAD, today.size, "bad" to bad),
            visits.groupBy { it.host }.map { (host, some) -> LogView.Host(host, names[host].orEmpty(), say.count(A.LOG_HOST, some.size, "last" to clock(some.first().at, now))) },
            visits.take(RECENT).map { v -> LogView.Row(clock(v.at, now), v.host, when { v.fine -> say[A.LOG_FINE]; !v.reached -> say[A.LOG_LOST]; v.code == 401 || v.code == 403 -> say[A.LOG_KEY]; else -> say[A.LOG_CODE, "code" to v.code] }, v.fine) },
        )
    }

    /** 有新版、用户没说不用的，返回版本号。 */
    fun newer(s: Snapshot, mine: String): String? = s.settings.newest?.takeIf { s.settings.news && !s.sample && it != s.settings.passed && Newer.newer(it, mine) }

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

    companion object {
        /** 设置里能选的：剩多少先提醒一次，夜里从几点到几点，余额低于多少。 */
        val LINES = listOf(5, 10, 20, 30, 50)
        val FROM = listOf(21, 22, 23, 0, 1, 2)
        val TO = listOf(6, 7, 8, 9, 10, 11)
        /** Poe 是点数，档位大一些。 */
        fun floors(provider: Provider) = listOf(1, 2, 5, 10, 20, 50, 100).map { (if (provider == Provider.POE) it * 100 else it).toDouble() }

        private val SHORT = 12.hours
        private val WEEK = 7.days
        private val MONTH = 30.days

        /** 这么久以内会用完的，那一行才变色。 */
        private val SOON = 7.days
        /** 遮住的金额。长短都一样，看不出大概有多少。 */
        const val VEIL = "••••"

        /** 桌边画面下面最多排几个账户。 */
        private const val DESK = 4
        /** 联网记录最多列几条。 */
        private const val RECENT = 60
    }
}
