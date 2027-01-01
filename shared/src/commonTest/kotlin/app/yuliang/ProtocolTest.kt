package app.yuliang

import app.yuliang.model.Account
import app.yuliang.model.Provider.CLAUDE_CODE
import app.yuliang.model.Provider.CODEX
import app.yuliang.model.Reading
import app.yuliang.model.Source
import app.yuliang.model.Tracked
import app.yuliang.model.TrackedReading
import app.yuliang.model.WindowKind.FIVE_HOUR
import app.yuliang.net.StatePush
import app.yuliang.net.DeviceInfo
import app.yuliang.net.wireJson
import kotlinx.serialization.SerializationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Instant

/** 存盘和同步的格式，各平台写的都是这个样子，见 docs/同步.md。整份样例在 jvmTest 里读。 */
class ProtocolTest {
    private val line = """{"provider":"CLAUDE_CODE","window":"FIVE_HOUR","observedAt":"2027-01-15T06:20:00.123Z","source":"CLAUDE_STATUS_LINE","usedPercent":41.5,"resetsAt":"2027-01-15T07:46:00Z"}"""

    @Test fun defaultAccountLooksTheSameAsBefore() {
        val r = wireJson.decodeFromString<Reading>(line)
        assertEquals(Account(CLAUDE_CODE), r.owner)
        assertEquals(line, wireJson.encodeToString(Reading.serializer(), r))
        val named = wireJson.encodeToString(Reading.serializer(), r.copy(account = "公司"))
        assertEquals("公司", wireJson.decodeFromString<Reading>(named).account)
    }

    /** 新版的电脑推来这边不认识的服务时，别的读数照收。 */
    @Test fun unknownItemsAreSkippedOneByOne() {
        val line = """{"account":"k3v9x1a7mq","window":"FIVE_HOUR","observedAt":"2027-01-15T06:20:00.123Z","source":"CLAUDE_STATUS_LINE","usedPercent":41.5}"""
        val unknown = listOf("FIVE_HOUR" to "DAY", "CLAUDE_STATUS_LINE" to "TELEPATHY").map { (a, b) -> line.replace(a, b) }
        fun push(readings: String) = wireJson.decodeFromString<StatePush>("""{"device":{"name":"书房","os":"linux"},"accounts":[{"id":"k3v9x1a7mq","provider":"CLAUDE_CODE"},{"id":"t1b6f8g3ek","provider":"SOMETHING_NEW"}],"readings":$readings}""")
        val got = push("[${(unknown + line + "7").joinToString(",")}]")
        assertEquals(listOf(41.5), got.readings.map { it.usedPercent })
        assertEquals(listOf(CLAUDE_CODE), got.accounts.map { it.provider })
        assertFailsWith<SerializationException> { push("7") }
        assertFailsWith<SerializationException> { wireJson.decodeFromString<StatePush>("""{}""") }
    }

    @Test fun pushLeavesOutWhatIsEmpty() {
        val push = StatePush(DeviceInfo("书房", "linux"), listOf(Tracked("t1b6f8g3ek", CODEX, plan = "Plus")))
        assertEquals("""{"device":{"name":"书房","os":"linux"},"accounts":[{"id":"t1b6f8g3ek","provider":"CODEX","plan":"Plus"}]}""", wireJson.encodeToString(StatePush.serializer(), push))
        val r = Reading(CODEX, FIVE_HOUR, Instant.parse("2027-01-15T06:20:00Z"), Source.OFFICIAL_API, usedPercent = 3.0)
        val full = push.copy(readings = listOf(TrackedReading("t1b6f8g3ek", r)))
        val text = wireJson.encodeToString(StatePush.serializer(), full)
        assertTrue(text.endsWith(""""readings":[{"account":"t1b6f8g3ek","window":"FIVE_HOUR","observedAt":"2027-01-15T06:20:00Z","source":"OFFICIAL_API","usedPercent":3.0}]}"""), text)
        assertEquals(full, wireJson.decodeFromString(StatePush.serializer(), text))
    }
}
