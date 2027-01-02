package app.yuanque

import app.yuanque.data.Hub
import app.yuanque.data.KeyResult
import app.yuanque.data.Past
import app.yuanque.data.Phone
import app.yuanque.data.Store
import app.yuanque.data.Table
import app.yuanque.data.Vault
import app.yuanque.view.Maker
import app.yuanque.view.Range
import app.yuliang.model.Account
import app.yuliang.model.Provider
import app.yuliang.model.Reading
import app.yuliang.model.Source
import app.yuliang.model.WindowKind
import app.yuliang.parse.Region
import app.yuliang.words.Wording
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.runBlocking
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/** 走势的存档、按 7 天和 30 天看，还有导出的表格。 */
class PastTest {
    private val dir = Files.createTempDirectory("past").toFile()
    private val now = Fakes.now
    private val zh = Wording.ZH
    private val maker = Maker(zh, Fakes.zone)

    @After fun clean() { dir.deleteRecursively() }

    private fun week(ago: Duration, used: Double, name: String? = null) = Reading(Provider.GLM, WindowKind.WEEK, now - ago, Source.OFFICIAL_API, usedPercent = used, resetsAt = now + 3.days, account = name)
    private fun money(ago: Duration, left: Double) = Reading(Provider.DEEPSEEK, WindowKind.BALANCE, now - ago, Source.OFFICIAL_API, balance = left, unit = "CNY")

    /** 最近的每小时留一条，更早的每天留一条，一年多以前的不留。 */
    @Test fun thinned() {
        val recent = (0 until 180).map { week(2.days + it.minutes, 50.0) }
        val old = (0 until 72).map { week(60.days + it.hours, 50.0) }
        val kept = Past.thin(recent + old + week(500.days, 1.0), now)
        assertTrue(kept.count { it.observedAt > now - 35.days } in 3..4)
        assertTrue(kept.count { it.observedAt < now - 35.days } in 3..4)
        assertTrue(kept.none { it.observedAt < now - 400.days })
        assertEquals(kept.sortedBy { it.observedAt }, kept)
    }

    /** 写下去再读出来是一样的，移除账户后只少这一个。 */
    @Test fun kept() {
        val past = Past(File(dir, "past.tsv"))
        assertEquals(emptyList<Reading>(), past.all())
        past.add(listOf(money(50.hours, 36.8), week(49.hours, 12.5, "公司\t一号")), now)
        past.add(listOf(week(48.hours, 20.0)), now)
        val all = past.all()
        assertEquals(listOf(null, 12.5, 20.0), all.map { it.usedPercent })
        assertEquals(36.8 to "CNY", all[0].balance!! to all[0].unit)
        assertEquals(Account(Provider.GLM, "公司 一号") to now + 3.days, all[1].owner to all[1].resetsAt)
        past.drop(Account(Provider.GLM))
        assertEquals(listOf(Provider.DEEPSEEK, Provider.GLM), past.all().map { it.provider })
        File(dir, "past.tsv").appendText("半行坏的\n1\tNOPE\t\tWEEK\t\t\t\t\n")
        assertEquals(2, past.all().size)
    }

    /** 每天存一次档，和手头那本账接起来不缺也不重。文件里没有 Key。 */
    @Test fun archived(): Unit = runBlocking {
        var at = now
        var left = 400.0
        val plain = object : Vault { override fun seal(text: String) = text.reversed(); override fun open(sealed: String?) = sealed?.reversed() }
        val phone = object : Phone { override val name = "手机"; override val online = true; override fun allows(address: String) = true }
        val hub = Hub(Store(dir, plain), HttpClient(OkHttp) { engine { addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("").body("""{"is_available":true,"balance_infos":[{"currency":"CNY","total_balance":"$left"}]}""".toResponseBody()).build()
        } } }, phone) { at }
        assertEquals(KeyResult.Saved, hub.saveKey(Provider.DEEPSEEK, Region.CHINA, null, null, "sk-secret-1", null))
        repeat(20 * 4) { at += 6.hours; left -= 1; hub.sync() }
        val all = hub.past()
        assertEquals(81, all.size)
        assertEquals(400.0 to 320.0, all.first().balance!! to all.last().balance!!)
        assertEquals(all.map { it.observedAt }.distinct(), all.map { it.observedAt })
        assertTrue(File(dir, "past.tsv").length() > 0 && "secret" !in File(dir, "past.tsv").readText())
        hub.removeKey(Account(Provider.DEEPSEEK))
        assertEquals(emptyList<Reading>(), hub.past())
    }

    @Test fun spans() {
        val day = maker.detail(Fakes.home, "CLAUDE_CODE/", now)
        assertEquals(listOf("12 小时", "7 天", "30 天") to 0, day.spans to day.span)
        // 拉长了看的是每周的额度，不是一天重置几次的那个
        val seven = maker.detail(Fakes.home, "CLAUDE_CODE/", now, 1)
        assertEquals("每周额度" to 1, seven.trendTitle to seven.span)
        val past = (1..29).map { week(it.days, 80.0 - it) }
        val month = maker.detail(Fakes.plans, "GLM/", now, 2, past)
        assertNotNull(month.trend)
        assertTrue(month.marks.size in 3..5)
        assertEquals(listOf("7 天", "30 天"), maker.detail(Fakes.solo, "COPILOT/", now).spans)
        assertNull(maker.detail(Fakes.plans, "GLM/", now, 2, listOf(money(1.hours, 1.0))).trend)

        val purse = maker.detail(Fakes.solo, "DEEPSEEK/", now, 1, (0..28).map { money(it.days, 20.0 + it) })
        assertEquals("余额" to 1, purse.trendTitle to purse.span)
        assertTrue(purse.spoken.contains("48") && purse.trend!!.points.first().first < 0.1f)
    }

    @Test fun usage() {
        assertEquals("5 小时额度，过去 12 小时", maker.usage(Fakes.home, Range.TODAY, now).trendTitle)
        assertEquals("每周、每月额度，过去 7 天", maker.usage(Fakes.home, Range.WEEK, now).trendTitle)
        assertEquals("每周额度，过去 30 天", maker.usage(Fakes.plans, Range.MONTH, now, (1..29).map { week(it.days, 80.0 - it) }).trendTitle)
        assertTrue(maker.usage(Fakes.solo, Range.WEEK, now).exports && !maker.usage(Fakes.example, Range.WEEK, now).exports)
    }

    @Test fun table() {
        val text = Table(zh, Fakes.zone).of(listOf(week(1.hours, 12.345, "=SUM(1,2)"), week(1.hours, 30.0, "甲\"乙"), money(2.hours, 36.80)))
        assertEquals('\uFEFF', text.first())
        assertEquals(
            listOf(
                "时间,服务,名字,额度,还剩（%）,余额,单位,重置时间",
                "2027-01-01 15:38,智谱 GLM,\"'=SUM(1,2)\",每周额度,87.66,,,2027-01-04 16:38",
                "2027-01-01 15:38,智谱 GLM,\"甲\"\"乙\",每周额度,70,,,2027-01-04 16:38",
                "2027-01-01 14:38,DeepSeek,,余额,,36.8,CNY,",
            ),
            text.drop(1).trimEnd().split("\r\n"),
        )
        assertTrue(Table(Wording.EN, Fakes.zone).of(emptyList()).drop(1).startsWith("Time,Service,Name,"))
    }
}
