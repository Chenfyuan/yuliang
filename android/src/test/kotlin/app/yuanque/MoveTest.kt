package app.yuanque

import app.yuanque.data.Backup
import app.yuanque.data.Call
import app.yuanque.data.Gate
import app.yuanque.data.Hub
import app.yuanque.data.KeyResult
import app.yuanque.data.Newer
import app.yuanque.data.Parcel
import app.yuanque.data.Phone
import app.yuanque.data.Renewal
import app.yuanque.data.Restored
import app.yuanque.data.Sealed
import app.yuanque.data.SealedException
import app.yuanque.data.Snapshot
import app.yuanque.data.Store
import app.yuanque.data.Table
import app.yuanque.data.Vault
import app.yuanque.data.Visits
import app.yuanque.data.key
import app.yuanque.data.named
import app.yuanque.ui.moved
import app.yuanque.view.Maker
import app.yuanque.view.Range
import app.yuanque.view.Telling
import app.yuanque.words.A
import app.yuliang.model.Account
import app.yuliang.model.Provider
import app.yuliang.model.WindowKind
import app.yuliang.parse.Region
import app.yuliang.words.Wording
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.runBlocking
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** 换手机、排序、遮住余额、指纹锁和看新版。 */
class MoveTest {
    private var now = Instant.parse("2027-01-01T08:38:00Z")
    private val dir = Files.createTempDirectory("move").toFile()
    private val zh = Maker(Wording.ZH, Fakes.zone)
    private val outside = Maker(Wording.ZH, Fakes.zone, outside = true)
    private val requests = mutableListOf<Request>()
    private var release: () -> Pair<Int, String> = { 404 to """{"message":"Not Found"}""" }
    private var balance = 36.8
    private var wired = true

    @After fun stop() { dir.deleteRecursively() }

    /** 每台手机的安全存储各用各的钥匙，搬过去的密文对方打不开。 */
    private class Mine(private val phone: String) : Vault { override fun seal(text: String) = "$phone:$text"; override fun open(sealed: String?) = sealed?.takeIf { it.startsWith("$phone:") }?.substringAfter(':') }

    private val log = Visits(File(dir, "visits.log")) { now }

    private fun hub(name: String) = Hub(Store(File(dir, name), Mine(name)), HttpClient(OkHttp) {
        named(log)
        engine {
            addInterceptor { chain ->
                requests += chain.request()
                val (code, text) = if (chain.request().url.host == Newer.HOST) release() else 200 to """{"is_available":true,"balance_infos":[{"currency":"CNY","total_balance":"$balance","granted_balance":"0.00","topped_up_balance":"0"}]}"""
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("").body(text.toResponseBody()).build()
            }
        }
    }, object : Phone { override val name = "手机"; override val online get() = wired; override fun allows(address: String) = true }) { now }

    /** 开着时每分钟看一次：没到该问的时候，什么也不动，小组件不用跟着重画。断网、连上时要马上说。 */
    @Test fun nothingNewNothingDrawn(): Unit = runBlocking {
        val hub = hub("calm"); hub.add(null, "sk-1")
        var changes = 0; hub.onChange = { _, _ -> changes++ }; requests.clear()
        repeat(4) { now += 1.minutes; hub.sync(calm = true) }
        assertEquals(0 to 0, changes to requests.size)
        wired = false; now += 10.seconds; hub.sync(calm = true); hub.sync(calm = true)
        assertEquals(1 to true, changes to hub.state.value!!.offline)
        wired = true; hub.sync(calm = true)
        assertEquals(2 to false, changes to hub.state.value!!.offline)
        now += 1.minutes; hub.sync(calm = true)
        assertEquals(3 to 1, changes to requests.size)
    }

    private suspend fun Hub.add(name: String?, key: String) = assertEquals(KeyResult.Saved, saveKey(Provider.DEEPSEEK, Region.CHINA, null, name, key))
    private fun why(block: () -> Unit): Sealed = assertThrows(SealedException::class.java) { block() }.why

    // ---- 加密备份 ----

    /** 自己写的那几行，和系统自带的 PBKDF2 算出来一样；别的平台照功能清单里写的格式也能打开。 */
    @Test fun keyIsStandard() {
        val salt = ByteArray(16) { (it * 7).toByte() }
        for ((word, rounds) in listOf("k7mq-2xwd-9rtp" to 1, "k7mq-2xwd-9rtp" to 4096, "中文也行的密码 é" to 777)) {
            val spec = PBEKeySpec(word.toCharArray(), salt, rounds, 256)
            assertArrayEquals(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, Backup.key(word, salt, rounds).encoded)
        }
    }

    @Test fun toANewPhone(): Unit = runBlocking {
        val old = hub("old")
        old.add(null, "sk-first-secret")
        old.add("公司", "sk-second-secret")
        repeat(30) { now += 8.hours; balance -= 0.5; old.sync(all = true) }
        val a = Account(Provider.DEEPSEEK); val b = Account(Provider.DEEPSEEK, "公司")
        val due = Renewal(LocalDate(2027, 1, 31), Renewal.Every.MONTH, 7)
        old.edit(true) { it.copy(order = listOf(b.key, a.key), floors = mapOf(b.key to 10.0), veil = true, lock = true, line = 20, renewals = mapOf(a.key to due, b.key to due)) }
        assertTrue("有更早的存档", old.past().any { it.observedAt < now - 9.days })

        val text = Backup.seal(old.pack(), "k7mq-2xwd-9rtp", rounds = 1000)
        for (word in listOf("sk-first", "sk-second", "DEEPSEEK", "公司", "order")) assertFalse(word, word in text)
        // 每次的盐和随机数都不一样，同样的内容、同样的密码也看不出来是一样的
        assertNotEquals(text, Backup.seal(old.pack(), "k7mq-2xwd-9rtp", rounds = 1000))

        // 新手机：账户、Key、名字、走势、花了多少和喜好都在；锁不带过去，新手机可能还没设锁屏密码
        val fresh = hub("new")
        assertEquals(Restored(2, 0), fresh.unpack(Backup.open(text, " k7mq-2xwd-9rtp ")))
        val s = fresh.state.value!!
        assertEquals(setOf(a, b), s.settings.keys.mapTo(HashSet()) { it.tracked.account })
        val store = Store(File(dir, "new"), Mine("new"))
        assertEquals(setOf("sk-first-secret", "sk-second-secret"), s.settings.keys.mapTo(HashSet()) { store.key(it.tracked.id) })
        assertEquals(listOf(b.key, a.key) to 20, s.settings.order to s.settings.line)
        assertEquals(listOf(true, false), listOf(s.settings.veil, s.settings.lock))
        assertEquals(10.0, s.settings.floors[b.key])
        assertEquals(mapOf(a.key to due, b.key to due), s.settings.renewals)
        assertEquals(old.past().filter { it.observedAt < now - 9.days }.size, fresh.past().filter { it.observedAt < now - 9.days }.size)
        assertEquals(old.state.value!!.spent(a, "CNY"), s.spent(a, "CNY"))
        // 新的安全存储里重新加密过，不是把旧手机的密文搬过来
        assertTrue(File(dir, "new").listFiles()!!.filter { it.name.startsWith("key-") }.all { it.readText().startsWith("new:") })
        // 马上就能接着查
        requests.clear(); fresh.sync(all = true)
        assertEquals(setOf("Bearer sk-first-secret", "Bearer sk-second-secret"), requests.mapTo(HashSet()) { it.header("Authorization") })

        // 再恢复一次什么都不变；已经有的账户不动，只加没有的
        assertEquals(Restored(0, 2), fresh.unpack(Backup.open(text, "k7mq-2xwd-9rtp")))
        val third = hub("third")
        third.add(null, "sk-newer")
        assertEquals(Restored(1, 1), third.unpack(Backup.open(text, "k7mq-2xwd-9rtp")))
        val mine = third.state.value!!.settings
        assertEquals("sk-newer", Store(File(dir, "third"), Mine("third")).key(mine.keys.first { it.tracked.account == a }.tracked.id))
        assertEquals("用着的手机，喜好不跟着改", 5 to false, mine.line to mine.veil)
        assertEquals(mapOf(b.key to 10.0), mine.floors)
        assertEquals(mapOf(b.key to due), mine.renewals)
        // 移除账户，填过的到期日也一起删
        assertEquals(emptyMap<String, Renewal>(), third.removeKey(b).settings.renewals)
    }

    /** 网页登录的和连着的电脑不带：同一份登录在两台手机上用，会被当成被盗。 */
    @Test fun leftBehind() {
        val s = Fakes.home.settings.portable()
        assertEquals(0 to 0, s.ends.size to s.keys.size)
        val hub = hub("old")
        val parcel = runBlocking { hub.pack() }
        assertEquals(0, parcel.accounts.size)
        val signed = app.yuanque.data.Packed(Fakes.signed.settings.keys.single().copy(signedAt = now), "ticket")
        assertEquals(Restored(0, 1), runBlocking { hub("new").unpack(Parcel(s, listOf(signed))) })
    }

    @Test fun wrongFile() {
        val text = Backup.seal(Parcel(Fakes.solo.settings.portable(), emptyList()), "k7mq-2xwd-9rtp", rounds = 1000)
        assertEquals(Sealed.LOCKED, why { Backup.open(text, "k7mq-2xwd-9rtq") })
        // 动一个字、把遍数改小，都打不开
        val at = text.indexOf("\"data\":\"") + 30
        assertEquals(Sealed.LOCKED, why { Backup.open(text.replaceRange(at, at + 1, if (text[at] == 'A') "B" else "A"), "k7mq-2xwd-9rtp") })
        assertEquals(Sealed.LOCKED, why { Backup.open(text.replace("\"rounds\":1000", "\"rounds\":1"), "k7mq-2xwd-9rtp") })
        assertEquals(Sealed.NEWER, why { Backup.check(text.replace("\"version\":1", "\"version\":2")) })
        assertEquals(Sealed.NEWER, why { Backup.check(text.replace("\"rounds\":1000", "\"rounds\":2000000000")) })
        for (other in listOf("", "{}", "不是备份", """{"format":"别的"}""")) assertEquals(Sealed.STRANGE, why { Backup.check(other) })
        Backup.check(text)
    }

    @Test fun passwords() {
        assertEquals(Backup.Weak.SHORT, Backup.weak("abc12345"))
        assertEquals(Backup.Weak.SHORT, Backup.weak("   abc      "))
        assertEquals(Backup.Weak.PLAIN, Backup.weak("1234567890123"))
        assertEquals(Backup.Weak.PLAIN, Backup.weak("abababababab"))
        assertNull(Backup.weak("一个自己才记得住的长句子"))
        val some = List(200) { Backup.suggest() }
        assertEquals(200, some.toSet().size)
        assertTrue(some.all { Backup.weak(it) == null && Regex("[a-km-np-z2-9]{4}(-[a-km-np-z2-9]{4}){3}").matches(it) })
        // 真用的遍数够多，也真的打得开；全角半角写法不同的同一个密码算一样
        assertTrue(Backup.ROUNDS >= 600_000)
        val text = Backup.seal(Parcel(Fakes.solo.settings.portable(), emptyList()), "ｋ7mq-2xwd-9rtp")
        assertTrue("\"rounds\":${Backup.ROUNDS}" in text)
        assertEquals(0, Backup.open(text, "k7mq-2xwd-9rtp").accounts.size)
    }

    // ---- 排序 ----

    @Test fun sameOrderEverywhere() {
        val base = zh.board(Fakes.home, now)
        val ids = base.accounts.map { it.id }
        assertEquals(listOf("CLAUDE_CODE/", "CODEX/", "KIRO/", "OPENROUTER/", "DEEPSEEK/").toSet(), ids.toSet())
        // 没排过的，和以前一模一样；只排过几个的，别的跟在后面
        val s = Fakes.home.with(Fakes.home.settings.copy(order = listOf("DEEPSEEK/", "KIRO/", "早就移除的/")))
        val b = zh.board(s, now)
        assertEquals(listOf("DEEPSEEK/", "KIRO/") + ids.filter { it != "DEEPSEEK/" && it != "KIRO/" }, b.accounts.map { it.id })
        // 时间轴和小组件里的额度、余额也照这个顺序
        assertEquals("Kiro", b.lanes.first().name)
        assertEquals("KIRO/", b.quotas.first().id)
        assertEquals("DEEPSEEK/", b.money.first().id)
        // 首页先说的还是最急的那件事，和怎么排没关系
        assertEquals(base.head, b.head)
        assertEquals(listOf("c", "a", "b"), listOf("a", "b", "c").moved("c", 0))
        assertEquals(listOf("b", "c", "a"), listOf("a", "b", "c").moved("a", 9))
        assertEquals(listOf("a", "b"), listOf("a", "b").moved("没有", 0))
    }

    // ---- 遮住余额 ----

    private val amount = Regex("[¥$€][0-9]")

    private fun everything(m: Maker, s: Snapshot): String {
        val b = m.board(s, now)
        return listOf(b, m.desk(s, b, now), Range.entries.map { m.usage(s, it, now) }, b.accounts.map { m.detail(s, it.id, now).copy(floors = emptyList()) }).toString()
    }

    @Test fun hiddenBalances() {
        for (s in listOf(Fakes.solo, Fakes.home, Fakes.onlyMoney, Fakes.money)) {
            assertTrue("本来就有金额", amount.containsMatchIn(everything(zh, s)))
            val veiled = s.with(s.settings.copy(veil = true))
            assertNull(amount.find(everything(zh, veiled))?.value)
            assertNull(amount.find(everything(outside, veiled))?.value)
            // 点了“看一眼”的，和没遮时一样
            assertEquals(everything(zh, s), everything(zh.bare(), veiled))
            // 只开了指纹锁：里面照常，外面的遮住；百分比、还能用几天照样写
            val locked = s.with(s.settings.copy(lock = true))
            assertEquals(everything(zh, s), everything(zh, locked))
            assertNull(amount.find(everything(outside, locked))?.value)
            assertEquals(zh.board(s, now).accounts.map { listOf(it.main?.percent, it.moneyFate) }, outside.board(locked, now).accounts.map { listOf(it.main?.percent, it.moneyFate) })
        }
        // 账户页要知道是遮住的，才有“看一眼”
        assertTrue(zh.board(Fakes.solo.with(Fakes.solo.settings.copy(veil = true)), now).account("DEEPSEEK/")!!.veiled)
        assertFalse(zh.board(Fakes.solo, now).account("DEEPSEEK/")!!.veiled)
    }

    @Test fun hiddenInNotifications() {
        val a = Account(Provider.DEEPSEEK)
        val low = Call.Money(a, 4.2, "CNY", lasts = null, floor = 5.0)
        assertEquals("DeepSeek 余额还剩 ¥4.20" to "低于你定的 ¥5.00 了。", Telling(Wording.ZH, Fakes.zone).of(Fakes.solo, low, now))
        for (s in listOf(Fakes.solo.settings.copy(veil = true), Fakes.solo.settings.copy(lock = true)))
            assertEquals("DeepSeek 的余额不多了" to "低于你定的数了。", Telling(Wording.ZH, Fakes.zone).of(Fakes.solo.with(s), low, now))
        // 用户自己点的导出不遮
        assertTrue("36.8" in Table(Wording.ZH, Fakes.zone).of(Fakes.solo.with(Fakes.solo.settings.copy(veil = true)).ledger.readings(a, WindowKind.BALANCE)))
    }

    // ---- 指纹锁 ----

    @Test fun gate() {
        var at = 1_000_000L
        val gate = Gate { at }
        assertFalse(gate.open.value)
        gate.pass(); assertTrue(gate.open.value)
        // 出去复制一个 Key 再回来，不用重新验
        gate.leave(); at += 40_000; gate.back(); assertTrue(gate.open.value)
        gate.leave(); at += Gate.GRACE + 1; gate.back(); assertFalse(gate.open.value)
        // 没验过的，离开再回来还是没验过
        gate.leave(); at += 1000; gate.back(); assertFalse(gate.open.value)
    }

    // ---- 新版 ----

    @Test fun versions() {
        assertTrue(Newer.newer("2.1.0", "2.0.0")); assertTrue(Newer.newer("2.0.10", "2.0.9")); assertTrue(Newer.newer("3.0", "2.9.9"))
        for (same in listOf("2.0.0", "1.9.9", "2.0", null, "", "latest", "2.x", "2.1.0-beta")) assertFalse("$same", Newer.newer(same, "2.0.0"))
        assertTrue(Newer.newer("2.1.0", "2.0.0-testsigned"))
    }

    @Test fun onlyTheVersion(): Unit = runBlocking {
        val hub = hub("old")
        // 一个账户都没加过，不去看
        hub.news(); assertEquals(0, requests.size)
        hub.add(null, "sk-1"); requests.clear()

        // 还没公开发布过：查不到，不出声
        hub.news()
        val r = requests.single()
        assertEquals("https://api.github.com/repos/Chenfyuan/yuliang/releases/latest", r.url.toString())
        // 不带任何能认出用户的东西，更没有 Key
        assertNull(r.header("Authorization")); assertNull(r.header("Cookie"))
        assertEquals(emptySet<String>(), r.headers.names().map { it.lowercase() }.toSet() - setOf("accept", "accept-charset", "user-agent"))
        assertEquals("Yuanque", r.header("User-Agent")?.substringBefore('/'))
        assertNull(zh.newer(hub.state.value!!, "2.0.0"))
        // 联网记录里写得清楚
        assertTrue(zh.log(hub.state.value!!, log.all(), now).hosts.any { it.host == "api.github.com" && it.name == Wording.ZH[A.NEWS_HOST] })

        // 一天一次
        release = { 200 to """{"tag_name":"v2.1.0","draft":false,"prerelease":false,"html_url":"https://example.com/假的"}""" }
        now += 23.hours; hub.news(); assertEquals(1, requests.size)
        now += 2.hours; hub.news(); assertEquals(2, requests.size)
        assertEquals("2.1.0", zh.newer(hub.state.value!!, "2.0.0"))
        assertNull("已经是这一版了", zh.newer(hub.state.value!!, "2.1.0"))
        // 说了这版不用，就不再提；再出新的才说
        hub.edit { it.copy(passed = "2.1.0") }; assertNull(zh.newer(hub.state.value!!, "2.0.0"))
        release = { 200 to """{"tag_name":"v2.2.0"}""" }
        now += 25.hours; hub.news(); assertEquals("2.2.0", zh.newer(hub.state.value!!, "2.0.0"))
        // 草稿、预发布、看不懂的都不算；连不上时留着上次看到的
        for (odd in listOf("""{"tag_name":"v9.0.0","prerelease":true}""", """{"tag_name":"v9.0.0","draft":true}""", """{"tag_name":"v9.0.0<script>"}""", "不是 JSON")) { release = { 200 to odd }; now += 25.hours; hub.news(); assertEquals("2.2.0", zh.newer(hub.state.value!!, "2.0.0")) }
        // 关了就不连，首页也不提
        hub.edit { it.copy(news = false) }; requests.clear(); now += 9.days; hub.news(); hub.news(force = true)
        assertEquals(0, requests.size); assertNull(zh.newer(hub.state.value!!, "2.0.0"))
    }
}
