package app.yuanque

import app.yuanque.data.End
import app.yuanque.data.Fault
import app.yuanque.data.Hub
import app.yuanque.data.KeyResult
import app.yuanque.data.Phone
import app.yuanque.data.Snapshot
import app.yuanque.data.Store
import app.yuanque.data.Vault
import app.yuanque.data.key
import app.yuanque.pair.PairLink
import app.yuliang.forecast.Alert
import app.yuliang.forecast.AlertEngine
import app.yuliang.model.Account
import app.yuliang.model.Provider
import app.yuliang.model.Source
import app.yuliang.model.Tracked
import app.yuliang.model.TrackedReading
import app.yuliang.model.TrackedSpend
import app.yuliang.model.Trouble
import app.yuliang.model.WindowKind
import app.yuliang.net.ClaimRequest
import app.yuliang.net.DeviceInfo
import app.yuliang.net.StatePush
import app.yuliang.net.SyncApi
import app.yuliang.net.yuliangHttp
import app.yuliang.parse.Region
import app.yuliang.server.yuanque
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.runBlocking
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import app.yuliang.server.Book as ServerBook

/** 从扫码到看见数字，对着一个真的开着的端跑一遍。端的回答照 docs/sync-example.json。 */
class HubTest {
    private var now = Instant.parse("2027-01-01T08:38:00Z")
    private val dir = Files.createTempDirectory("hub").toFile()
    private val example = File("../docs/sync-example.json").readText()

    // 端这一边
    private val asked = mutableListOf<String?>()
    private var claimed: String? = null
    private var state: () -> Pair<Int, String> = { 200 to example }
    private var claim = 200
    private val servers = mutableListOf<EmbeddedServer<*, *>>()
    private var keys: () -> Pair<Int, String> = { 200 to """{"is_available":true,"balance_infos":[{"currency":"CNY","total_balance":"36.80","granted_balance":"0.00","topped_up_balance":"36.80"}]}""" }

    /** 不写在 runBlocking 里面：那样会变成它的孩子，测试一直等不到结束。 */
    private suspend fun open(what: Application.() -> Unit): String {
        val server = embeddedServer(CIO, 0, "127.0.0.1", module = what).start(false)
        servers += server
        return "http://127.0.0.1:${server.engine.resolvedConnectors().first().port}"
    }

    private suspend fun serve(): String = open {
        routing {
            get("/healthz") { call.respondText("ok") }
            post("/v2/pair/claim") { claimed = call.receiveText(); call.respondText("""{"token":"t0ken","for":"phone"}""", ContentType.Application.Json, HttpStatusCode.fromValue(claim)) }
            get("/v2/state") {
                asked += call.request.queryParameters["after"]
                val (code, text) = if (call.request.headers["Authorization"] == "Bearer t0ken") state() else 401 to ""
                call.respondText(text, ContentType.Application.Json, HttpStatusCode.fromValue(code))
            }
        }
    }

    private object Plain : Vault { override fun seal(text: String) = "x$text"; override fun open(sealed: String?) = sealed?.drop(1) }
    private var online = true
    private var allowed = true
    private val phone = object : Phone { override val name = "我的手机"; override val online get() = this@HubTest.online; override fun allows(address: String) = allowed }
    private val alerts = mutableListOf<Alert>()

    /** 各家服务的网址换成假的回答，端照常走网络。 */
    private fun hub() = Hub(Store(dir, Plain), HttpClient(OkHttp) {
        engine {
            addInterceptor { chain ->
                if (chain.request().url.host == "127.0.0.1") return@addInterceptor chain.proceed(chain.request())
                val (code, text) = keys()
                if (code == 0) throw java.io.IOException("没网")
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("").body(text.toResponseBody()).build()
            }
        }
    }, phone) { now }.also { it.onChange = { _, some -> alerts += some } }

    @After fun stop() { servers.forEach { it.stop(0, 0) }; dir.deleteRecursively() }

    private fun Snapshot.line(p: Provider, name: String? = null) = ledger.line(Account(p, name))

    @Test fun scanThenRead(): Unit = runBlocking {
        val hub = hub()
        assertTrue(hub.ready().fresh)
        // 第一个地址不通，用第二个
        assertNull(hub.connect(PairLink("K7QMR2XW9D", "书房电脑", listOf("http://127.0.0.1:1", serve()))))
        assertEquals("""{"code":"K7QMR2XW9D","name":"我的手机","os":"android"}""", claimed)
        val s = hub.state.value!!
        assertEquals(listOf("书房电脑"), s.settings.ends.map(End::name))
        // 认不出的服务、窗口、原因都不能让别的跟着丢
        assertEquals(22, app.yuliang.model.Format.percent(s.overview(now).tool(Account(Provider.CLAUDE_CODE))!!.windows.first().leftPercent!!))
        assertEquals("Max", s.line(Provider.CLAUDE_CODE)!!.plan)
        // “公司”两台电脑都有，一台读得到就不算出问题
        assertNull(s.line(Provider.CLAUDE_CODE, "公司")!!.trouble)
        assertEquals(Trouble.SIGNED_OUT to "书房电脑", s.line(Provider.CODEX)!!.let { it.trouble to it.troubleAt })
        assertEquals(Trouble.FAILED, s.line(Provider.KIRO)!!.trouble)
        // 刚连上时把已有的情况记下来，不一股脑弹提醒
        assertEquals(emptyList<Alert>(), alerts)
        // 令牌不能明文躺在设置里
        assertTrue("t0ken" !in File(dir, "settings.json").readText())

        // 下一次带上游标，只来新的
        now += 5.minutes
        state = { 200 to """{"name":"书房电脑","os":"windows","cursor":"7f3a:43","accounts":[{"id":"k3v9x1a7mq","provider":"CLAUDE_CODE","plan":"Max","from":"书房电脑"}],
            "readings":[{"account":"k3v9x1a7mq","window":"FIVE_HOUR","observedAt":"2027-01-01T08:42:00Z","source":"OFFICIAL_API","usedPercent":96,"resetsAt":"2027-01-01T10:03:00Z"}]}""" }
        hub.sync()
        assertEquals(listOf(null, "7f3a:42"), asked)
        assertEquals(listOf(Account(Provider.CLAUDE_CODE)), hub.state.value!!.ledger.lines.map { it.account })
        assertEquals(listOf(AlertEngine.LOW), alerts.map { it.level })

        // 关掉再打开，数字还在，同一档不再提醒
        val again = hub()
        assertEquals(1, again.ready().ledger.lines.size)
        again.sync()
        assertEquals(1, alerts.size)
    }

    /** 对着真的后端：一台电脑推，手机配对、拿、再拿新的，最后被断开。 */
    @Test fun withTheRealServer(): Unit = runBlocking {
        val start = now
        val server = ServerBook(File(dir.apply { mkdirs() }, "server.db").path, object : Clock { override fun now() = this@HubTest.now })
        val at = open { yuanque(server, "我的后端") }
        val http = yuliangHttp(HttpClient(OkHttp))
        val computer = SyncApi(http, at, SyncApi.claim(http, at, ClaimRequest(server.pairCode(ServerBook.COMPUTER).first, "书房电脑", "windows")).token)
        fun push(used: Double) = StatePush(DeviceInfo("书房电脑", "windows"), listOf(Tracked("k3v9x1a7mq", Provider.CLAUDE_CODE, plan = "Max"), Tracked("p8d2w6n4zt", Provider.CLAUDE_CODE, "公司", trouble = Trouble.SIGNED_OUT)),
            listOf(TrackedReading("k3v9x1a7mq", WindowKind.FIVE_HOUR, now - 1.minutes, Source.OFFICIAL_API, usedPercent = used, resetsAt = start + 85.minutes)), listOf(TrackedSpend("k3v9x1a7mq", start - 38.minutes, 184_320)))
        computer.push(push(78.0))

        val hub = hub()
        val code = server.pairCode(ServerBook.PHONE).first
        assertNull(hub.connect(PairLink(code, null, listOf(at))))
        assertEquals(Fault.EXPIRED, hub.connect(PairLink(code, null, listOf(at))))
        hub.state.value!!.let { s ->
            assertEquals("我的后端" to true, s.settings.ends.single().let { it.name to it.server })
            assertEquals(listOf("书房电脑"), s.settings.ends.single().devices.map { it.name })
            assertEquals(listOf(null, Trouble.SIGNED_OUT), s.ledger.lines.map { it.trouble })
            assertEquals(184_320L, s.ledger.usage.sumOf { it.tokens })
        }
        now += 5.minutes
        computer.push(push(96.0))
        hub.sync()
        assertEquals(listOf(AlertEngine.LOW), alerts.map { it.level })

        server.peers().filter { it.role == ServerBook.PHONE }.forEach { server.remove(it.id) }
        hub.sync()
        assertEquals(Fault.REVOKED, hub.state.value!!.settings.ends.single().fault)
    }

    @Test fun rescanReplaces(): Unit = runBlocking {
        val hub = hub()
        val at = serve()
        repeat(2) { assertNull(hub.connect(PairLink("K7QMR2XW9D", "书房电脑", listOf(at)))) }
        assertEquals(1, hub.state.value!!.settings.ends.size)
        // 一个端一份读数、一份令牌，旧的都清掉
        assertEquals(1, dir.list()!!.count { it.startsWith("end-") })
        hub.drop(hub.state.value!!.settings.ends.single().id)
        assertTrue(hub.state.value!!.fresh && hub.state.value!!.ledger.lines.isEmpty())
        assertEquals(0, dir.list()!!.count { it.startsWith("end-") || it.startsWith("book-") && "phone" !in it })
    }

    @Test fun whyItFailed(): Unit = runBlocking {
        val hub = hub()
        val at = serve()
        suspend fun connect(vararg address: String) = hub.connect(PairLink("K7QMR2XW9D", null, address.toList()))
        assertEquals(Fault.UNREACHABLE, connect("http://127.0.0.1:1"))
        assertEquals(Fault.ADDRESS, connect("http://example.com"))
        allowed = false
        assertEquals(Fault.LOCAL_NETWORK, connect(at))
        allowed = true
        claim = 410
        assertEquals(Fault.EXPIRED, connect(at))
        claim = 404
        assertEquals(Fault.OLD, connect(at))
        assertTrue(hub.state.value?.fresh != false)

        claim = 200
        assertNull(connect(at))
        state = { 401 to "" }
        hub.sync()
        assertEquals(Fault.REVOKED, hub.state.value!!.settings.ends.single().fault)
        // 被断开以后不再去敲门，数字留着
        val times = asked.size
        hub.sync()
        assertEquals(times, asked.size)
        assertTrue(hub.state.value!!.ledger.lines.isNotEmpty())
    }

    @Test fun quietComputer(): Unit = runBlocking {
        val hub = hub()
        assertNull(hub.connect(PairLink("K7QMR2XW9D", null, listOf(serve()))))
        servers.forEach { it.stop(0, 0) }
        val claude = Account(Provider.CLAUDE_CODE)
        now += 50.minutes
        hub.sync()
        assertEquals(Fault.UNREACHABLE, hub.state.value!!.settings.ends.single().fault)
        assertNull(hub.state.value!!.quiet(claude, now))
        now += 2.hours
        assertEquals("书房电脑", hub.state.value!!.quiet(claude, now))
        // “公司”那个两台电脑都有，都没动静了才算
        assertEquals("书房电脑", hub.state.value!!.quiet(Account(Provider.CLAUDE_CODE, "公司"), now))
    }

    @Test fun keysOnThePhone(): Unit = runBlocking {
        val hub = hub()
        val deep = Account(Provider.DEEPSEEK)
        assertEquals(KeyResult.Saved, hub.saveKey(Provider.DEEPSEEK, Region.CHINA, null, "sk-1"))
        assertEquals(36.8, hub.state.value!!.overview(now).balances.single().amount, .001)
        assertTrue("sk-1" !in File(dir, "settings.json").readText())
        keys = { 401 to "" }
        assertEquals(KeyResult.Refused(Trouble.BAD_KEY), hub.saveKey(Provider.DEEPSEEK, Region.CHINA, "公司", "sk-2"))
        assertEquals(1, hub.state.value!!.settings.keys.size)

        // 每 5 分钟才问一次；断网不算 Key 坏了，只是问得慢一点
        var times = 0
        keys = { times++; 0 to "" }
        now += 2.minutes; hub.sync(); assertEquals(0, times)
        now += 3.minutes; hub.sync(); assertEquals(1, times)
        now += 5.minutes; hub.sync(); assertEquals(1, times)
        now += 5.minutes; hub.sync(); assertEquals(2, times)
        assertNull(hub.state.value!!.line(Provider.DEEPSEEK)!!.trouble)
        assertEquals(0, hub.state.value!!.overview(now).unreadable.size)
        keys = { 401 to "" }
        hub.sync(all = true)
        assertEquals(Trouble.BAD_KEY, hub.state.value!!.line(Provider.DEEPSEEK)!!.trouble)

        hub.removeKey(deep)
        assertTrue(hub.state.value!!.fresh && hub.state.value!!.ledger.lines.isEmpty())
        assertEquals(0, dir.list()!!.count { it.startsWith("key-") })
    }

    @Test fun mutedAndHidden(): Unit = runBlocking {
        val hub = hub()
        assertNull(hub.connect(PairLink("K7QMR2XW9D", null, listOf(serve()))))
        fun left(used: Int, minute: Int) = 200 to """{"name":"书房电脑","os":"windows","accounts":[{"id":"k3v9x1a7mq","provider":"CLAUDE_CODE","from":"书房电脑"}],
            "readings":[{"account":"k3v9x1a7mq","window":"FIVE_HOUR","observedAt":"2027-01-01T08:$minute:00Z","source":"OFFICIAL_API","usedPercent":$used,"resetsAt":"2027-01-01T10:03:00Z"}]}"""
        hub.edit { it.copy(muted = setOf(Account(Provider.CLAUDE_CODE).key)) }
        now += 2.minutes; state = { left(96, 39) }; hub.sync()
        assertEquals(0, alerts.size)
        hub.edit { it.copy(muted = emptySet()) }
        now += 2.minutes; state = { left(100, 41) }; hub.sync()
        assertEquals(listOf(AlertEngine.GONE), alerts.map { it.level })
        // 到点重置，没有新数据也要说一声
        now = Instant.parse("2027-01-01T10:03:10Z")
        hub.tick()
        assertEquals(Alert(Provider.CLAUDE_CODE, WindowKind.FIVE_HOUR, AlertEngine.BACK, null), alerts.last())
    }
}
