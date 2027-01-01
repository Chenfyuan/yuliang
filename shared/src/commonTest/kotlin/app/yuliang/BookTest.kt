package app.yuliang

import app.yuliang.forecast.Overview
import app.yuliang.model.Account
import app.yuliang.model.Book
import app.yuliang.model.BookData
import app.yuliang.model.Ledger
import app.yuliang.model.NameProblem
import app.yuliang.model.Provider.CLAUDE_CODE
import app.yuliang.model.Provider.CODEX
import app.yuliang.model.Tracked
import app.yuliang.model.TrackedSpend
import app.yuliang.model.Trouble
import app.yuliang.model.WindowKind.FIVE_HOUR
import app.yuliang.model.WindowKind.WEEK
import app.yuliang.net.wireJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/** 账户按编号存，按“服务加名字”显示，规则在 docs/同步.md 和 docs/功能清单.md。 */
class BookTest {
    private fun claude(used: Double, ago: Int) = reading(CLAUDE_CODE, FIVE_HOUR, used, ago.minutes, 60.minutes)
    private fun Book.hour(id: String, tokens: Long) = spend(id, mapOf(NOW - 1.hours to tokens))

    @Test fun sameNameOnTwoComputersIsOneAccount() {
        val home = Book().apply {
            put(Tracked("home", CLAUDE_CODE, "公司", "Max")); record("home", listOf(claude(20.0, 30), claude(40.0, 10))); hour("home", 5)
        }
        val work = Book().apply {
            put(Tracked("work", CLAUDE_CODE, "公司", "Team", Trouble.OTHER_PROVIDER, "公司的 Mac")); record("work", listOf(claude(30.0, 20))); hour("work", 7)
            put(Tracked("other", CLAUDE_CODE)); record("other", listOf(claude(90.0, 5)))
        }
        val all = Ledger.of(home, work)
        assertEquals(listOf(Account(CLAUDE_CODE, "公司"), Account(CLAUDE_CODE)), all.lines.map { it.account })
        val line = all.lines.first()
        // 有一台读得到，就不说读不到；套餐取最近有读数的那台的
        assertEquals(listOf("home", "work") to "Max", line.ids to line.plan)
        assertNull(line.trouble)
        assertEquals(listOf(20.0, 30.0, 40.0), all.readings(line.account, FIVE_HOUR).map { it.usedPercent })
        assertEquals(12L, all.usage.single().tokens)
        assertEquals(listOf(40.0, 90.0), Overview.from(all, NOW).tools.map { 100 - it.windows.single().leftPercent!! })
        // 剩下的那台读不到时才说，并写明是哪台
        val lost = Ledger.of(work)
        assertEquals(Trouble.OTHER_PROVIDER to "公司的 Mac", lost.lines.first().let { it.trouble to it.troubleAt })
        assertEquals(listOf(Account(CLAUDE_CODE, "公司")), Overview.from(lost, NOW).unreadable)
    }

    /** 自己的账户推给后端，又从后端拿回来：编号一样，不能算两遍。 */
    @Test fun sameIdFromTwoSourcesCountsOnce() {
        val mine = Book().apply { put(Tracked("a", CODEX)); record("a", listOf(reading(CODEX, WEEK, 30.0, 5.minutes, 9.hours))); hour("a", 9) }
        val server = Book().apply { absorb(mine.data); put(Tracked("a", CODEX, from = "书房")) }
        val all = Ledger.of(mine, server)
        assertEquals(Triple(1, 1, 9L), Triple(all.lines.size, all.readings.size, all.usage.single().tokens))
        assertEquals(listOf("a"), all.lines.single().ids)
    }

    @Test fun renamingKeepsHistoryAndRemovingDropsIt() {
        val book = Book().apply { put(Tracked("a", CLAUDE_CODE)); record("a", listOf(claude(100.0, 10))); hour("a", 3) }
        book.put(book["a"]!!.copy(name = "家里"))
        assertEquals(Account(CLAUDE_CODE, "家里"), Ledger.of(book).let { l -> (l.readings.map { it.owner } + l.usage.map { it.owner } + l.ranOut.map { it.owner }).distinct().single() })
        book.remove("a")
        assertEquals(BookData(), book.data)
        assertFalse(book.record("a", listOf(claude(1.0, 0))))
    }

    /** 端给的名单是全的，少了谁就删谁；数据是增量，重复的不算新的。 */
    @Test fun absorbingAgainChangesNothing() {
        val book = Book().apply {
            put(Tracked("a", CLAUDE_CODE)); put(Tracked("b", CODEX)); record("a", listOf(claude(20.0, 10))); record("b", listOf(reading(CODEX, WEEK, 3.0)))
        }
        val copy = Book(wireJson.decodeFromString(BookData.serializer(), wireJson.encodeToString(BookData.serializer(), book.data)))
        assertEquals(book.data, copy.data)
        assertFalse(copy.absorb(BookData(book.accounts)))
        assertFalse(copy.absorb(book.data.copy(usage = emptyList(), ranOut = emptyList())))
        assertTrue(copy.absorb(BookData(book.accounts.take(1), usage = listOf(TrackedSpend("a", NOW, 4), TrackedSpend("b", NOW, 4)))))
        assertEquals(listOf("a") to listOf(20.0), copy.accounts.map { it.id } to copy.data.readings.map { it.usedPercent })
        assertEquals(listOf("a"), copy.data.usage.map { it.account })
    }

    /** 旧格式没有账户，都算在没起名字的那个上。 */
    @Test fun oldReadingsGoToTheUnnamedAccount() {
        val book = Book().apply { put(Tracked("a", CLAUDE_CODE, "公司")); put(Tracked("b", CLAUDE_CODE)) }
        assertTrue(book.recordUnnamed(listOf(claude(20.0, 10), reading(CODEX, WEEK, 3.0))))
        assertEquals(listOf("b", book.accounts.last().id), book.data.readings.map { it.account })
        assertEquals(CODEX to 10, book.accounts.last().let { it.provider to it.id.length })
        assertNotEquals(Tracked.newId(), Tracked.newId())
    }

    @Test fun oldThingsAreDropped() {
        val book = Book().apply {
            put(Tracked("a", CLAUDE_CODE)); record("a", listOf(claude(100.0, 60 * 24 * 40), claude(1.0, 60 * 24 * 20)))
            spend("a", mapOf(NOW - 32.days to 1, NOW - 30.days to 2))
        }
        book.prune(NOW)
        assertEquals(Triple(1, listOf(2L), 0), book.data.let { Triple(it.readings.size, it.usage.map { u -> u.tokens }, it.ranOut.size) })
    }

    @Test fun nameRules() {
        assertEquals("公司" to null, Tracked.clean("  公司 ") to Tracked.clean("  "))
        assertNull(Tracked.problemWith("公司", listOf(null, "家里")))
        assertEquals(NameProblem.NEEDED, Tracked.problemWith("  ", listOf(null)))
        assertNull(Tracked.problemWith("", emptyList(), first = true))
        assertEquals(NameProblem.TAKEN, Tracked.problemWith(" 公司 ", listOf("公司")))
        assertEquals(NameProblem.TOO_LONG, Tracked.problemWith("一二三四五六七八九十一二三", emptyList()))
    }
}
