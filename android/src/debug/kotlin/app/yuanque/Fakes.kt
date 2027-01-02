package app.yuanque

import app.yuanque.data.Call
import app.yuanque.data.End
import app.yuanque.data.KeyAccount
import app.yuanque.data.Renewal
import app.yuanque.data.Purse
import app.yuanque.data.Settings
import app.yuanque.data.Snapshot
import app.yuanque.data.Tier
import app.yuanque.data.Visit
import app.yuanque.data.Watching
import app.yuliang.model.Account
import app.yuliang.model.Book
import app.yuliang.model.Provider
import app.yuliang.model.Reading
import app.yuliang.model.SampleData
import app.yuliang.model.Source
import app.yuliang.model.Spend
import app.yuliang.model.Tracked
import app.yuliang.model.Trouble
import app.yuliang.model.WindowKind
import app.yuliang.net.DeviceInfo
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.plus
import kotlinx.datetime.minus
import kotlinx.datetime.DateTimeUnit
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** 编出来的数据，时间和数字照设计图来，用来逐页对照。走的是和真数据一样的计算。 */
object Fakes {
    /** 设计图上的 16:38，周五。 */
    val now = Instant.parse("2027-01-01T08:38:00Z")
    val zone = TimeZone.of("Asia/Singapore")
    private const val PC = "书房电脑"
    private const val OFFICE = "公司笔记本"

    private class Draft(val provider: Provider, val name: String? = null, val plan: String? = null, val trouble: Trouble? = null, val from: String = PC, val readings: List<Reading>) {
        val id = (provider.name + name.orEmpty()).lowercase()
    }

    private val sample = SampleData.history(now).map { it.copy(source = Source.OFFICIAL_API) }
    private fun of(p: Provider) = sample.filter { it.provider == p }
    private fun one(p: Provider, w: WindowKind, used: Double, reset: Duration, ago: Duration = 1.minutes) = Reading(p, w, now - ago, Source.OFFICIAL_API, usedPercent = used, resetsAt = now + reset)

    private val claude = Draft(Provider.CLAUDE_CODE, plan = "Max", readings = of(Provider.CLAUDE_CODE))
    private val codex = Draft(Provider.CODEX, plan = "Plus", readings = of(Provider.CODEX))
    private val kiro = Draft(Provider.KIRO, plan = "Pro", readings = of(Provider.KIRO))

    private fun shot(drafts: List<Draft>, old: Duration = Duration.ZERO, usage: Boolean = true, keys: List<Provider> = listOf(Provider.OPENROUTER, Provider.DEEPSEEK), server: Boolean = true, edit: (Settings) -> Settings = { it }): Snapshot {
        val seen = now - old - 1.minutes
        val book = Book()
        drafts.forEach { d ->
            book.put(Tracked(d.id, d.provider, d.name, d.plan, d.trouble, d.from))
            book.record(d.id, d.readings.filter { it.observedAt <= now - old })
            if (usage) book.spend(d.id, SampleData.usage(now, zone).filter { it.provider == d.provider && d.name == null }.associate { s: Spend -> s.hour to s.tokens })
        }
        val phone = Book()
        val mine = keys.map { p -> Tracked("phone$p", p).also { phone.put(it); phone.record(it.id, of(p)) } }
        val ends = buildList {
            if (drafts.isNotEmpty()) add(End("pc", PC, "windows", "1", listOf(DeviceInfo(PC, "windows", seen)), seen, host = "192.168.1.5:8787"))
            if (drafts.isNotEmpty() && server) add(End("server", "home.example.com", "server", "1", listOf(DeviceInfo(PC, "windows", seen), DeviceInfo(OFFICE, "windows", now - 40.minutes)), now - 1.minutes, host = "home.example.com"))
        }
        val settings = edit(Settings(ends = ends, keys = mine.map { KeyAccount(it) }))
        return Snapshot.of(settings, mapOf("pc" to book, Snapshot.PHONE to phone))
    }

    val home = shot(listOf(claude, codex, kiro))
    val fresh = Snapshot()
    val example = Snapshot.sample(Settings(), now)
    val watching = shot(listOf(claude, codex, kiro)) { it.copy(watching = Watching("CLAUDE_CODE/", WindowKind.FIVE_HOUR, now - 20.minutes, now + 85.minutes)) }

    /** 盯着的那个已经用完；盯着的那个撑得到重置。 */
    val watchingOut = shot(listOf(Draft(Provider.CLAUDE_CODE, plan = "Max", readings = claude.readings.filter { it.observedAt < now - 12.minutes } + one(Provider.CLAUDE_CODE, WindowKind.FIVE_HOUR, 100.0, 85.minutes, Duration.ZERO)), codex, kiro)) { it.copy(watching = Watching("CLAUDE_CODE/", WindowKind.FIVE_HOUR, now - 20.minutes, now + 85.minutes)) }
    val watchingFine = shot(listOf(claude, codex, kiro)) { it.copy(watching = Watching("CODEX/", WindowKind.FIVE_HOUR, now - 60.minutes, now + 209.minutes)) }

    /** 换了供应商：Claude Code 停在 16:12 的数字。 */
    val switched = shot(listOf(Draft(Provider.CLAUDE_CODE, plan = "Max", trouble = Trouble.OTHER_PROVIDER, readings = claude.readings.filter { it.observedAt < now - 26.minutes } + one(Provider.CLAUDE_CODE, WindowKind.FIVE_HOUR, 70.0, 85.minutes, 26.minutes)), codex, kiro))
    val offline = shot(listOf(claude, codex, kiro), old = 3.hours + 2.minutes, server = false)
    val out = shot(listOf(Draft(Provider.CLAUDE_CODE, plan = "Max", readings = claude.readings.filter { it.observedAt < now - 12.minutes } + one(Provider.CLAUDE_CODE, WindowKind.FIVE_HOUR, 100.0, 85.minutes, Duration.ZERO)), codex, kiro))
    val money = shot(emptyList(), keys = listOf(Provider.OPENROUTER, Provider.DEEPSEEK, Provider.MOONSHOT))

    /** 只有手机、没有电脑：Copilot 和 MiniMax 有窗口，两个余额用了一个星期，花得一快一慢。 */
    val solo: Snapshot = run {
        val book = Book()
        fun add(p: Provider, plan: String? = null, readings: List<Reading>) = Tracked("solo$p", p, plan = plan).also { book.put(it); book.record(it.id, readings) }
        fun money(p: Provider, unit: String, vararg points: Pair<Int, Double>) = points.map { (h, left) -> Reading(p, WindowKind.BALANCE, now - h.hours - 1.minutes, Source.OFFICIAL_API, balance = left, unit = unit) }
        val mine = listOf(
            KeyAccount(add(Provider.COPILOT, "Pro", listOf(380.0 to 17.hours, 412.0 to 1.minutes).map { (used, ago) -> one(Provider.COPILOT, WindowKind.MONTH, 0.0, 30.days, ago).copy(usedPercent = null, used = used, limit = 1500.0, unit = "credits") }), tier = Tier.PRO),
            KeyAccount(add(Provider.MINIMAX, readings = listOf(8.0 to 150, 21.0 to 110, 34.0 to 60, 52.0 to 25, 61.0 to 1).map { (used, ago) -> one(Provider.MINIMAX, WindowKind.FIVE_HOUR, used, 130.minutes, ago.minutes) } + one(Provider.MINIMAX, WindowKind.WEEK, 24.0, 90.hours, 17.hours) + one(Provider.MINIMAX, WindowKind.WEEK, 32.0, 90.hours))),
            KeyAccount(add(Provider.DEEPSEEK, readings = money(Provider.DEEPSEEK, "CNY", 168 to 51.2, 140 to 48.9, 120 to 47.0, 96 to 44.1, 70 to 42.6, 48 to 40.2, 24 to 38.5, 5 to 37.4, 0 to 36.8))),
            KeyAccount(add(Provider.OPENROUTER, readings = money(Provider.OPENROUTER, "USD", 150 to 30.0, 100 to 24.1, 52 to 11.0, 20 to 5.2, 0 to 3.1))),
        )
        val zone = Fakes.zone
        val purse = mine.fold(Purse()) { purse, k -> book.data.readings.filter { it.account == k.tracked.id && it.balance != null }.map { it.of(k.tracked.provider) }.sortedBy { it.observedAt }.zipWithNext().fold(purse) { p, (a, b) -> p.note(k.tracked.id, listOf(a), listOf(b), zone) } }
        Snapshot.of(Settings(keys = mine), mapOf(Snapshot.PHONE to book), purse = purse)
    }
    /** 只加了查余额的，还没记够一天。 */
    val onlyMoney: Snapshot = Snapshot.of(Settings(keys = solo.settings.keys.filter { !it.tracked.provider.metered }), mapOf(Snapshot.PHONE to Book(app.yuliang.model.BookData(solo.settings.keys.map { it.tracked }.filter { !it.provider.metered }, listOf(Provider.DEEPSEEK to 36.8, Provider.OPENROUTER to 3.1).map { (p, left) -> app.yuliang.model.TrackedReading("solo$p", WindowKind.BALANCE, now - 1.minutes, Source.OFFICIAL_API, balance = left, unit = if (p == Provider.DEEPSEEK) "CNY" else "USD") }))))

    /** 手机先有的三家套餐，加一个 Key 不能用了的。 */
    val plans: Snapshot = run {
        val book = Book()
        fun add(p: Provider, vararg readings: Reading, trouble: Trouble? = null) = Tracked("plan$p", p, trouble = trouble).also { book.put(it); book.record(it.id, readings.toList()) }
        val mine = listOf(
            KeyAccount(add(Provider.GLM, *listOf(4.0 to 140, 15.0 to 95, 30.0 to 50, 47.0 to 1).map { (used, ago) -> one(Provider.GLM, WindowKind.FIVE_HOUR, used, 150.minutes, ago.minutes) }.toTypedArray(), one(Provider.GLM, WindowKind.WEEK, 31.0, 90.hours))),
            KeyAccount(add(Provider.KIMI_CODE, one(Provider.KIMI_CODE, WindowKind.FIVE_HOUR, 25.0, 190.minutes), one(Provider.KIMI_CODE, WindowKind.MONTH, 50.0, 20.days))),
            KeyAccount(add(Provider.MIMO, *listOf(13.0 to 140, 13.6 to 90, 14.5 to 40, 15.0 to 0).map { (used, ago) -> one(Provider.MIMO, WindowKind.MONTH, 0.0, 263.days, ago.hours + 1.minutes).copy(usedPercent = null, used = used * 1e5, limit = 1e7, unit = "credits") }.toTypedArray())),
            KeyAccount(add(Provider.DEEPSEEK, Reading(Provider.DEEPSEEK, WindowKind.BALANCE, now - 5.hours, Source.OFFICIAL_API, balance = 36.8, unit = "CNY"), trouble = Trouble.BAD_KEY), refused = 2),
        )
        Snapshot.of(Settings(keys = mine), mapOf(Snapshot.PHONE to book))
    }

    val many = shot(listOf(
        claude,
        Draft(Provider.CLAUDE_CODE, "公司", "Team", readings = listOf(one(Provider.CLAUDE_CODE, WindowKind.FIVE_HOUR, 12.5, 202.minutes), one(Provider.CLAUDE_CODE, WindowKind.WEEK, 20.0, 90.hours))),
        codex,
        Draft(Provider.CODEX, "开源项目维护用的", "Pro", trouble = Trouble.SIGNED_OUT, from = OFFICE, readings = listOf(one(Provider.CODEX, WindowKind.WEEK, 40.0, 50.hours, 7.hours))),
        Draft(Provider.GROK, plan = "Pro", readings = listOf(one(Provider.GROK, WindowKind.WEEK, 42.5, 160.hours))),
        Draft(Provider.COPILOT, readings = listOf(one(Provider.COPILOT, WindowKind.MONTH, 100.0, 740.hours).copy(used = 300.0, limit = 300.0, unit = "requests"))),
        kiro,
        Draft(Provider.MINIMAX, readings = listOf(one(Provider.MINIMAX, WindowKind.FIVE_HOUR, 40.0, 130.minutes), one(Provider.MINIMAX, WindowKind.WEEK, 12.0, 120.hours))),
    ), keys = listOf(Provider.MOONSHOT, Provider.SILICONFLOW, Provider.OPENROUTER, Provider.DEEPSEEK))

    /** 提醒都打开、夜里不打扰，周末不分额度。 */
    val careful: Snapshot = Snapshot(solo.settings.copy(line = 20, today = true, quiet = true, workdays = true, floors = mapOf("OPENROUTER/" to 5.0)), solo.ledger, solo.feeds)

    /** 今天的份额用完了的，和快重置了还剩很多的。 */
    val spent: Snapshot = run {
        val book = Book()
        fun add(p: Provider, vararg readings: Reading) = KeyAccount(Tracked("spent$p", p).also { book.put(it); book.record(it.id, readings.toList()) })
        val mine = listOf(
            add(Provider.GLM, one(Provider.GLM, WindowKind.FIVE_HOUR, 20.0, 150.minutes), one(Provider.GLM, WindowKind.WEEK, 24.0, 90.hours, 17.hours), one(Provider.GLM, WindowKind.WEEK, 45.0, 90.hours)),
            add(Provider.KIMI_CODE, one(Provider.KIMI_CODE, WindowKind.FIVE_HOUR, 5.0, 190.minutes), one(Provider.KIMI_CODE, WindowKind.MONTH, 36.0, 50.hours, 17.hours), one(Provider.KIMI_CODE, WindowKind.MONTH, 38.0, 50.hours)),
        )
        Snapshot.of(Settings(keys = mine), mapOf(Snapshot.PHONE to book))
    }

    /** 首页卡片要看的几种：只有一家、五家、十家，还有各种不顺的。 */
    private fun pile(vararg accounts: Triple<Provider, String?, List<Reading>>, bad: Map<Provider, Trouble> = emptyMap(), edit: (Settings) -> Settings = { it }): Snapshot {
        val book = Book()
        val mine = accounts.map { (p, name, readings) ->
            val t = Tracked("pile$p${name.orEmpty()}", p, name, trouble = bad[p]).also { book.put(it); book.record(it.id, readings) }
            KeyAccount(t, tier = if (p == Provider.COPILOT) Tier.PRO else null, refused = if (bad[p] == Trouble.BAD_KEY) 2 else 0)
        }
        val purse = mine.fold(Purse()) { purse, k -> book.data.readings.filter { it.account == k.tracked.id && it.balance != null }.map { it.of(k.tracked.provider) }.sortedBy { it.observedAt }.zipWithNext().fold(purse) { p, (a, b) -> p.note(k.tracked.id, listOf(a), listOf(b), zone) } }
        return Snapshot.of(edit(Settings(keys = mine)), mapOf(Snapshot.PHONE to book), purse = purse)
    }
    private fun cash(p: Provider, unit: String, vararg points: Pair<Int, Double>) = points.map { (h, left) -> Reading(p, WindowKind.BALANCE, now - h.hours - 1.minutes, Source.OFFICIAL_API, balance = left, unit = unit) }
    private val minimax = Triple(Provider.MINIMAX, null as String?, listOf(8.0 to 150, 21.0 to 110, 34.0 to 60, 52.0 to 25, 61.0 to 1).map { (used, ago) -> one(Provider.MINIMAX, WindowKind.FIVE_HOUR, used, 130.minutes, ago.minutes) } + one(Provider.MINIMAX, WindowKind.WEEK, 24.0, 90.hours, 17.hours) + one(Provider.MINIMAX, WindowKind.WEEK, 32.0, 90.hours))
    private fun glm(name: String? = null, used: Double = 31.0) = Triple(Provider.GLM, name, listOf(one(Provider.GLM, WindowKind.FIVE_HOUR, 12.0, 150.minutes), one(Provider.GLM, WindowKind.WEEK, used - 6, 90.hours, 17.hours), one(Provider.GLM, WindowKind.WEEK, used, 90.hours)))
    private val copilot = Triple(Provider.COPILOT, null as String?, listOf(380.0 to 17.hours, 412.0 to 1.minutes).map { (used, ago) -> one(Provider.COPILOT, WindowKind.MONTH, 0.0, 30.days, ago).copy(usedPercent = null, used = used, limit = 1500.0, unit = "credits") })
    private val deepseek = Triple(Provider.DEEPSEEK, null as String?, cash(Provider.DEEPSEEK, "CNY", 168 to 51.2, 140 to 48.9, 120 to 47.0, 96 to 44.1, 70 to 42.6, 48 to 40.2, 24 to 38.5, 5 to 37.4, 0 to 36.8))
    private val router = Triple(Provider.OPENROUTER, null as String?, cash(Provider.OPENROUTER, "USD", 150 to 30.0, 100 to 24.1, 52 to 11.0, 20 to 5.2, 0 to 3.1))
    private val kimi = Triple(Provider.KIMI_CODE, null as String?, listOf(one(Provider.KIMI_CODE, WindowKind.FIVE_HOUR, 25.0, 190.minutes), one(Provider.KIMI_CODE, WindowKind.MONTH, 48.0, 20.days, 20.hours), one(Provider.KIMI_CODE, WindowKind.MONTH, 50.0, 20.days)))
    val front1: Snapshot = pile(minimax)
    val front1calm: Snapshot = pile(glm())
    val front1money: Snapshot = pile(deepseek)
    val front5: Snapshot = pile(minimax, glm(), copilot, deepseek, router)
    val front4: Snapshot = pile(glm(), kimi, copilot, deepseek)
    private val ten = arrayOf(
        minimax, glm(), kimi, copilot, deepseek, router,
        Triple(Provider.MIMO, null as String?, listOf(13.0 to 140, 15.0 to 0).map { (used, ago) -> one(Provider.MIMO, WindowKind.MONTH, 0.0, 263.days, ago.hours + 1.minutes).copy(usedPercent = null, used = used * 1e5, limit = 1e7, unit = "credits") }),
        Triple(Provider.OLLAMA, null as String?, listOf(one(Provider.OLLAMA, WindowKind.MONTH, 100.0, 9.days))),
        Triple(Provider.MOONSHOT, null as String?, cash(Provider.MOONSHOT, "CNY", 160 to 120.0, 90 to 118.2, 40 to 116.4, 0 to 115.9)),
        Triple(Provider.SILICONFLOW, null as String?, cash(Provider.SILICONFLOW, "USD", 30 to 9.2, 5 to 8.4)),
    )
    val front10: Snapshot = pile(*ten, bad = mapOf(Provider.SILICONFLOW to Trouble.BAD_KEY))
    /** 名字很长、读不到、遮住余额、金额很长，都凑在一起。 */
    val frontHard: Snapshot = pile(
        minimax.copy(second = "公司给团队买的那一份"), glm(), glm("开源项目维护用的第二个账号", 96.0), copilot.copy(third = copilot.third.map { it.copy(observedAt = it.observedAt - 5.hours) }),
        Triple(Provider.MOONSHOT, "公司中转", cash(Provider.MOONSHOT, "CNY", 120 to 128800.0, 60 to 126000.0, 0 to 123456.78)), deepseek, Triple(Provider.DEEPINFRA, null as String?, emptyList()),
        Triple(Provider.SILICONFLOW, null as String?, cash(Provider.SILICONFLOW, "USD", 30 to 9.2, 5 to 8.4)),
        bad = mapOf(Provider.SILICONFLOW to Trouble.BAD_KEY, Provider.COPILOT to Trouble.FAILED),
    )
    val frontVeil: Snapshot = front5.with(front5.settings.copy(veil = true))
    /** 填过到期日的：Copilot 3 天后自动续，MiniMax 明天到，GLM 已经过了，DeepSeek 还早。 */
    val frontDue: Snapshot = now.toLocalDateTime(zone).date.let { today ->
        front5.with(front5.settings.copy(renewals = mapOf(
            "COPILOT/" to Renewal(today.plus(3, DateTimeUnit.DAY).minus(2, DateTimeUnit.MONTH), Renewal.Every.MONTH, 3, today.minus(60, DateTimeUnit.DAY)),
            "MINIMAX/" to Renewal(today.plus(1, DateTimeUnit.DAY), Renewal.Every.ONCE, 1, today.minus(9, DateTimeUnit.DAY)),
            "GLM/" to Renewal(today.minus(2, DateTimeUnit.DAY), Renewal.Every.ONCE, 3, today.minus(9, DateTimeUnit.DAY)),
            "DEEPSEEK/" to Renewal(today.plus(200, DateTimeUnit.DAY), Renewal.Every.YEAR, 7, today),
        )))
    }

    val calls: List<Pair<Snapshot, Call>> = listOf(
        home to Call.Line(Account(Provider.CLAUDE_CODE), WindowKind.FIVE_HOUR, now + 85.minutes),
        spent to Call.Spare(Account(Provider.KIMI_CODE), WindowKind.MONTH, 62, now + 50.hours),
        spent to Call.Today(Account(Provider.GLM), spent.portion(Account(Provider.GLM), now, zone)!!),
        solo to Call.Money(Account(Provider.OPENROUTER), 3.1, "USD", 5.0, 17.hours),
        solo to Call.Money(Account(Provider.DEEPSEEK), 8.4, "CNY", 10.0, null),
        plans to Call.Dead(Account(Provider.DEEPSEEK)),
        frontDue to Call.Plan(Account(Provider.COPILOT), now.toLocalDateTime(zone).date.plus(3, DateTimeUnit.DAY), true),
        frontDue to Call.Plan(Account(Provider.MINIMAX), now.toLocalDateTime(zone).date.plus(1, DateTimeUnit.DAY), false),
    )

    /** 网页登录的 Kilo：还有几天到期的，和已经到期的。 */
    private fun kilo(dead: Boolean): Snapshot {
        val book = Book()
        val t = Tracked("kilo", Provider.KILO, trouble = if (dead) Trouble.BAD_KEY else null).also { book.put(it) }
        book.record(t.id, listOf(170 to 30.2, 120 to 26.0, 60 to 19.4, 20 to 14.1, 0 to 12.5).map { (h, left) -> Reading(Provider.KILO, WindowKind.BALANCE, now - h.hours - if (dead) 30.hours else 1.minutes, Source.OFFICIAL_API, balance = left, unit = "USD") })
        return Snapshot.of(Settings(keys = listOf(KeyAccount(t, signedAt = now - if (dead) 91.days else 85.days, refused = if (dead) 2 else 0))), mapOf(Snapshot.PHONE to book))
    }
    val signed = kilo(false)
    /** 余额遮住，也锁着。 */
    val veiled: Snapshot = solo.with(solo.settings.copy(veil = true, lock = true))
    val signedOut = kilo(true)

    /** 30 天的走势：MiniMax 的每周额度用了又重置，Copilot 一个月慢慢用完，余额充过一次值。 */
    val past: List<Reading> = (0..30 * 12).map { now - (it * 2).hours - 1.minutes }.reversed().flatMap { at ->
        val ago = (now - at) / 1.days
        val week = ((34.2 - ago) % 7) / 7
        val spent = (30 - ago) * 1.35
        listOf(
            Reading(Provider.MINIMAX, WindowKind.WEEK, at, Source.OFFICIAL_API, usedPercent = (week * (60 + (ago.toInt() / 7) * 9)).coerceAtMost(100.0), resetsAt = at + ((1 - week) * 7).days),
            Reading(Provider.COPILOT, WindowKind.MONTH, at, Source.OFFICIAL_API, usedPercent = if (ago < 1) 28 * (1 - ago) else ((31 - ago) / 31 * 92), resetsAt = if (ago < 1) now + 30.days else now - 1.days),
            Reading(Provider.DEEPSEEK, WindowKind.BALANCE, at, Source.OFFICIAL_API, balance = if (ago > 14) 44 - spent else 77.3 - spent, unit = "CNY"),
        )
    }

    val visits: List<Visit> = (0 until 40).flatMap { i ->
        listOf("api.github.com", "api.minimax.cn", "api.deepseek.com", "openrouter.ai").mapIndexed { k, host -> Visit(now - (i * 5).minutes - k.seconds, host, if (i == 2 && k == 1) 0 else if (i == 7 && k == 3) 429 else 200) }
    }
}
