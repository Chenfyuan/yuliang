package app.yuanque

import app.yuanque.data.End
import app.yuanque.data.Fault
import app.yuanque.data.Hub
import app.yuanque.data.KeyResult
import app.yuanque.data.Phone
import app.yuanque.data.Call
import app.yuanque.data.Shelf
import app.yuanque.data.Visits
import app.yuanque.data.Snapshot
import app.yuanque.data.Store
import app.yuanque.data.Vault
import app.yuanque.data.Burn
import app.yuanque.data.Tier
import app.yuanque.data.key
import app.yuanque.data.named
import app.yuanque.pair.PairLink
import app.yuliang.forecast.Alert
import app.yuliang.forecast.AlertEngine
import app.yuliang.forecast.Outlook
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
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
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
import kotlin.time.Duration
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
    private val requests = mutableListOf<okhttp3.Request>()
    private var github: (String) -> Pair<Int, String> = { 404 to "" }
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
    private val calls = mutableListOf<Call>()
    private val alerts get() = calls.filterIsInstance<Call.Near>().map { it.alert }

    private val log = Visits(File(dir, "visits.log")) { now }

    /** 各家服务的网址换成假的回答，端照常走网络。 */
    private fun hub() = Hub(Store(dir, Plain), HttpClient(OkHttp) {
        named(log)
        engine {
            addInterceptor { chain ->
                if (chain.request().url.host == "127.0.0.1") return@addInterceptor chain.proceed(chain.request())
                requests += chain.request()
                val (code, text) = if (chain.request().url.host == "api.github.com") github(chain.request().url.encodedPath) else keys()
                if (code == 0) throw java.io.IOException("没网")
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("").body(text.toResponseBody()).build()
            }
        }
    }, phone) { now }.also { it.onChange = { _, some -> calls += some } }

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
        assertEquals(KeyResult.Saved, hub.saveKey(Provider.DEEPSEEK, Region.CHINA, null, null, "sk-1"))
        assertEquals(36.8, hub.state.value!!.overview(now).balances.single().amount, .001)
        assertTrue("sk-1" !in File(dir, "settings.json").readText())
        keys = { 401 to "" }
        assertEquals(KeyResult.Refused(Trouble.BAD_KEY), hub.saveKey(Provider.DEEPSEEK, Region.CHINA, null, "公司", "sk-2"))
        assertEquals(1, hub.state.value!!.settings.keys.size)

        // 每 5 分钟才问一次；断网不算 Key 坏了，只是问得慢一点
        var times = 0
        keys = { times++; 0 to "" }
        now += 2.minutes; hub.sync(); assertEquals(0, times)
        now += 3.minutes; hub.sync(); assertEquals(1, times)
        now += 5.minutes; hub.sync(); assertEquals(1, times)
        now += 5.minutes; hub.sync(); assertEquals(2, times)
        // 没打开时最快 15 分钟一次，连着失败更慢
        now += 21.minutes; hub.sync(every = 15.minutes); assertEquals(2, times)
        hub.sync(); assertEquals(3, times)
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

    private fun bill(vararg used: Double, unit: String = "ai-credits") = """{"usageItems":[${used.joinToString { """{"product":"Copilot","unitType":"$unit","grossQuantity":$it,"netQuantity":0}""" }},{"product":"Actions","unitType":"minutes","grossQuantity":99}]}"""

    /** 没有电脑：手机加一个 GitHub Copilot，查到这个月用了多少，换套餐，移除以后什么都不留。 */
    @Test fun copilotOnThePhone(): Unit = runBlocking {
        val hub = hub()
        var credits = bill(300.0, 75.0)
        var legacy = 404 to ""
        github = { path ->
            when (path) {
                "/user" -> 200 to """{"login":"some-one","id":1}"""
                "/users/some-one/settings/billing/ai_credit/usage" -> if (credits.isEmpty()) 403 to "" else 200 to credits
                "/users/some-one/settings/billing/premium_request/usage" -> legacy
                else -> 404 to ""
            }
        }
        assertEquals(KeyResult.Saved, hub.saveKey(Provider.COPILOT, Region.CHINA, Tier.PRO, null, "github_pat_1"))
        val w = hub.state.value!!.overview(now).tools.single().windows.single()
        assertEquals(75.0, w.leftPercent!!, .01)
        assertEquals(Instant.parse("2027-02-01T00:00:00Z"), w.resetsAt)
        assertEquals("Pro", hub.state.value!!.line(Provider.COPILOT)!!.plan)
        val bill = requests.last { it.url.encodedPath.endsWith("usage") }
        assertEquals("2027" to "1", bill.url.queryParameter("year") to bill.url.queryParameter("month"))
        // 只发给 GitHub，如实写自己是谁，令牌和登录名都不写进没加密的文件
        assertTrue(requests.all { it.url.host == "api.github.com" && it.header("User-Agent")!!.startsWith("Yuanque/") && it.header("Authorization") == "Bearer github_pat_1" })
        dir.walk().filter { it.isFile && !it.name.startsWith("key-") }.forEach { f -> assertTrue(f.name, "github_pat_1" !in f.readText() && "some-one" !in f.readText()) }

        // 同一个账户换一档套餐
        assertEquals(KeyResult.Saved, hub.saveKey(Provider.COPILOT, Region.CHINA, Tier.PRO_PLUS, null, "github_pat_2", Account(Provider.COPILOT)))
        assertEquals(1, hub.state.value!!.settings.keys.size)
        assertEquals(100 - 375.0 / 70, hub.state.value!!.overview(now).tools.single().windows.single().leftPercent!!, .01)

        // 还在按次数算的旧年付套餐：点数没有记录，次数有
        credits = """{"usageItems":[]}"""; legacy = 200 to bill(150.0, unit = "requests")
        now += 6.minutes; hub.sync()
        assertEquals(90.0, hub.state.value!!.overview(now).tools.single().windows.single { it.limit == 1500.0 }.leftPercent!!, .01)
        // 没给 Plan 权限
        credits = ""
        assertEquals(KeyResult.Refused(Trouble.BAD_KEY), hub.saveKey(Provider.COPILOT, Region.CHINA, Tier.MAX, "公司", "github_pat_3"))

        hub.removeKey(Account(Provider.COPILOT))
        assertTrue(hub.state.value!!.fresh)
        dir.walk().filter { it.isFile }.forEach { f -> assertTrue(f.name, "github_pat" !in f.readText()) }
    }

    /** 界面上写的“只发给谁”，要和真的发出去的地址一模一样。 */
    @Test fun whereKeysGo(): Unit = runBlocking {
        val hub = hub()
        github = { 200 to """{"login":"some-one"}""" }
        keys = { 401 to "" }
        assertEquals(Provider.entries.toSet() - Shelf.official.keys - setOf(Provider.GROK, Provider.KIRO), Shelf.all.map { it.provider }.toSet())
        for (p in Shelf.all.map { it.provider }) for (region in Shelf.regions(p)) {
            requests.clear()
            val site = "https://relay.example.com".takeIf { p == Provider.NEW_API }
            hub.saveKey(p, region, null, null, "k", site = site)
            assertEquals("$p $region", setOf(Shelf.host(p, region, site)), requests.map { it.url.host }.toSet())
            assertTrue(requests.all { it.url.isHttps })
        }
    }

    /** 中转站：网址跟着 Key 一起存，以后都问它；名字一样的当换 Key。没设上限的加得上，只是没有数字。 */
    @Test fun relay(): Unit = runBlocking {
        val hub = hub()
        fun body(used: Int, unlimited: Boolean = false) = 200 to """{"code":true,"data":{"total_granted":1000,"total_used":$used,"total_available":${1000 - used},"unlimited_quota":$unlimited}}"""
        keys = { body(250) }
        assertEquals(KeyResult.Saved, hub.saveKey(Provider.NEW_API, Region.CHINA, null, "公司中转", "sk-1", site = "https://relay.example.com:8443"))
        assertEquals("https://relay.example.com:8443/api/usage/token" to "Bearer sk-1", requests.last().let { it.url.toString() to it.header("Authorization") })
        val account = Account(Provider.NEW_API, "公司中转")
        keys = { body(900) }; now += 15.minutes; hub.sync()
        assertEquals("relay.example.com", requests.last().url.host)
        assertEquals(10.0, hub.state.value!!.overview(now).tool(account)!!.windows.single().leftPercent)
        // 站点说 Key 不对，也可能回 200
        keys = { 200 to """{"success":false,"message":"invalid token"}""" }
        assertEquals(KeyResult.Refused(Trouble.BAD_KEY), hub.saveKey(Provider.NEW_API, Region.CHINA, null, "另一家", "sk-2", site = "https://other.example.com"))
        keys = { body(0, unlimited = true) }
        assertEquals(KeyResult.Saved, hub.saveKey(Provider.NEW_API, Region.CHINA, null, "没上限", "sk-3", site = "https://other.example.com"))
        assertEquals(listOf("https://relay.example.com:8443", "https://other.example.com"), hub.state.value!!.settings.keys.map { it.site })
    }

    /** 只读令牌没勾对权限时回 403，也说成要换一个；别家的 403 只当没读到。 */
    @Test fun wrongScope(): Unit = runBlocking {
        val hub = hub()
        keys = { 403 to """{"success":false,"code":"ACCESS_TOKEN_SCOPE_DENIED"}""" }
        assertEquals(KeyResult.Refused(Trouble.BAD_KEY), hub.saveKey(Provider.APIYI, Region.CHINA, null, null, "pat"))
        assertEquals("pat", requests.last().header("Authorization"))
        assertEquals(KeyResult.Refused(Trouble.BAD_KEY), hub.saveKey(Provider.DEEPINFRA, Region.CHINA, null, null, "k"))
        assertEquals(KeyResult.Refused(Trouble.FAILED), hub.saveKey(Provider.POE, Region.CHINA, null, null, "k"))
        keys = { 200 to """{"active":false,"state":"inactive"}""" }
        assertEquals(KeyResult.Refused(Trouble.NO_PLAN), hub.saveKey(Provider.NANO_GPT, Region.CHINA, null, null, "k"))
    }

    /** 照各家的回答记成窗口。请求里如实写自己是圆缺，智谱的 Key 前面没有 Bearer。 */
    @Test fun plansOnThePhone(): Unit = runBlocking {
        val hub = hub()
        fun left(p: Provider) = hub.state.value!!.overview(now).tool(Account(p))!!.windows.map { it.kind to it.leftPercent }
        keys = { 200 to """{"code":200,"msg":"操作成功","data":{"limits":[{"type":"CREDIT_LIMIT","unit":3,"number":5,"percentage":47,"nextResetTime":1798797600000},{"type":"CREDIT_LIMIT","unit":6,"number":1,"percentage":31,"nextResetTime":1799229600000}],"level":"pro"},"success":true}""" }
        assertEquals(KeyResult.Saved, hub.saveKey(Provider.GLM, Region.GLOBAL, null, null, "id.secret"))
        assertEquals(listOf(WindowKind.FIVE_HOUR to 53.0, WindowKind.WEEK to 69.0), left(Provider.GLM))
        assertEquals("id.secret", requests.last().header("Authorization"))
        keys = { 200 to """{"limits":[],"usages":{"limit_5h":{"used_ratio":0.25,"reset_time":"2027-01-01T10:00:00Z"},"limit_month_total":{"used_ratio":0.5,"reset_time":"2027-01-22T00:00:00Z"}}}""" }
        assertEquals(KeyResult.Saved, hub.saveKey(Provider.KIMI_CODE, Region.CHINA, null, null, "sk-kimi-1"))
        assertEquals(listOf(WindowKind.FIVE_HOUR to 75.0, WindowKind.MONTH to 50.0), left(Provider.KIMI_CODE))
        keys = { 200 to """{"object":"token_plan","plan_code":"pro","period":{"start_at":"2026-02-01 00:00:00","end_at":"2027-01-21 00:00:00"},"quota":{"total_credits":10000000,"used_credits":8500000,"remaining_credits":1500000}}""" }
        assertEquals(KeyResult.Saved, hub.saveKey(Provider.MIMO, Region.CHINA, null, null, "tp-1"))
        assertEquals(listOf(WindowKind.MONTH to 15.0), left(Provider.MIMO))
        // 一期一年的，只看第一次的数说不准会不会提前用完，不吓人
        assertEquals(Outlook.UNKNOWN, hub.state.value!!.overview(now).tool(Account(Provider.MIMO))!!.tightest!!.forecast.outlook)
        assertTrue(requests.all { it.header("User-Agent")!!.startsWith("Yuanque/") })
        assertEquals(listOf("Bearer sk-kimi-1", "Bearer tp-1"), requests.takeLast(2).map { it.header("Authorization") })
        // 团队版和没有订阅的，回的是空名单
        keys = { 200 to """{"code":200,"msg":"操作成功","data":{"limits":[],"level":"pro"},"success":true}""" }
        assertEquals(KeyResult.Refused(Trouble.NO_PLAN), hub.saveKey(Provider.GLM, Region.CHINA, null, "公司", "id.secret"))
    }

    /** Key 不能用了：连着两次才算，只说一次，之后六个小时才看一眼；换了新的就恢复。 */
    @Test fun deadKey(): Unit = runBlocking {
        fun told() = calls.filterIsInstance<Call.Dead>().map { it.account }
        val hub = hub()
        val account = Account(Provider.DEEPSEEK)
        val good = keys
        hub.saveKey(Provider.DEEPSEEK, Region.CHINA, null, null, "sk-1")
        suspend fun sync(gap: Duration): Int { now += gap; val before = requests.size; hub.sync(every = 15.minutes); return requests.size - before }
        keys = { 401 to "" }
        assertEquals(1, sync(15.minutes)); assertEquals(emptyList<Account>(), told())
        // 中间断网不算数，也不清掉
        keys = { 0 to "" }; assertEquals(1, sync(1.hours))
        keys = { 401 to "" }; assertEquals(1, sync(1.hours)); assertEquals(listOf(account), told())
        assertEquals(0, sync(1.hours)); assertEquals(0, sync(4.hours)); assertEquals(1, sync(2.hours))
        assertEquals(listOf(account), told())
        keys = good
        assertEquals(KeyResult.Saved, hub.saveKey(Provider.DEEPSEEK, Region.CHINA, null, null, "sk-2", account))
        assertEquals(1, sync(15.minutes)); assertEquals(0, hub.state.value!!.settings.keys.single().refused)
        // 关了提醒的不说
        hub.edit { it.copy(muted = setOf(account.key)) }
        keys = { 401 to "" }; sync(1.hours); sync(1.hours)
        assertEquals(1, told().size)
    }

    /** 夜里一件也不说，到了早上还成立的再说；不再成立的就不说了。 */
    @Test fun quietNight(): Unit = runBlocking {
        val hub = hub()
        now = Instant.parse("2027-01-01T18:00:00Z")
        keys = { 401 to "" }
        fun hour(at: Instant) = at.toLocalDateTime(TimeZone.currentSystemDefault()).hour
        hub.edit { it.copy(quiet = true, quietFrom = hour(now), quietTo = (hour(now) + 6) % 24) }
        keys = { 200 to """{"is_available":true,"balance_infos":[{"currency":"CNY","total_balance":"36.80"}]}""" }
        hub.saveKey(Provider.DEEPSEEK, Region.CHINA, null, null, "sk-1")
        keys = { 401 to "" }
        repeat(3) { now += 1.hours; hub.sync() }
        assertEquals(emptyList<Call>(), calls.toList())
        now += 4.hours; hub.sync()
        assertEquals(listOf<Call>(Call.Dead(Account(Provider.DEEPSEEK))), calls.toList())
    }

    /** 每连一次网就记一笔，只有时间、域名和成没成；文件里没有 Key。 */
    @Test fun visits(): Unit = runBlocking {
        val hub = hub()
        keys = { 0 to "" }
        hub.saveKey(Provider.POE, Region.CHINA, null, null, "sk-secret")
        keys = { 401 to "" }
        hub.saveKey(Provider.NEW_API, Region.CHINA, null, "中转", "sk-secret", site = "https://relay.example.com:8443")
        assertEquals(listOf("relay.example.com:8443" to 401, "api.poe.com" to 0), log.all().map { it.host to it.code })
        assertTrue(File(dir, "visits.log").readText().let { "secret" !in it && "usage" !in it })
        log.clear()
        assertEquals(0, log.all().size); assertTrue(!File(dir, "visits.log").exists())
    }

    /** 余额每天少一点：手机自己记花了多少，充值不算，第二天就能说还能用多久。 */
    @Test fun spending(): Unit = runBlocking {
        val hub = hub()
        var left = 40.0
        keys = { 200 to """{"is_available":true,"balance_infos":[{"currency":"CNY","total_balance":"$left","granted_balance":"0.00","topped_up_balance":"$left"}]}""" }
        hub.saveKey(Provider.DEEPSEEK, Region.CHINA, null, null, "sk-1")
        val account = Account(Provider.DEEPSEEK)
        fun burn() = Burn.of(hub.state.value!!.ledger.readings(account, WindowKind.BALANCE), now)
        repeat(5) { now += 2.hours; left -= 1; hub.sync() }
        assertNull(burn())
        repeat(7) { now += 2.hours; left -= 1; hub.sync() }
        // 一天花了 12，还剩 28
        assertEquals(56.0, burn()!!.lasts!!.inWholeMinutes / 60.0, .1)
        now += 2.hours; left += 100; hub.sync()
        assertEquals(12.0, burn()!!.spent, .001)
        assertEquals(12.0, hub.state.value!!.spent(account, "CNY").values.sum(), .001)
        hub.removeKey(account)
        assertTrue(File(dir, "purse.json").readText().let { "CNY" !in it })
    }
}
