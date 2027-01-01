package app.yuliang.server

import io.ktor.client.HttpClient
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class ServerTest {
    private val path = Files.createTempDirectory("yuanque").resolve("t.db").toString()
    private var now = Instant.parse("2027-01-15T06:20:00Z")
    private val clock = object : Clock { override fun now() = this@ServerTest.now }
    private val book = Book(path, clock)

    private fun test(work: suspend ApplicationTestBuilder.() -> Unit) = testApplication { application { yuanque(book, "我的后端") }; work() }

    private suspend fun HttpClient.send(path: String, token: String?, body: String): HttpResponse = post(path) { token?.let(::bearerAuth); contentType(ContentType.Application.Json); setBody(body) }

    private suspend fun HttpClient.state(token: String, after: String? = null): JsonObject =
        get("/v2/state" + (after?.let { "?after=$it" } ?: "")) { bearerAuth(token) }.also { assertEquals(HttpStatusCode.OK, it.status) }.let { Json.parseToJsonElement(it.bodyAsText()).jsonObject }

    private suspend fun HttpClient.join(role: String, name: String = "书房电脑"): String {
        val reply = send("/v2/pair/claim", null, """{"code":"${book.pairCode(role).first.lowercase()}","name":"$name","os":"windows"}""")
        assertEquals(HttpStatusCode.OK, reply.status)
        val body = Json.parseToJsonElement(reply.bodyAsText()).jsonObject
        assertEquals(role, body["for"]!!.jsonPrimitive.content)
        return body["token"]!!.jsonPrimitive.content
    }

    /** 语言环境不是 UTF-8 时，Java 自己读不出中文名字。 */
    @Test
    fun readsTheNameAsWritten() {
        val raw = Files.createTempFile("environ", "").toFile()
        fun read(text: String, charset: java.nio.charset.Charset = Charsets.UTF_8) = raw.writeBytes(text.toByteArray(charset)).let { written("YUANQUE_NAME", raw) }
        assertEquals("家里的服务器", read("LANG=C\u0000MY_YUANQUE_NAME=别的\u0000YUANQUE_NAME=家里的服务器\u0000PATH=/bin\u0000"))
        assertEquals("a=b", read("YUANQUE_NAME=a=b\u0000"))
        assertNull(read("YUANQUE_NAME= \u0000"))
        assertNull(read("YUANQUE_NAME=家里的服务器\u0000", java.nio.charset.Charset.forName("GBK")))
        assertNull(read("PATH=/bin\u0000"))
        assertNull(written("YUANQUE_NAME", java.io.File(raw.path + "-没有")))
    }

    private fun at(ago: Duration) = (now - ago).toString()

    private fun reading(account: String, percent: Number, ago: Duration = Duration.ZERO, window: String = "FIVE_HOUR", source: String = "OFFICIAL_API") =
        """{"account":"$account","window":"$window","observedAt":"${at(ago)}","source":"$source","usedPercent":$percent,"resetsAt":"2027-01-15T08:00:00Z"}"""

    private fun push(accounts: String, readings: String = "", usage: String = "", ranOut: String = "", name: String = "书房电脑") =
        """{"device":{"name":"$name","os":"windows"},"accounts":[$accounts],"readings":[$readings],"usage":[$usage],"ranOut":[$ranOut]}"""

    private fun JsonObject.texts(list: String, field: String) = this[list]!!.jsonArray.map { it.jsonObject[field]?.jsonPrimitive?.content }

    private val own = """{"id":"k3v9x1a7mq","provider":"CLAUDE_CODE","plan":"Max"}"""
    private val work = """{"id":"p8d2w6n4zt","provider":"SOMETHING_NEW","name":"公司","trouble":"SIGNED_OUT","later":1}"""

    @Test fun whatIsPushedComesBack() = test {
        val computer = client.join(Book.COMPUTER)
        val phone = client.join(Book.PHONE, "我的手机")
        val body = push("$own,$work", reading("k3v9x1a7mq", 78, 1.minutes) + "," + reading("p8d2w6n4zt", 12.5, 2.minutes, "SOME_WINDOW"),
            """{"account":"k3v9x1a7mq","hour":"2027-01-15T05:00:00Z","tokens":184320}""", """{"account":"k3v9x1a7mq","window":"FIVE_HOUR","at":"2027-01-14T06:12:00Z","resetsAt":"2027-01-14T08:03:00Z"}""")
        assertEquals("""{"accepted":4}""", client.send("/v2/push", computer, body).bodyAsText())
        assertEquals("""{"accepted":0}""", client.send("/v2/push", computer, body).bodyAsText(), "再推一遍不算新的")

        val state = client.state(phone)
        assertEquals("我的后端" to "server", state["name"]!!.jsonPrimitive.content to state["os"]!!.jsonPrimitive.content)
        // 手机不算在里面，它没有数据可看
        assertEquals(listOf<String?>("书房电脑"), state.texts("devices", "name"))
        assertEquals("""[{"id":"k3v9x1a7mq","provider":"CLAUDE_CODE","plan":"Max","from":"书房电脑"},{"id":"p8d2w6n4zt","provider":"SOMETHING_NEW","name":"公司","trouble":"SIGNED_OUT","from":"书房电脑"}]""", state["accounts"].toString())
        assertEquals("""{"account":"k3v9x1a7mq","window":"FIVE_HOUR","observedAt":"2027-01-15T06:19:00Z","source":"OFFICIAL_API","usedPercent":78,"resetsAt":"2027-01-15T08:00:00Z"}""", state["readings"]!!.jsonArray[1].toString())
        assertEquals("""[{"account":"k3v9x1a7mq","hour":"2027-01-15T05:00:00Z","tokens":184320}]""", state["usage"].toString())
        assertEquals(1, state["ranOut"]!!.jsonArray.size)
    }

    @Test fun afterACursorOnlyWhatChanged() = test {
        val token = client.join(Book.COMPUTER)
        client.send("/v2/push", token, push(own, reading("k3v9x1a7mq", 70, 9.minutes)))
        val first = client.state(token)["cursor"]!!.jsonPrimitive.content
        assertEquals(0, client.state(token, first)["readings"]!!.jsonArray.size)
        val hour = """{"account":"k3v9x1a7mq","hour":"2027-01-15T05:00:00Z","tokens":%d}"""
        client.send("/v2/push", token, push(own, reading("k3v9x1a7mq", 78), hour.format(5)))
        val next = client.state(token, first)
        assertEquals(listOf<String?>("78"), next.texts("readings", "usedPercent"))
        // 同一个钟头的数字变了，要再给一次；没变就不给
        val cursor = next["cursor"]!!.jsonPrimitive.content
        client.send("/v2/push", token, push(own, usage = hour.format(5)))
        assertEquals(0, client.state(token, cursor)["usage"]!!.jsonArray.size)
        client.send("/v2/push", token, push(own, usage = hour.format(9)))
        assertEquals(listOf<String?>("9"), client.state(token, cursor).texts("usage", "tokens"))
        // 认不出的游标给全部
        for (odd in listOf("abc", "other:5", "%20")) assertEquals(2, client.state(token, odd)["readings"]!!.jsonArray.size, odd)
    }

    @Test fun accountsNotListedAnyMoreAreForgotten() = test {
        val (one, two) = client.join(Book.COMPUTER) to client.join(Book.COMPUTER, "公司的 Mac")
        client.send("/v2/push", one, push("$own,$work", reading("k3v9x1a7mq", 78) + "," + reading("p8d2w6n4zt", 12)))
        client.send("/v2/push", two, push("""{"id":"c5r7h0j2ys","provider":"CODEX"}""", reading("c5r7h0j2ys", 5), name = "公司的 Mac"))
        client.send("/v2/push", one, push(own))
        val state = client.state(two)
        assertEquals(listOf<String?>("k3v9x1a7mq", "c5r7h0j2ys"), state.texts("accounts", "id"))
        assertEquals(setOf<String?>("k3v9x1a7mq", "c5r7h0j2ys"), state.texts("readings", "account").toSet())
        // 断开一台电脑，它的账户跟着走
        assertTrue(book.remove(book.peers().first { it.name == "书房电脑" }.id))
        assertEquals(listOf<String?>("c5r7h0j2ys"), client.state(two).texts("accounts", "id"))
        assertEquals(HttpStatusCode.Unauthorized, client.get("/v2/state") { bearerAuth(one) }.status)
    }

    @Test fun oddReadingsAreLeftOut() = test {
        val token = client.join(Book.COMPUTER)
        val readings = listOf(
            reading("k3v9x1a7mq", 10, (-6).minutes), reading("k3v9x1a7mq", 11, source = "SAMPLE"), reading("k3v9x1a7mq", 12, 10.days), reading("notlisted0", 13),
            """{"account":"k3v9x1a7mq","window":"WEEK"}""", """{"account":"k3v9x1a7mq","window":"WEEK","observedAt":"昨天","source":"OFFICIAL_API","usedPercent":5}""", "5", reading("k3v9x1a7mq", 14, (-4).minutes),
        ).joinToString(",")
        assertEquals("""{"accepted":1}""", client.send("/v2/push", token, push(own, readings)).bodyAsText())
        assertEquals(listOf<String?>("14"), client.state(token).texts("readings", "usedPercent"))
    }

    @Test fun unchangedNumbersDoNotPileUp() = test {
        val token = client.join(Book.COMPUTER)
        for (m in 30 downTo 0 step 3) client.send("/v2/push", token, push(own, reading("k3v9x1a7mq", 30, m.minutes)))
        assertEquals(listOf<String?>(at(30.minutes), at(21.minutes), at(12.minutes), at(3.minutes), at(Duration.ZERO)), client.state(token).texts("readings", "observedAt"))
    }

    @Test fun phonesOnlyLook() = test {
        val phone = client.join(Book.PHONE)
        assertEquals(HttpStatusCode.Forbidden, client.send("/v2/push", phone, push(own)).status)
        assertEquals(HttpStatusCode.Forbidden, client.send("/v2/pair", phone, "").status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/v2/state").status)
        assertEquals(HttpStatusCode.Unauthorized, client.send("/v2/push", "yq_nope", push(own)).status)
        assertEquals("ok", client.get("/healthz").bodyAsText())
    }

    @Test fun pairingCodesWorkOnce() = test {
        val computer = client.join(Book.COMPUTER)
        val reply = Json.parseToJsonElement(client.send("/v2/pair", computer, "").bodyAsText()).jsonObject
        val code = reply["code"]!!.jsonPrimitive.content
        assertEquals(now + 10.minutes, Instant.parse(reply["expiresAt"]!!.jsonPrimitive.content))
        assertTrue(Regex("[A-HJ-NP-Z2-9]{10}").matches(code), code)
        assertNotNull(book.claim(code, "我的手机", "android"))
        assertNull(book.claim(code, "又一部", "android"))
        // 过期的
        val late = book.pairCode(Book.PHONE).first
        now += 11.minutes
        assertNull(book.claim(late, "我的手机", "android"))
        // 猜错 5 次，正等着用的那个也作废
        val target = book.pairCode(Book.PHONE).first
        repeat(5) { assertEquals(HttpStatusCode.Gone, client.send("/v2/pair/claim", null, """{"code":"AAAAAAAAA$it","name":"x","os":"android"}""").status) }
        assertNull(book.claim(target, "我的手机", "android"))
        assertEquals(HttpStatusCode.BadRequest, client.send("/v2/pair/claim", null, """{"code":"$target"}""").status)
        // 给另一台电脑用的
        val other = Json.parseToJsonElement(client.send("/v2/pair", computer, """{"for":"computer"}""").bodyAsText()).jsonObject["code"]!!.jsonPrimitive.content
        assertEquals(Book.COMPUTER, book.claim(other, "公司的 Mac", "mac")!!.second)
    }

    @Test fun badBodiesAreRefused() = test {
        val token = client.join(Book.COMPUTER)
        for (bad in listOf("", "[]", "{", """{"accounts":[]}""", """{"device":{"name":"x","os":"linux"}}""")) assertEquals(HttpStatusCode.BadRequest, client.send("/v2/push", token, bad).status, bad)
        assertEquals(HttpStatusCode.PayloadTooLarge, client.send("/v2/push", token, push(own) + " ".repeat(1_000_001)).status)
    }

    @Test fun keepsDataAcrossRestartsAndDropsOldOnes() {
        val token = book.claim(book.pairCode(Book.COMPUTER).first, "书房电脑", "windows")!!.first
        fun add(body: String) = book.push(book.peerOf(token)!!, Json.parseToJsonElement(body).jsonObject)
        add(push(own, reading("k3v9x1a7mq", 20, 30.hours) + "," + reading("k3v9x1a7mq", 30, 2.hours, "WEEK")))
        val cursor = book.state("x", null)["cursor"]
        book.close()
        Book(path, clock).use {
            assertEquals(cursor, it.state("x", null)["cursor"])
            assertEquals("书房电脑", it.peerOf(token)!!.name)
            now += 20.days
            it.push(it.peerOf(token)!!, Json.parseToJsonElement(push(own, reading("k3v9x1a7mq", 40, 1.hours))).jsonObject)
            it.prune()
            // 五小时的只剩新的，每周的旧归旧，是最后一个，留着
            assertEquals(setOf<String?>("30", "40"), it.state("x", null).texts("readings", "usedPercent").toSet())
        }
        Book(Files.createTempDirectory("yuanque").resolve("t.db").toString(), clock).use { assertNotEquals(cursor, it.state("x", null)["cursor"]) }
    }
}
