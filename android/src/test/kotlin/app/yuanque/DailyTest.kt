package app.yuanque

import app.yuanque.data.Call
import app.yuanque.data.Calls
import app.yuanque.data.KeyAccount
import app.yuanque.data.Portion
import app.yuanque.data.Settings
import app.yuanque.data.Shelf
import app.yuanque.data.Snapshot
import app.yuanque.data.Visit
import app.yuanque.data.Visits
import app.yuanque.data.hushed
import app.yuliang.forecast.Alert
import app.yuliang.forecast.AlertEngine
import app.yuliang.model.Account
import app.yuliang.model.Book
import app.yuliang.model.Provider
import app.yuliang.model.Reading
import app.yuliang.model.Source
import app.yuliang.model.Tracked
import app.yuliang.model.Trouble
import app.yuliang.model.WindowKind
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** 每天的份额、手机自己多出来的几种提醒、联网记录，和服务列表。 */
class DailyTest {
    private val zone = TimeZone.of("Asia/Singapore")
    /** 新加坡的几月几日几点。2027-01-04 是周一。 */
    private fun at(day: Int, hour: Int, minute: Int = 0) = Instant.parse("2027-01-${"%02d".format(day)}T${"%02d".format(hour)}:${"%02d".format(minute)}:00+08:00")
    private fun week(seen: Instant, used: Double, reset: Instant, kind: WindowKind = WindowKind.WEEK) = Reading(Provider.GLM, kind, seen, Source.OFFICIAL_API, usedPercent = used, resetsAt = reset)
    private fun Portion?.round() = this?.let { Triple(Math.round(it.share * 10) / 10.0, Math.round(it.spent * 10) / 10.0, it.rest) }

    /** 昨晚剩 70，离重置还有整整 5 天：今天分到 14，用掉 4。今天用超了，明天就少分。 */
    @Test fun portion() {
        val reset = at(9, 0)
        val some = listOf(week(at(3, 20), 30.0, reset), week(at(4, 9), 31.0, reset), week(at(4, 15), 34.0, reset))
        assertEquals(Triple(14.0, 4.0, false), Portion.of(some, at(4, 15), zone = zone).round())
        // 还没重置的最后一天，全给今天
        assertEquals(Triple(70.0, 4.0, false), Portion.of(some.map { it.copy(resetsAt = at(4, 22)) }, at(4, 15), zone = zone).round())
        val more = some + week(at(4, 23), 50.0, reset) + week(at(5, 8), 50.0, reset)
        assertEquals(true, Portion.of(more.dropLast(1), at(4, 23), zone = zone)!!.over)
        assertEquals(Triple(12.5, 0.0, false), Portion.of(more, at(5, 8), zone = zone).round())
    }

    /** 昨晚没读到的，从今天第一次读到的算起；今天才重置的，从满额算起，只分到明天零点前的那几个小时。 */
    @Test fun portionStarts() {
        val reset = at(9, 0)
        assertEquals(Triple(13.0, 2.0, false), Portion.of(listOf(week(at(2, 9), 10.0, reset), week(at(4, 9), 35.0, reset), week(at(4, 12), 37.0, reset)), at(4, 12), zone = zone).round())
        // 中午 12 点重置，7 天里今天占半天：100 * 12 / 168
        val fresh = listOf(week(at(4, 11), 80.0, at(4, 12)), week(at(4, 12, 20), 1.0, at(11, 12)), week(at(4, 14), 3.0, at(11, 12)))
        assertEquals(Triple(7.1, 3.0, false), Portion.of(fresh, at(4, 14), zone = zone).round())
    }

    /** 只算工作日：周一到周五分，周末不分；重置前只剩周末了，就照平常分。 */
    @Test fun portionWorkdays() {
        val reset = at(11, 0)
        val some = listOf(week(at(3, 22), 50.0, reset), week(at(4, 15), 52.0, reset))
        assertEquals(Triple(10.0, 2.0, false), Portion.of(some, at(4, 15), workdays = true, zone = zone).round())
        val saturday = listOf(week(at(8, 22), 60.0, reset), week(at(9, 15), 61.0, reset))
        assertEquals(Triple(20.0, 1.0, false), Portion.of(saturday, at(9, 15), workdays = true, zone = zone).round())
        val off = Portion.of(saturday.map { it.copy(resetsAt = at(13, 0)) }, at(9, 15), workdays = true, zone = zone)!!
        assertTrue(off.rest && !off.over)
    }

    /** 5 小时的、没有重置时间的、已经用完了的、还没开始用的，都不分。 */
    @Test fun noPortion() {
        val reset = at(9, 0)
        assertNull(Portion.of(emptyList(), at(4, 15), zone = zone))
        assertNull(Portion.of(listOf(week(at(4, 9), 30.0, at(4, 18), WindowKind.FIVE_HOUR)), at(4, 15), zone = zone))
        assertNull(Portion.of(listOf(week(at(4, 9), 30.0, reset).copy(resetsAt = null)), at(4, 15), zone = zone))
        assertNull(Portion.of(listOf(week(at(3, 23), 100.0, reset), week(at(4, 9), 100.0, reset)), at(4, 15), zone = zone))
        assertNull(Portion.of(listOf(week(at(4, 9), 0.0, at(11, 9))), at(4, 9), zone = zone))
    }

    private fun shot(readings: List<Reading>, settings: Settings = Settings(), trouble: Trouble? = null, refused: Int = 0): Snapshot {
        val p = readings.first().provider
        val book = Book()
        val one = Tracked("one", p, trouble = trouble).also { book.put(it); book.record(it.id, readings) }
        return Snapshot.of(settings.copy(keys = listOf(KeyAccount(one, refused = refused))), mapOf(Snapshot.PHONE to book))
    }

    private fun Snapshot.calls(now: Instant, told: Map<String, Instant> = emptyMap(), near: List<Alert> = emptyList()) = Calls.evaluate(this, overview(now), near, told, now, zone)
    private val glm = Account(Provider.GLM)

    /** 到了自己定的线只说一次；共用的规则已经说过的、只剩 5% 的，这里不重复。 */
    @Test fun line() {
        val now = at(4, 15)
        fun five(used: Double, reset: Instant = now + 2.hours) = listOf(week(now - 90.minutes, used - 8, reset, WindowKind.FIVE_HOUR), week(now, used, reset, WindowKind.FIVE_HOUR))
        val own = Settings(line = 20)
        assertEquals(0, shot(five(85.0)).calls(now).second.size)
        assertEquals(0, shot(five(75.0), own).calls(now).second.size)
        val (told, first) = shot(five(85.0), own).calls(now)
        assertEquals(listOf<Call>(Call.Line(glm, WindowKind.FIVE_HOUR, now + 2.hours)), first)
        // 重置时间抖几分钟还是同一个窗口；到了下一个窗口再说
        assertEquals(0, shot(five(88.0, now + 2.hours + 3.minutes), own).calls(now, told).second.size)
        assertEquals(1, shot(five(88.0, now + 5.hours), own).calls(now, told).second.size)
        assertEquals(0, shot(five(96.0), own).calls(now).second.size)
        assertEquals(0, shot(five(85.0), own).calls(now, near = listOf(Alert(Provider.GLM, WindowKind.FIVE_HOUR, AlertEngine.SOON, null))).second.size)
    }

    /** 一天内重置还剩一半：白天说一次，夜里等到早上。 */
    @Test fun spare() {
        fun s(now: Instant, reset: Instant = at(5, 12)) = shot(listOf(week(now - 30.hours, 48.0, reset), week(now, 50.0, reset)))
        val noon = at(4, 15)
        val (told, some) = s(noon).calls(noon)
        assertEquals(listOf<Call>(Call.Spare(glm, WindowKind.WEEK, 50, at(5, 12))), some)
        assertEquals(0, s(noon + 1.hours).calls(noon + 1.hours, told).second.size)
        assertEquals(0, s(at(4, 23)).calls(at(4, 23)).second.size)
        assertEquals(0, s(noon, at(7, 12)).calls(noon).second.size)
    }

    /** 今天的份额用完说一次，第二天重新算。 */
    @Test fun today() {
        val reset = at(9, 0)
        val some = listOf(week(at(3, 20), 30.0, reset), week(at(4, 15), 45.0, reset))
        val (told, calls) = shot(some).calls(at(4, 15))
        assertEquals(listOf(glm), calls.filterIsInstance<Call.Today>().map { it.account })
        assertEquals(0, shot(some).calls(at(4, 16), told).second.size)
        val next = some + week(at(4, 22), 45.0, reset) + week(at(5, 10), 60.0, reset)
        assertEquals(1, shot(next).calls(at(5, 10), told).second.filterIsInstance<Call.Today>().size)
    }

    /** 余额低于自己定的数，或者照现在的花法不够三天；充了值再低下去才再说。 */
    @Test fun money() {
        val now = at(4, 15)
        fun left(vararg points: Pair<Duration, Double>) = points.map { (ago, sum) -> Reading(Provider.DEEPSEEK, WindowKind.BALANCE, now - ago, Source.OFFICIAL_API, balance = sum, unit = "CNY") }
        val own = Settings(floors = mapOf("DEEPSEEK/" to 10.0))
        assertEquals(0, shot(left(Duration.ZERO to 12.0), own).calls(now).second.size)
        val (told, some) = shot(left(Duration.ZERO to 9.5), own).calls(now)
        assertEquals(listOf<Call>(Call.Money(Account(Provider.DEEPSEEK), 9.5, "CNY", 10.0, null)), some)
        assertEquals(0, shot(left(Duration.ZERO to 9.0), own).calls(now, told).second.size)
        // 只多了一点点不算充过值
        assertTrue(shot(left(Duration.ZERO to 10.5), own).calls(now, told).first.isNotEmpty())
        val after = shot(left(Duration.ZERO to 50.0), own).calls(now, told).first
        assertEquals(1, shot(left(Duration.ZERO to 8.0), own).calls(now, after).second.size)
        // 一天花 20，只剩 30
        val quick = shot(left(48.hours to 70.0, 24.hours to 50.0, Duration.ZERO to 30.0)).calls(now).second.single() as Call.Money
        assertTrue(quick.floor == null && quick.lasts!! < 2.days)
    }

    @Test fun switches() {
        val line = Call.Line(glm, WindowKind.WEEK, null)
        val back = Call.Near(Alert(Provider.GLM, WindowKind.WEEK, AlertEngine.BACK, null))
        val spare = Call.Spare(glm, WindowKind.WEEK, 50, at(5, 12))
        val today = Call.Today(glm, Portion(WindowKind.WEEK, 10.0, 11.0))
        val money = Call.Money(glm, 1.0, "CNY", null, null)
        fun on(s: Settings) = listOf(line, back, spare, today, money).map { Calls.wanted(it, s) }
        // 今天的份额要自己打开，别的默认就有
        assertEquals(listOf(true, true, true, false, true), on(Settings()))
        assertEquals(listOf(false, false, false, true, false), on(Settings(alerts = false, back = false, spare = false, today = true, money = false)))
        assertEquals(List(5) { false }, on(Settings(today = true, muted = setOf(glm.key()))))
    }

    private fun Account.key() = "$provider/${name.orEmpty()}"

    @Test fun quiet() {
        fun hours(s: Settings) = (0..23).filter { s.hushed(at(4, it), zone) }
        assertEquals(emptyList<Int>(), hours(Settings()))
        assertEquals((0..7) + listOf(23), hours(Settings(quiet = true)))
        assertEquals(listOf(13, 14), hours(Settings(quiet = true, quietFrom = 13, quietTo = 15)))
    }

    /** 留 7 天，关掉再开还在，坏掉的一行跳过。 */
    @Test fun visits() {
        val file = Files.createTempDirectory("visits").resolve("visits.log").toFile()
        var now = at(1, 9)
        fun open() = Visits(file) { now }
        open().add("api.deepseek.com", 200)
        now = at(7, 9)
        open().run { add("openrouter.ai", 0); add("openrouter.ai", 429) }
        assertEquals(listOf(Visit(now, "openrouter.ai", 429), Visit(now, "openrouter.ai", 0), Visit(at(1, 9), "api.deepseek.com", 200)), open().all())
        now = at(8, 10)
        assertEquals(2, open().all().size)
        assertEquals(2, file.readLines().size)
    }

    @Test fun sites() {
        assertEquals("https://relay.example.com", Shelf.site(" relay.example.com/v1/chat "))
        assertEquals("https://relay.example.com:8443", Shelf.site("HTTPS://Relay.Example.com:8443?a=b"))
        // 家里自己搭的可以不加密，公网上的不行
        assertEquals("http://192.168.1.5:3000", Shelf.site("http://192.168.1.5:3000/"))
        for (bad in listOf("", "   ", "中转站", "http://relay.example.com", "https://me:pw@relay.example.com", "ftp://relay.example.com", "sk-abcdef")) assertNull(bad, Shelf.site(bad))
    }

    /** 二十一家，每家都有网页可以去拿 Key，只有中转站的网址要自己填。 */
    @Test fun shelf() {
        assertEquals(21, Shelf.all.size)
        for (g in Shelf.all) for (c in g.counters) if (g.provider == Provider.NEW_API) assertEquals("" to "", c.host to c.page) else {
            assertTrue(c.page.startsWith("https://") && "/" !in c.host && "." in c.host)
        }
    }
}
