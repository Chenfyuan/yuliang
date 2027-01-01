package app.yuliang

import app.yuliang.forecast.Overview
import app.yuliang.model.Account
import app.yuliang.model.Book
import app.yuliang.model.Ledger
import app.yuliang.model.Provider
import app.yuliang.model.Trouble
import app.yuliang.model.WindowKind
import app.yuliang.net.StateReply
import app.yuliang.net.wireJson
import app.yuliang.words.Wording
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

/** docs/sync-example.json 是各平台共用的样例，认不出的那几条要跳过，其余一条不少。 */
class SyncExampleTest {
    @Test fun readsTheSharedExample() {
        val state = wireJson.decodeFromString<StateReply>(File("../docs/sync-example.json").readText())
        assertEquals("书房电脑" to "windows", state.name to state.os)
        assertEquals(listOf("书房电脑", "公司的 Mac"), state.devices.map { it.name })

        val all = Ledger.of(Book().apply { absorb(state.data) })
        val work = Account(Provider.CLAUDE_CODE, "公司")
        assertEquals(
            listOf(Account(Provider.CLAUDE_CODE) to "Max", work to "Team", Account(Provider.CODEX) to "Plus", Account(Provider.KIRO) to null, Account(Provider.OPENROUTER) to null),
            all.lines.map { it.account to it.plan },
        )
        // 公司的账户有一台读得到；Codex 要重新登录；Kiro 的原因认不出，当成别的原因
        assertEquals(listOf(null, null, Trouble.SIGNED_OUT, Trouble.FAILED, null), all.lines.map { it.trouble })
        assertEquals("Codex 要在“书房电脑”上重新登录", all.lines[2].let { Wording.ZH.troubleThere(it.trouble!!, it.account, it.troubleAt!!) })
        // 11 条里有 3 条认不出：新的窗口、新的服务、名单里没有的账户
        assertEquals(8, all.readings.size)
        assertEquals(listOf(9.0, 12.5), all.readings(work, WindowKind.FIVE_HOUR).map { it.usedPercent })
        assertEquals(mapOf(Account(Provider.CLAUDE_CODE) to 184_320L, work to 10_000L, Account(Provider.CODEX) to 70_211L), all.usage.associate { it.owner to it.tokens })
        assertEquals(1, all.ranOut.size)
        assertEquals(listOf(Account(Provider.CODEX), Account(Provider.KIRO)), Overview.from(all, Instant.parse("2027-01-01T08:38:00Z")).unreadable)
    }
}
