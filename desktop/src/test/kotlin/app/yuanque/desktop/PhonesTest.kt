package app.yuanque.desktop

import app.yuanque.desktop.host.Endpoint
import app.yuanque.desktop.host.Said
import app.yuanque.desktop.host.Home
import app.yuanque.desktop.host.Lan
import app.yuanque.desktop.host.Lan.Card
import app.yuanque.desktop.host.Phones
import app.yuliang.model.Book
import app.yuliang.model.Provider
import app.yuliang.model.Reading
import app.yuliang.model.Source
import app.yuliang.model.Tracked
import app.yuliang.model.WindowKind
import app.yuliang.net.ApiException
import app.yuliang.net.ClaimRequest
import app.yuliang.net.SyncApi
import app.yuliang.net.yuliangHttp
import io.ktor.client.HttpClient
import io.ktor.client.engine.java.Java
import kotlinx.coroutines.runBlocking
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class PhonesTest {
    private val home = Home(Files.createTempDirectory("phones"))
    private val start: Instant = Clock.System.now()
    private var now: Instant = start
    private val clock: Clock = object : Clock { override fun now(): Instant = this@PhonesTest.now }
    private val book = Book().apply { put(Tracked("aaaaaaaaaa", Provider.CLAUDE_CODE, "公司", "Max")); record("aaaaaaaaaa", listOf(used(40.0, 60))) }
    private val http: HttpClient = yuliangHttp(HttpClient(Java))
    private val phones: Phones = make()

    private fun make(): Phones = Phones(home, clock, { "书房电脑" }) { book.data }
    private fun used(percent: Double, ago: Int) = Reading(Provider.CLAUDE_CODE, WindowKind.WEEK, start - ago.minutes, Source.OFFICIAL_API, usedPercent = percent, resetsAt = start + 40.hours)
    private val Phones.at: String get() = "http://127.0.0.1:${state.value.port}"

    @AfterTest fun stop() { phones.stop(); http.close(); home.dir.toFile().deleteRecursively() }

    private fun status(work: suspend () -> Unit): Int = runBlocking { try { work(); 200 } catch (e: ApiException) { e.status } }
    private suspend fun join(code: String, name: String = "我的手机") = SyncApi.claim(http, phones.at, ClaimRequest(code, name, "android")).token

    private fun raw(path: String, method: String = "GET", token: String? = null, body: String? = null): Int = (URI(phones.at + path).toURL().openConnection() as HttpURLConnection).run {
        requestMethod = method
        token?.let { setRequestProperty("Authorization", "Bearer $it") }
        if (body != null) { doOutput = true; outputStream.use { it.write(body.toByteArray()) } }
        responseCode
    }

    @Test fun aPhoneJoinsAndReads() = runBlocking {
        assertTrue(phones.start())
        val token = join(phones.invite().code.lowercase().chunked(5).joinToString(" "))
        val first = SyncApi(http, phones.at, token).state()
        assertEquals(listOf("书房电脑", "linux"), listOf(first.name, first.os))
        assertEquals(listOf("书房电脑"), first.devices.map { it.name })
        assertEquals(listOf(Tracked("aaaaaaaaaa", Provider.CLAUDE_CODE, "公司", "Max", from = "书房电脑")), first.accounts)
        assertEquals(listOf(40.0), first.readings.map { it.usedPercent })

        // 没有新的就什么都不给，名单每次都是全的；有新的只给新的
        val again = SyncApi(http, phones.at, token).state(first.cursor)
        assertEquals(0 to 1, again.readings.size to again.accounts.size)
        assertEquals(first.cursor, again.cursor)
        book.record("aaaaaaaaaa", listOf(used(55.0, 3)))
        book.spend("aaaaaaaaaa", mapOf(Instant.parse("2027-01-01T07:00:00Z") to 100L))
        val more = SyncApi(http, phones.at, token).state(again.cursor)
        assertEquals(listOf(55.0) to listOf(100L), more.readings.map { it.usedPercent } to more.usage.map { it.tokens })
        // 同一个钟头的数字变了，要再给一次
        book.spend("aaaaaaaaaa", mapOf(Instant.parse("2027-01-01T07:00:00Z") to 250L))
        assertEquals(listOf(250L) to 0, SyncApi(http, phones.at, token).state(more.cursor).let { it.usage.map { u -> u.tokens } to it.readings.size })
        // 认不出的游标给全部
        for (odd in listOf("abc", "zzzzzz:99", ":", "")) assertEquals(2, SyncApi(http, phones.at, token).state(odd).readings.size, odd)
    }

    @Test fun strangersGetNothing() = runBlocking {
        phones.start()
        assertEquals(listOf(200, 401, 401, 401, 401), listOf(raw("/healthz"), raw("/v2/state"), raw("/v2/state", token = "yq_x"), raw("/"), raw("/v2/push", "POST", body = "{}")))
        val token = join(phones.invite().code)
        // 手机只能读
        assertEquals(listOf(403, 403, 404, 405), listOf(raw("/v2/push", "POST", token, "{}"), raw("/v2/pair", "POST", token, ""), raw("/v1/readings", token = token), raw("/v2/state", "POST", token, "{}")))
        assertEquals(listOf(400, 400, 413), listOf("不是 JSON", """{"code":"ABCDEFGH23","name":" ","os":"ios"}""", "x".repeat(70_000)).map { raw("/v2/pair/claim", "POST", body = it) })
        // 盘上没有令牌本身
        assertFalse(token in home.read("phones.json")!!)
        phones.remove(phones.state.value.phones.single().id)
        assertEquals(401, raw("/v2/state", token = token))
    }

    @Test fun codesRunOut() {
        phones.start()
        assertEquals(410, status { join("ABCDEFGH23") })
        val used = phones.invite().code
        assertEquals(200, status { join(used) })
        assertEquals(410, status { join(used) })
        val old = phones.invite().code
        assertNotEquals(old, phones.invite().code)
        assertEquals(410, status { join(old) })
        val late = phones.invite()
        assertEquals(now + 10.minutes, late.expiresAt)
        now += 11.minutes
        assertEquals(410, status { join(late.code) })
        val guessed = phones.invite().code
        repeat(5) { assertEquals(410, status { join("ABCDEFGH23") }) }
        assertEquals(410, status { join(guessed) })
    }

    @Test fun remembersPhonesAndPort() = runBlocking {
        ServerSocket(0).use { taken ->
            home.write("phones.json", """{"port":${taken.localPort}}""")
            val one = make()
            assertTrue(one.start())
            val port = one.state.value.port!!
            assertNotEquals(taken.localPort, port)
            val token = SyncApi.claim(http, one.at, ClaimRequest(one.invite().code, "手机", "ios")).token
            one.stop()
            assertNull(one.state.value.port)
            assertFailsWith<ConnectException> { SyncApi(http, "http://127.0.0.1:$port", token).state() }
            val two = make()
            assertEquals(listOf("手机"), two.state.value.phones.map { it.name })
            try { two.start(); assertEquals(port, two.state.value.port); assertEquals(1, SyncApi(http, two.at, token).state().readings.size) } finally { two.stop() }
        }
    }

    /** 和 docs/同步.md 里的例子一样，只是名字要编码。 */
    @Test fun linkLooksLikeTheDocs() {
        assertEquals("yuanque://pair?v=2&code=K7QMR2XW9D&name=%E4%B9%A6%E6%88%BF%20a%26b&at=http://192.168.1.5:8787&at=http://DESKTOP-ABC.local:8787", Phones.link("K7QMR2XW9D", "书房 a&b", listOf("http://192.168.1.5:8787", "http://DESKTOP-ABC.local:8787")))
    }

    // ---- 挑地址 ----

    @Test fun picksTheCardPhonesCanReach() {
        val wifi = Card("wlp3s0", listOf("192.168.1.5"), true, 600)
        val docker = Card("docker0", listOf("172.17.0.1"), false)
        val vm = Card("virbr0", listOf("192.168.122.1"), false)
        assertEquals(listOf("192.168.1.5"), Lan.pick(listOf(docker, vm, wifi)))
        // 有线和无线都连着：先写优先上网的那块
        assertEquals(listOf("10.0.0.8", "192.168.1.5"), Lan.pick(listOf(wifi, docker, Card("enp2s0", listOf("10.0.0.8"), true, 100))))
        // VPN 接管了上网，手机还是从 Wi-Fi 找过来；Tailscale 放最后
        assertEquals(listOf("192.168.1.5"), Lan.pick(listOf(Card("tun0", listOf("10.8.0.2"), false, 50), wifi)))
        assertEquals(listOf("192.168.1.5", "100.101.2.3"), Lan.pick(listOf(Card("tailscale0", listOf("100.101.2.3"), false), wifi)))
        // 公网地址不写
        assertEquals(emptyList(), Lan.pick(listOf(Card("eth0", listOf("8.8.8.8"), true, 0), docker)))
        // 只有虚拟网卡时，用上网走的那块
        assertEquals(listOf("172.18.0.4"), Lan.pick(listOf(Card("eth0", listOf("172.18.0.4"), false, 0), docker)))
        assertEquals(emptyList(), Lan.pick(emptyList()))
    }

    @Test fun bridgesOverRealCardsCount() {
        val net = Files.createTempDirectory("net").toFile()
        fun dir(path: String) = net.resolve(path).mkdirs()
        dir("eth0/device"); dir("br0/lower_eth0"); dir("vlan5/lower_br0"); dir("docker0/lower_veth1"); dir("veth1"); dir("virbr0")
        assertEquals(listOf(true, true, true, false, false, false), listOf("eth0", "br0", "vlan5", "docker0", "virbr0", "none").map { Lan.isReal(it, net) })
        net.deleteRecursively()
    }

    @Test fun readsTheRoutingTable() = assertEquals(
        mapOf("wlp3s0" to 600, "enp2s0" to 100),
        Lan.defaultRoutes("""
            Iface	Destination	Gateway 	Flags	RefCnt	Use	Metric	Mask		MTU	Window	IRTT
            wlp3s0	00000000	0101A8C0	0003	0	0	600	00000000	0	0	0
            wlp3s0	00000000	0101A8C0	0003	0	0	700	00000000	0	0	0
            enp2s0	00000000	0100000A	0003	0	0	100	00000000	0	0	0
            wlp3s0	0001A8C0	00000000	0001	0	0	600	00FFFFFF	0	0	0
        """.trimIndent()),
    )

    /** IPv6 不听，所以也不认。 */
    @Test fun onlyNeighboursMayAsk() = assertEquals(
        listOf(true, true, true, true, true, false, false, false, false, false),
        listOf("192.168.1.9", "10.1.2.3", "172.20.0.1", "100.100.1.1", "127.0.0.1", "8.8.8.8", "100.200.1.1", "169.254.3.4", "fd00::1", "2001:db8::1").map { Lan.isNear(InetAddress.getByName(it)) },
    )

    // ---- 直接读写连接 ----

    /** 发过去 [parts]，隔一下发一段，返回收到的全部。 */
    private fun talk(port: Int, vararg parts: String): String = Socket("127.0.0.1", port).use { s ->
        s.soTimeout = 5000
        for (part in parts) { runCatching { s.getOutputStream().write(part.toByteArray()) }; Thread.sleep(30) }
        runCatching { String(s.getInputStream().readAllBytes()) }.getOrDefault("")
    }

    /** 外面来的接上就断开，一个字节也不回，发什么都一样。 */
    @Test fun outsidersHearNothing() {
        val asked = CopyOnWriteArrayList<String>()
        val door = Endpoint.open(0, { false }) { asked += it.path; Said(200, "ok") }!!
        try {
            for (sent in listOf("", "GET /healthz HTTP/1.1\r\nHost: x\r\n\r\n", "乱写一通\r\n\r\n")) assertEquals("", talk(door.port, sent), sent)
            assertEquals(emptyList<String>(), asked)
        } finally { door.close() }
    }

    @Test fun understandsOddlySentRequests() {
        val door = Endpoint.open(0) { Said(200, "${it.method} ${it.path} ${it.query} ${it.token} ${it.body}") }!!
        fun said(vararg parts: String) = talk(door.port, *parts).let { it.substringBefore("\r\n").split(' ')[1] to it.substringAfter("\r\n\r\n") }
        try {
            assertEquals("200" to "GET /a after=1:2 t ", said("GET /a?after=1:2 HTT", "P/1.1\r\nauthorization: bearer t\r\n", "\r\n"))
            assertEquals("200" to "POST /b null null 你好", said("POST /b HTTP/1.1\r\nContent-Length: 6\r\n\r\n", "你好"))
            assertEquals("200" to "POST /c null null 你好吗", said("POST /c HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\n6;x=1\r\n你好\r\n", "3\r\n吗\r\n0\r\n\r\n"))
            assertEquals(
                listOf("400", "400", "400", "413", "413", "400"),
                listOf("GET /\r\n\r\n", "GET / HTTP/1.1\r\nbad\r\n\r\n", "POST / HTTP/1.1\r\nContent-Length: -1\r\n\r\n", "POST / HTTP/1.1\r\nContent-Length: 99999999999\r\n\r\n", "POST / HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\nfffff\r\n", "GET /${"x".repeat(20_000)} HTTP/1.1\r\n\r\n").map { sent ->
                    Socket("127.0.0.1", door.port).use { s -> s.soTimeout = 5000; s.getOutputStream().write(sent.toByteArray()); s.shutdownOutput(); String(s.getInputStream().readAllBytes()).split(' ')[1] }
                },
            )
        } finally { door.close() }
    }

    /** 关掉时，正连着还没说完的也马上断开。 */
    @Test fun closingCutsEveryoneOff() {
        val door = Endpoint.open(0) { Said(200) }!!
        Socket("127.0.0.1", door.port).use { s ->
            s.soTimeout = 3000
            s.getOutputStream().write("GET / HTTP/1.1\r\n".toByteArray())
            Thread.sleep(100)
            door.close()
            assertEquals("", runCatching { String(s.getInputStream().readAllBytes()) }.getOrElse { if (it is java.net.SocketTimeoutException) throw it else "" })
        }
        assertFailsWith<ConnectException> { Socket("127.0.0.1", door.port) }
    }

    @Test fun listensOnIpv4Only() {
        val six = InetAddress.getByName("::1")
        if (runCatching { ServerSocket(0, 1, six).close() }.isFailure) return
        val door = Endpoint.open(0) { Said(200) }!!
        try { assertFailsWith<ConnectException> { Socket(six, door.port) } } finally { door.close() }
    }
}
