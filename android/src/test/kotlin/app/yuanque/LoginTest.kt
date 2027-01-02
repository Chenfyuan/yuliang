package app.yuanque

import app.yuanque.data.Call
import app.yuanque.data.Door
import app.yuanque.data.Hub
import app.yuanque.data.Phone
import app.yuanque.data.Porter
import app.yuanque.data.Slip
import app.yuanque.data.Snapshot
import app.yuanque.data.Stage
import app.yuanque.data.Store
import app.yuanque.data.Vault
import app.yuanque.data.Visits
import app.yuanque.data.named
import app.yuanque.view.Maker
import app.yuliang.model.Account
import app.yuliang.model.Provider
import app.yuliang.words.Wording
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.http.Url
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.Socket
import java.net.URI
import java.nio.file.Files
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** 网页登录从头走一遍。对方是照 Kilo 官方说明写的假服务器，规矩一样严：码和旧令牌用第二次，整个登录作废。 */
class LoginTest {
    private var now = Instant.parse("2027-01-01T08:38:00Z")
    private val dir = Files.createTempDirectory("login").toFile()
    private val scope = CoroutineScope(Dispatchers.Default)
    private val door = Door.of(Provider.KILO)!!
    private val zh = Maker(Wording.ZH, Fakes.zone)
    private val kilo = Account(Provider.KILO)

    @After fun stop() { scope.cancel(); dir.deleteRecursively() }

    // ---- 假的 Kilo ----
    private val asked = mutableListOf<Request>()
    private var redirect = ""
    private var challenge = ""
    private var turn = 0
    private var ended = false
    private var access = ""
    private var accessAt = now
    private var turnedAt = Instant.DISTANT_PAST
    /** 换令牌时出什么事：null 是正常，"lost" 是收到了但回信丢了，"down" 是根本连不上，"busy" 是 503。 */
    private var trouble: String? = null
    private var credits = 12.5
    /** 问余额时，头几次连不上。 */
    private var deaf = 0

    private fun form(r: Request): Map<String, String> = Buffer().also { r.body!!.writeTo(it) }.readUtf8().split('&').associate { it.substringBefore('=') to java.net.URLDecoder.decode(it.substringAfter('='), "UTF-8") }

    private fun kilo(r: Request): Pair<Int, String> {
        fun issue(): Pair<Int, String> {
            turn++; access = "access-$turn"; accessAt = now; turnedAt = now
            // 官方说明里的样子：每种权限一个令牌
            return 200 to """{"access_token":"$access","token_type":"Bearer","expires_in":600,"scope":"kilo-gateway:profile.read","issued_tokens":[{"access_token":"$access","token_type":"Bearer","expires_in":600,"audience":"kilo-gateway","scope":"kilo-gateway:profile.read"}],"refresh_token":"refresh-$turn","refresh_token_expires_in":2592000}"""
        }
        return when (r.url.encodedPath) {
            "/register" -> {
                val text = Buffer().also { r.body!!.writeTo(it) }.readUtf8()
                assertTrue(text, "\"Yuanque\"" in text && "refresh_token" in text && "\"none\"" in text && "secret" !in text)
                redirect = Regex("http://127\\.0\\.0\\.1:\\d+/callback").find(text)!!.value
                201 to """{"client_id":"https://uts.kiloapps.io/oauth/dcr/abc"}"""
            }
            "/token" -> {
                assertNull(r.header("Authorization"))
                val f = form(r)
                when (trouble) { "down" -> throw ConnectException("连不上"); "busy" -> return 503 to "{}" }
                val answer = if (ended) 400 to """{"error":"invalid_grant"}""" else if (f["grant_type"] == "authorization_code") {
                    assertEquals(listOf("code-1", redirect, challenge), listOf(f["code"], f["redirect_uri"], Porter.challenge(f["code_verifier"]!!)))
                    if (turn > 0) { ended = true; 400 to "{}" } else issue()
                } else if (f["refresh_token"] != "refresh-$turn") { ended = true; 400 to """{"error":"invalid_grant"}""" }
                else if (now - turnedAt < 30.minutes / 60) 429 to "{}" else issue()
                if (trouble == "lost") throw IOException("回信丢了")
                answer
            }
            "/revoke" -> { if (form(r)["token"] == "refresh-$turn") ended = true; 200 to "" }
            "/api/v1/profile" -> if (deaf-- > 0) throw ConnectException("连不上") else if (ended || r.header("Authorization") != "Bearer $access" || now - accessAt > 10.minutes) 401 to "" else 200 to """{"id":"u_1","name":"某人","email":"someone@example.com","balance":{"credits":$credits,"isDepleted":false}}"""
            else -> 404 to ""
        }
    }

    private object Plain : Vault { override fun seal(text: String) = text.map { (it.code + 1).toChar() }.joinToString(""); override fun open(sealed: String?) = sealed?.map { (it.code - 1).toChar() }?.joinToString("") }
    private val phone = object : Phone { override val name = "手机"; override val online = true; override fun allows(address: String) = true }
    private val calls = mutableListOf<Call>()
    private val log = Visits(File(dir, "visits.log")) { now }

    private fun hub() = Hub(Store(dir, Plain), HttpClient(OkHttp) {
        named(log)
        engine { addInterceptor { chain -> asked += chain.request(); val (code, text) = kilo(chain.request()); Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("").body(text.toResponseBody()).build() } }
    }, phone) { now }.also { it.onChange = { _, some -> calls += some } }

    private suspend fun Hub.page(): String = (withTimeout(10_000) { stage.first { it is Stage.Waiting } } as Stage.Waiting).page
    private suspend fun Hub.end(): Stage = withTimeout(10_000) { stage.first { it is Stage.Done || it is Stage.Failed } }

    /** 浏览器跳回来。 */
    private fun browser(url: String): Pair<Int, String> = (URI(url).toURL().openConnection() as HttpURLConnection).let { it.responseCode to (if (it.responseCode < 400) it.inputStream.bufferedReader().readText() else "") }

    private fun Hub.start(again: Account? = null) { scope.launch { login(door, null, again) { ok -> if (ok) "<h1>登录好了</h1>" else "<h1>没有登录成</h1>" } } }

    private suspend fun Hub.signIn(again: Account? = null) {
        if (again != null) { turn = 0; ended = false; idle() }
        start(again)
        val url = Url(page())
        challenge = url.parameters["code_challenge"]!!
        assertEquals(200, browser("$redirect?code=code-1&state=${url.parameters["state"]}").first)
        assertEquals(Stage.Done, end())
    }

    /** 登录成了，头一下没查到余额：自己再试，不让用户重新登录一遍。 */
    @Test fun balanceComesLate(): Unit = runBlocking {
        val hub = hub()
        deaf = 2
        hub.signIn()
        assertEquals(1, hub.state.value!!.settings.keys.size)
        assertFalse(ended)
    }

    @Test fun signIn(): Unit = runBlocking {
        val hub = hub()
        hub.start()
        val page = hub.page()
        val url = Url(page)
        // 只开官方的网址，只要看余额的权限，PKCE 和 state 都带着
        assertTrue(page.startsWith("https://uts.kiloapps.io/authorize?"))
        assertEquals(listOf("code", "kilo-gateway:profile.read", "https://ai-gateway.kilo.ai", "S256", redirect), listOf("response_type", "scope", "resource", "code_challenge_method", "redirect_uri").map { url.parameters[it] })
        assertTrue(url.parameters["state"]!!.length >= 43 && url.parameters["code_challenge"]!!.length == 43)
        challenge = url.parameters["code_challenge"]!!
        val port = Url(redirect).port
        // 浏览器来要图标不算数，接着等
        assertEquals(404, browser("http://127.0.0.1:$port/favicon.ico").first)
        val (code, text) = browser("$redirect?code=code-1&state=${url.parameters["state"]}")
        assertEquals(200 to true, code to ("登录好了" in text))
        assertEquals(Stage.Done, hub.end())
        // 收到一次就关了
        assertTrue(runCatching { Socket("127.0.0.1", port).close() }.isFailure)

        val s = hub.ready()
        assertEquals(12.5 to "USD", s.overview(now).balances.single().let { it.amount to it.unit })
        // 令牌、名字和邮箱都不在没加密的文件里，联网记录里只有域名
        val plain = dir.listFiles()!!.filter { !it.name.startsWith("key-") }.joinToString { it.readText() } + log.all()
        for (secret in listOf("access-1", "refresh-1", "someone@example.com", "某人", "code-1")) assertTrue(secret, secret !in plain)
        assertTrue(log.all().map { it.host }.toSet() == setOf("uts.kiloapps.io", "ai-gateway.kilo.ai"))
        assertEquals("余额，用网页登录 · 已添加 1 个".substringBefore(" ·"), zh.services(Fakes.fresh).single { it.id == "KILO" }.note)
        assertEquals("4 月 1 日", zh.detail(s, "KILO/", now).until)
    }

    /** state 对不上的、用户点了拒绝的，都不换令牌；页面上说清原因。 */
    @Test fun notAccepted(): Unit = runBlocking {
        val hub = hub()
        hub.start()
        hub.page()
        assertTrue("没有登录成" in browser("$redirect?code=code-1&state=guess").second)
        assertEquals(Stage.Failed(Slip.REFUSED), hub.end())
        hub.idle()
        hub.start()
        val state = Url(hub.page()).parameters["state"]
        browser("$redirect?error=access_denied&state=$state")
        assertEquals(Stage.Failed(Slip.DENIED), hub.end())
        assertTrue(asked.none { it.url.encodedPath == "/token" } && hub.ready().fresh)
    }

    /** 十分钟后令牌过期，先问一次、不行再换；半小时以内不重复问。 */
    @Test fun turning(): Unit = runBlocking {
        val hub = hub()
        hub.signIn()
        fun count(path: String) = asked.count { it.url.encodedPath == path }
        now += 15.minutes; hub.sync()
        assertEquals(1, count("/token"))
        now += 20.minutes; credits = 11.0; hub.sync()
        assertEquals(2 to 2, count("/token") to turn)
        assertEquals(11.0, hub.ready().overview(now).balances.single().amount, 0.0)
        // 断网时问不到，就不去换，旧的还在
        trouble = "down"; now += 40.minutes; hub.sync()
        assertNull(hub.ready().ledger.line(kilo)!!.trouble)
        trouble = null; now += 61.minutes; hub.sync()
        assertEquals(3, turn)
        assertTrue(!ended && hub.ready().settings.keys.single().refused == 0)
    }

    /** 换令牌的回信丢了，官方说不能再用旧的：马上停，只提醒一次，重新登录以后记录接着用。 */
    @Test fun lost(): Unit = runBlocking {
        val hub = hub()
        hub.signIn()
        trouble = "lost"; now += 40.minutes; hub.sync()
        val dead = hub.ready()
        assertTrue(dead.keyed(kilo)!!.dead && dir.listFiles()!!.none { it.name.startsWith("key-") })
        assertEquals(1, calls.count { it is Call.Dead })
        val view = zh.board(dead, now).accounts.single()
        assertEquals(listOf("Kilo 的登录到期了", "重新登录就能接着查，以前的记录都还在。", "要重新登录"), listOf(view.trouble!!.title, view.trouble!!.body, view.why))
        // 不再拿旧的去试
        trouble = null
        val before = asked.size
        now += 7.hours; hub.sync()
        assertEquals(before, asked.size)

        credits = 9.0
        hub.signIn(again = kilo)
        val s = hub.ready()
        assertTrue(!s.keyed(kilo)!!.dead && s.settings.keys.size == 1)
        assertEquals(listOf(12.5, 9.0), s.ledger.readings.map { it.balance })
    }

    /** 503 时对方可能已经记下了，也不能重试。 */
    @Test fun busy(): Unit = runBlocking {
        val hub = hub()
        hub.signIn()
        trouble = "busy"; now += 40.minutes; hub.sync()
        assertTrue(hub.ready().keyed(kilo)!!.dead)
    }

    /** 到期前一个星期提醒一次。 */
    @Test fun ending(): Unit = runBlocking {
        val hub = hub()
        hub.signIn()
        fun renew() = calls.count { it is Call.Renew }
        now += 82.days; hub.tick()
        assertEquals(0, renew())
        now += 2.days; hub.tick(); hub.tick()
        assertEquals(1, renew())
        assertEquals("Kilo 的登录快到期了", zh.board(hub.ready(), now).accounts.single().ending!!.title)
    }

    /** 移除时请对方作废，本机也删干净。 */
    @Test fun leaving(): Unit = runBlocking {
        val hub = hub()
        hub.signIn()
        assertTrue(hub.leave(kilo))
        assertTrue(ended && hub.ready().fresh && dir.listFiles()!!.none { it.name.startsWith("key-") })
    }
}
