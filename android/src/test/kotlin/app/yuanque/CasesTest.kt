package app.yuanque

import app.yuanque.data.End
import app.yuanque.data.Settings
import app.yuanque.data.Snapshot
import app.yuanque.view.Maker
import app.yuliang.model.Account
import app.yuliang.model.Book
import app.yuliang.model.Provider
import app.yuliang.model.WindowKind
import app.yuliang.net.StateReply
import app.yuliang.words.Wording
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.time.Instant

/** 各平台共用的用例里归手机算的那一份：从端拿到的数据怎么合成账户，读不到时写什么。在 docs/cases/merge.json。 */
class CasesTest {
    private val wire = Json { ignoreUnknownKeys = true }
    private val docs = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "docs/cases") }.first { it.exists() }

    private fun account(text: String) = Account(Provider.valueOf(text.substringBefore('/')), text.substringAfter('/', "").ifEmpty { null })

    @Test
    fun merge() {
        val cases = Json.parseToJsonElement(File(docs, "merge.json").readText()).jsonObject["cases"]!!.jsonArray
        assertTrue(cases.size >= 8)
        for (case in cases.map { it.jsonObject }) {
            val name = case["name"]!!.jsonPrimitive.content
            val now = Instant.parse(case["now"]!!.jsonPrimitive.content)
            val given = case["state"]!!
            val reply = wire.decodeFromJsonElement<StateReply>(if (given is JsonPrimitive) Json.parseToJsonElement(File(docs, given.content).readText()) else given)
            val book = Book().apply { absorb(reply.data) }
            val s = Snapshot.of(Settings(ends = listOf(End("pc", reply.name, reply.os, okAt = now))), mapOf("pc" to book))
            val overview = s.overview(now)
            val views = Maker(Wording.ZH, TimeZone.of("Asia/Singapore")).board(s, now).accounts

            val got = s.ledger.lines.map { line ->
                val tool = overview.tool(line.account)
                buildMap<String, Any?> {
                    put("account", line.account)
                    put("plan", line.plan)
                    put("trouble", line.trouble?.name)
                    // 从来没有数字的没有“旧了”这回事
                    put("unreadable", s.lost(line, now) && s.ledger.readings.any { it.owner == line.account })
                    put("from", line.computers.toSet())
                    put("left", tool?.windows.orEmpty().associate { it.kind to it.leftPercent })
                    put("tokens", s.ledger.usage.filter { it.owner == line.account }.sumOf { it.tokens })
                    put("balance", overview.balances.filter { it.owner == line.account }.map { it.amount to it.unit })
                    put("zh", line.trouble?.let { Wording.ZH.troubleThere(it, line.account, line.troubleAt!!) })
                    put("en", line.trouble?.let { Wording.EN.troubleThere(it, line.account, line.troubleAt!!) })
                }
            }
            // 用例里的原因是一整句，手机上当小标题用，不带句号
            val want = case["expect"]!!.jsonArray.map { it.jsonObject }.map { e ->
                buildMap<String, Any?> {
                    put("account", account(e["account"]!!.jsonPrimitive.content))
                    put("plan", e["plan"]?.jsonPrimitive?.content)
                    put("trouble", e["trouble"]?.jsonPrimitive?.content)
                    put("unreadable", e["unreadable"]?.jsonPrimitive?.boolean ?: false)
                    put("from", e["from"]!!.jsonArray.map { it.jsonPrimitive.content }.toSet())
                    put("left", (e["left"] as? JsonObject).orEmpty().entries.associate { (k, v) -> WindowKind.valueOf(k) to v.jsonPrimitive.double })
                    put("tokens", e["tokens"]?.jsonPrimitive?.long ?: 0L)
                    put("balance", (e["balance"] as? JsonArray).orEmpty().map { it.jsonArray[0].jsonPrimitive.double to it.jsonArray[1].jsonPrimitive.content })
                    put("zh", (e["note"] as? JsonObject)?.get("zh")?.jsonPrimitive?.content?.trimEnd('。'))
                    put("en", (e["note"] as? JsonObject)?.get("en")?.jsonPrimitive?.content?.trimEnd('.'))
                }
            }
            assertEquals(name, want.size, got.size)
            want.zip(got).forEach { (w, g) -> w.keys.forEach { assertEquals("$name，${w["account"]} 的 $it", w[it], g[it]) } }

            // 界面上：旧数字变淡；有原因的，详情页里说得出来，没有数字的首页也说
            for (e in want) views.first { it.id == "${(e["account"] as Account).provider}/${(e["account"] as Account).name.orEmpty()}" }.let { v ->
                if (e["unreadable"] == true) assertTrue(name, v.faded)
                assertEquals(name, e["zh"], v.trouble?.title)
            }
        }
    }
}
