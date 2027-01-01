package app.yuliang

import app.yuliang.forecast.AlertEngine
import app.yuliang.forecast.AlertMemory
import app.yuliang.forecast.Overview
import app.yuliang.forecast.Timeline
import app.yuliang.model.Account
import app.yuliang.model.Format
import app.yuliang.model.History
import app.yuliang.model.Provider
import app.yuliang.model.Reading
import app.yuliang.model.Source
import app.yuliang.model.WindowKind
import app.yuliang.words.Language
import app.yuliang.words.Wording
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** 各平台共用的用例，在 docs/cases 里，说明见 docs/功能清单.md。结果不对先改用例，别只改这边。 */
class CasesTest {
    private val languages = mapOf("zh" to Wording.of(Language.ZH), "en" to Wording.of(Language.EN))

    private fun file(name: String) = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "docs/cases/$name.json") }.first { it.exists() }
        .let { Json.parseToJsonElement(it.readText()).jsonObject }

    private fun zone(file: JsonObject) = TimeZone.of(file.text("zone")!!)
    private fun cases(file: JsonObject) = file["cases"]!!.jsonArray.map { it.jsonObject }

    private operator fun JsonElement.get(name: String): JsonElement? = jsonObject[name]
    private fun JsonElement.text(name: String): String? = jsonObject[name]?.jsonPrimitive?.contentOrNull
    private fun JsonElement.number(name: String): Double? = jsonObject[name]?.jsonPrimitive?.contentOrNull?.toDouble()
    private fun JsonElement.time(name: String): Instant? = text(name)?.let(Instant::parse)
    private fun JsonElement.list(name: String): List<JsonObject> = (jsonObject[name] as? JsonArray).orEmpty().map { it.jsonObject }

    private fun reading(r: JsonObject, provider: Provider, name: String? = null) = Reading(
        provider, WindowKind.valueOf(r.text("window")!!), r.time("observedAt")!!, r.text("source")?.let(Source::valueOf) ?: Source.OFFICIAL_API,
        r.number("usedPercent"), r.number("used"), r.number("limit"), r.number("balance"), r.text("unit"), r.time("resetsAt"), name,
    )

    private fun owner(a: JsonObject) = Account(Provider.valueOf(a.text("provider")!!), a.text("name"))
    private fun key(a: Account) = a.provider.name + a.name?.let { "/$it" }.orEmpty()

    private fun overview(accounts: List<JsonObject>, now: Instant): Overview {
        val lost = accounts.filter { it["unreadable"]?.jsonPrimitive?.boolean == true }.map(::owner).toSet()
        return Overview.from(accounts.flatMap { a -> owner(a).let { o -> a.list("readings").map { reading(it, o.provider, o.name) } } }, now) { it in lost }
    }

    private fun near(expected: Double?, actual: Double?, what: String) =
        assertTrue(expected == null && actual == null || expected != null && actual != null && abs(expected - actual) <= 0.1, "$what：要 $expected，得到 $actual")

    private fun near(expected: Instant?, actual: Instant?, what: String) =
        assertTrue(expected == null && actual == null || expected != null && actual != null && (expected - actual).absoluteValue <= 1.seconds, "$what：要 $expected，得到 $actual")

    @Test fun history() = cases(file("history")).forEach { case ->
        val history = History()
        case.list("readings").forEach { history.add(reading(it, Provider.CLAUDE_CODE)) }
        assertEquals(case.list("expect").map { it.time("observedAt") to it.number("usedPercent") }, history.all.map { it.observedAt to it.usedPercent }, case.text("name"))
    }

    @Test fun overviews() {
        val file = file("overview")
        for (case in cases(file)) {
            val (name, now) = case.text("name")!! to case.time("now")!!
            val expect = case["expect"]!!
            val got = overview(case.list("accounts"), now)

            assertEquals(expect.list("accounts").map { it.text("account") to it.text("tightest") }, got.tools.map { key(it.owner) to it.tightest?.kind?.name }, name)
            expect.list("accounts").zip(got.tools).forEach { (a, tool) ->
                assertEquals(a.list("windows").map { listOf(it.text("window"), it.text("outlook"), it["idle"] != null) }, tool.windows.map { listOf(it.kind.name, it.forecast.outlook.name, it.idle) }, name)
                a.list("windows").zip(tool.windows).forEach { (w, window) ->
                    near(w.number("left"), window.leftPercent, "$name 剩多少")
                    near(w.time("runsOutAt"), window.forecast.runsOutAt.takeIf { w.text("outlook") == "RUNS_OUT" }, "$name 几点用完")
                    near(w.time("resetsAt"), window.resetsAt, "$name 几点重置")
                }
            }
            assertEquals(expect.list("balances").map { listOf(it.text("account"), it.number("amount"), it.text("unit")) }, got.balances.map { listOf(key(it.owner), it.amount, it.unit) }, name)
            assertEquals(expect["advice"]!!.let { listOf(it.text("kind"), it.text("account"), it.text("switchTo")) }, got.advice.let { listOf(it.kind.name, it.current?.let(::key), it.next?.let(::key)) }, name)

            val timeline = Timeline.of(got, now, zone(file))
            assertEquals(
                expect.list("timeline").map { it.text("account") to it["minutes"]!!.jsonArray.map { part -> part.jsonArray.map { p -> p.jsonPrimitive.content } } },
                timeline.lanes.map { lane -> key(lane.owner) to lane.stretches.map { listOf(it.kind.name) + listOf(it.from, it.to).map { x -> (x * 360).roundToInt().toString() } } }, name,
            )
            for ((language, say) in languages) {
                assertEquals(expect["headline"]!![language]!!.jsonArray.map { it.jsonPrimitive.content }, say.headline(got, now, zone(file)).let { listOf(it.title, it.detail) }, name)
                assertEquals(expect.list("timeline").map { it["spoken"]!!.text(language) }, timeline.lanes.map { say.lane(it, now, zone(file)) }, name)
            }
        }
    }

    @Test fun alerts() {
        val file = file("alerts")
        val levels = mapOf(AlertEngine.SOON to "SOON", AlertEngine.LOW to "LOW", AlertEngine.GONE to "OUT", AlertEngine.BACK to "BACK")
        for (case in cases(file)) {
            var memory = AlertMemory()
            case.list("steps").zip(case["expect"]!!.jsonArray).forEachIndexed { i, (step, wanted) ->
                val now = step.time("now")!!
                val seen = overview(step.list("accounts"), now)
                val (next, fired) = AlertEngine.evaluate(memory, seen, now)
                memory = next
                val got = fired.map { a -> listOf(key(a.owner), a.window.name, levels[a.level]) + languages.values.flatMap { say -> say.alert(a, seen, now, zone(file)).let { listOf(it.title, it.text) } } }
                val expect = wanted.jsonArray.map { e -> listOf(e.text("account"), e.text("window"), e.text("level")) + languages.keys.flatMap { l -> e["says"]!![l]!!.jsonArray.map { it.jsonPrimitive.content } } }
                assertEquals(expect, got, "${case.text("name")} 第 ${i + 1} 步")
            }
        }
    }

    @Test fun formats() {
        val file = file("format")
        for (case in cases(file)) for ((language, say) in languages) {
            fun at(name: String) = case.time(name)!!
            val got = when (val what = case.text("do")) {
                "duration" -> say.duration((case.number("minutes")!! * 60).seconds)
                "resets" -> say.resets(at("at"), at("now"), zone(file))
                "runsOut" -> say.runsOut(at("at"), at("now"), zone(file))
                "usableAgain" -> say[app.yuliang.words.W.USABLE_AGAIN, "when" to say.whenAt(at("at"), at("now"), zone(file))]
                "past" -> say.past(at("at"), at("now"), zone(file))
                "updated" -> say.updated(at("at"), at("now"))
                "tokens" -> say.tokens(case["n"]!!.jsonPrimitive.long)
                "percent" -> say.percent(case.number("left"))
                "money" -> Format.money(case.number("amount")!!, case.text("unit")!!)
                "share" -> say.share(case["share"]!!.jsonPrimitive.double)
                "names" -> case["names"]!!.jsonArray.map { it.jsonPrimitive.content.split(" · ") }.map { parts -> Account(Provider.entries.first { it.displayName == parts[0] }, parts.getOrNull(1)) }.let(say::names)
                "provider" -> say.name(Provider.valueOf(case.text("provider")!!))
                else -> fail("不认识的用例：$what")
            }
            val wanted = case["expect"]!!.text(language)!!
            // 我们这边给的都是能单独放一行的话，英文第一个字母已经大写；用例里写的是放在句子中间的样子
            val inside = case.text("do") in setOf("resets", "runsOut", "usableAgain", "updated")
            assertEquals(if (inside && language == "en") wanted.replaceFirstChar { it.uppercase() } else wanted, got, "$case")
        }
    }
}
