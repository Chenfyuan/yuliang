package app.yuanque

import app.yuanque.data.Call
import app.yuanque.data.Calls
import app.yuanque.data.Renewal
import app.yuanque.data.Renewal.Every
import app.yuanque.data.Settings
import app.yuanque.data.Snapshot
import app.yuanque.data.hushed
import app.yuanque.view.Maker
import app.yuanque.view.Mood
import app.yuanque.view.Telling
import app.yuliang.model.Account
import app.yuliang.model.Provider
import app.yuliang.words.Wording
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant

/** 套餐到期：下一次是哪天，哪天说，怎么说；还有首页和小组件共用的“最急的那家”。 */
class RenewalTest {
    private val zone = TimeZone.of("Asia/Singapore")
    private fun day(text: String) = LocalDate.parse(text)
    private fun at(day: String, hour: Int) = Instant.parse("${day}T${"%02d".format(hour)}:00:00+08:00")

    @Test fun next() {
        fun next(date: String, every: Every, today: String) = Renewal(day(date), every).next(day(today)).toString()
        assertEquals("2027-01-10", next("2027-01-10", Every.ONCE, "2027-03-01"))
        assertEquals("2027-01-10", next("2027-01-10", Every.MONTH, "2027-01-10"))
        assertEquals("2027-02-10", next("2027-01-10", Every.MONTH, "2027-01-11"))
        // 31 号续的：二月是月底那天，三月又回到 31 号
        assertEquals("2027-02-28", next("2027-01-31", Every.MONTH, "2027-02-01"))
        assertEquals("2027-03-31", next("2027-01-31", Every.MONTH, "2027-03-01"))
        assertEquals("2028-02-29", next("2024-02-29", Every.YEAR, "2027-03-01"))
        assertEquals("2027-02-28", next("2024-02-29", Every.YEAR, "2026-12-31"))
        // 每一天都要落在今天或以后，而且不会跳过一期
        for (i in 0..800) { val today = LocalDate.fromEpochDays(day("2027-01-31").toEpochDays() + i); val n = Renewal(day("2026-12-31"), Every.MONTH).next(today); assertTrue("$today $n", n >= today && n.toEpochDays() - today.toEpochDays() <= 31) }
    }

    @Test fun reminds() {
        fun call(date: String, ahead: Int?, today: String, since: String? = null, every: Every = Every.ONCE) = Renewal(day(date), every, ahead, since?.let(::day)).call(day(today))?.toString()
        assertEquals("2027-01-07", call("2027-01-10", 3, "2027-01-01"))
        assertEquals("2027-01-10", call("2027-01-10", 0, "2027-01-01"))
        assertNull(call("2027-01-10", null, "2027-01-01"))
        assertNull(call("2027-01-10", 3, "2027-01-11"))
        // 填的时候已经进了提醒的那几天：当天不响，第二天再说；今天填今天就到的不说
        assertEquals("2027-01-09", call("2027-01-10", 3, "2027-01-08", since = "2027-01-08"))
        assertEquals("2027-01-10", call("2027-01-10", 7, "2027-01-09", since = "2027-01-09"))
        assertNull(call("2027-01-10", 3, "2027-01-10", since = "2027-01-10"))
        assertEquals("2027-02-07", call("2027-01-10", 3, "2027-01-11", since = "2027-01-01", every = Every.MONTH))
    }

    private fun shot(r: Renewal, edit: (Settings) -> Settings = { it }): Snapshot = Fakes.front5.with(edit(Fakes.front5.settings.copy(renewals = mapOf("COPILOT/" to r))))
    private fun calls(s: Snapshot, now: Instant, told: Map<String, Instant> = emptyMap()) = Calls.evaluate(s, s.overview(now), emptyList(), told, now, zone).let { (t, c) -> t to c.filterIsInstance<Call.Plan>() }

    /** 九点以后说一次，下个月再说；夜里不打扰的时段不说。账户藏起来、关了提醒也说。 */
    @Test fun once() {
        val s = shot(Renewal(day("2027-01-10"), Every.MONTH, 3))
        assertEquals(0, calls(s, at("2027-01-07", 8)).second.size)
        val (told, first) = calls(s, at("2027-01-07", 9))
        assertEquals(listOf(Call.Plan(Account(Provider.COPILOT), day("2027-01-10"), true)), first)
        for (d in listOf("2027-01-07", "2027-01-08", "2027-01-10")) assertEquals(0, calls(s, at(d, 15), told).second.size)
        // 手机关了两天，开机后补一次
        assertEquals(1, calls(s, at("2027-01-09", 20)).second.size)
        assertEquals(0, calls(s, at("2027-02-06", 20), told).second.size)
        assertEquals(1, calls(s, at("2027-02-07", 10), told).second.size)
        // 改了日期，算另一件事
        assertEquals(1, calls(shot(Renewal(day("2027-01-09"), Every.ONCE, 3)), at("2027-01-07", 10), told).second.size)
        assertTrue(Calls.wanted(first.single(), Settings(alerts = false, muted = setOf("COPILOT/"), hidden = setOf("COPILOT/"))))
        assertTrue(Settings(quiet = true, quietFrom = 23, quietTo = 10).hushed(at("2027-01-07", 9), zone))
    }

    @Test fun words() {
        fun told(say: Wording, auto: Boolean, now: Instant) = Telling(say, zone).of(Fakes.front5, Call.Plan(Account(Provider.GLM), day("2027-01-10"), auto), now).toList()
        assertEquals(listOf("智谱 GLM 3 天后自动续费", "1 月 10 日是你填的续费日。不想续，就在这之前去取消。"), told(Wording.ZH, true, at("2027-01-07", 9)))
        assertEquals("智谱 GLM 明天到期", told(Wording.ZH, false, at("2027-01-09", 9)).first())
        assertEquals("智谱 GLM 今天自动续费", told(Wording.ZH, true, at("2027-01-10", 9)).first())
        assertEquals(listOf("GLM renews in 3 days", "Jan 10 is the renewal date you set. Cancel before then if you don't want to renew."), told(Wording.EN, true, at("2027-01-07", 9)))
        assertEquals("GLM ends tomorrow", told(Wording.EN, false, at("2027-01-09", 9)).first())
    }

    /** 快到了卡片上写一句，还早的不写；账户页一直写着。 */
    @Test fun shown() {
        val zh = Maker(Wording.ZH, Fakes.zone); val b = zh.board(Fakes.frontDue, Fakes.now)
        assertEquals(mapOf("COPILOT/" to "3 天后续费", "MINIMAX/" to "套餐明天到期"), b.accounts.filter { it.due != null }.associate { it.id to it.due })
        fun line(id: String) = zh.detail(Fakes.frontDue, id, Fakes.now).renewal.line
        assertEquals(listOf("1 月 4 日，每月续", "12 月 30 日已到期", "没填"), listOf(line("COPILOT/"), line("GLM/").removePrefix("2026 年 "), line("OPENROUTER/")))
        assertEquals("Plan renews in 3 days", Maker(Wording.EN, Fakes.zone).board(Fakes.frontDue, Fakes.now).account("COPILOT/")!!.due)
    }

    /** 首页和小组件挑同一家放大卡片：快用完的、用完的，或者只有这一家；都够用时不挑。 */
    @Test fun star() {
        val zh = Maker(Wording.ZH, Fakes.zone)
        assertEquals("MINIMAX/", zh.board(Fakes.front5, Fakes.now).star?.id)
        assertNull(zh.board(Fakes.front4, Fakes.now).star)
        assertEquals("GLM/", zh.board(Fakes.front1calm, Fakes.now).star?.id)
        val ten = zh.board(Fakes.front10, Fakes.now)
        assertEquals(Mood.OUT, ten.accounts.first { it.dead }.mood)
        assertTrue(ten.accounts.all { it.foot.isNotEmpty() })
    }
}
