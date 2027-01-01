package app.yuliang

import app.yuliang.model.Account
import app.yuliang.model.History
import app.yuliang.model.Provider.CLAUDE_CODE
import app.yuliang.model.Provider.CODEX
import app.yuliang.model.Source
import app.yuliang.model.WindowKind.FIVE_HOUR
import app.yuliang.model.WindowKind.WEEK
import app.yuliang.net.YuliangApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

class HistoryTest {
    private fun claude(used: Double, ago: Int, resetsIn: Int = 60) =
        reading(CLAUDE_CODE, FIVE_HOUR, used, ago.minutes, resetsIn.minutes).copy(source = Source.CLAUDE_STATUS_LINE)

    @Test fun idleSessionReportingOldNumberIsIgnored() {
        val h = History()
        assertTrue(h.add(claude(40.0, 10)))
        assertFalse(h.add(claude(25.0, 5)))
        assertFalse(h.add(claude(90.0, 4, resetsIn = -240)))
        assertEquals(40.0, h.latest.single().usedPercent)
    }

    @Test fun newWindowStartsFromZero() {
        val h = History(listOf(claude(90.0, 10, resetsIn = -5)))
        assertTrue(h.add(claude(1.0, 1, resetsIn = 295)))
        assertEquals(1.0, h.latest.single().usedPercent)
    }

    @Test fun directAnswerMayGoDown() {
        val h = History(listOf(reading(CODEX, WEEK, 80.0, 10.minutes, 3.days).copy(source = Source.CODEX_LOG)))
        assertTrue(h.add(reading(CODEX, WEEK, 20.0, 1.minutes, 3.days).copy(source = Source.CODEX_APP_SERVER)))
    }

    @Test fun unchangedReadingsCollapse() {
        val h = History()
        for (ago in 120 downTo 0) h.add(claude(40.0, ago))
        assertTrue(h.all.size < 20, "${h.all.size}")
        assertTrue(h.all.zipWithNext { a, b -> b.observedAt - a.observedAt }.all { it <= 10.minutes })
        assertEquals(NOW, h.latest.single().observedAt)
    }

    @Test fun olderReadingsFromServerSlotIn() {
        val h = History(listOf(claude(40.0, 0)))
        assertTrue(h.add(claude(20.0, 30)))
        assertFalse(h.add(claude(20.0, 30)))
        assertEquals(listOf(20.0, 40.0), h.all.map { it.usedPercent })
    }

    @Test fun pruneKeepsTheLastOne() {
        val h = History(listOf(claude(10.0, 60 * 24 * 20), claude(10.0, 60 * 24 * 19)))
        h.prune(NOW)
        assertEquals(1, h.all.size)
    }

    @Test fun serverAddressRules() {
        for (ok in listOf("https://q.example.com", "http://100.101.2.3:8787", "http://192.168.1.5:8787", "http://box.tail1234.ts.net", "http://localhost:8787")) assertNull(YuliangApi.problemWith(ok), ok)
        for (bad in listOf("http://q.example.com", "http://8.8.8.8", "q.example.com", "", "ftp://x")) assertNotNull(YuliangApi.problemWith(bad), bad)
    }

    /** 两个账户用的是同一家，数字不能混在一起。 */
    @Test fun accountsKeepTheirOwnHistory() {
        val h = History()
        assertTrue(h.add(claude(80.0, 10)))
        assertTrue(h.add(claude(5.0, 5).copy(account = "公司")))
        assertEquals(listOf(80.0, 5.0), h.latest.map { it.usedPercent })
    }
}
