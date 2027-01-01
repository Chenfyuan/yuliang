package app.yuliang

import app.yuliang.forecast.Alert
import app.yuliang.forecast.AlertEngine
import app.yuliang.forecast.Overview
import app.yuliang.forecast.Timeline
import app.yuliang.forecast.Trend
import app.yuliang.forecast.UsageRange
import app.yuliang.forecast.UsageReport
import app.yuliang.model.Account
import app.yuliang.model.Format
import app.yuliang.model.NameProblem
import app.yuliang.model.Provider
import app.yuliang.model.Provider.CLAUDE_CODE
import app.yuliang.model.Provider.CODEX
import app.yuliang.model.Provider.KIRO
import app.yuliang.model.Reading
import app.yuliang.model.SampleData
import app.yuliang.model.Trouble
import app.yuliang.model.WindowKind
import app.yuliang.model.WindowKind.FIVE_HOUR
import app.yuliang.model.WindowKind.WEEK
import app.yuliang.net.AddressProblem
import app.yuliang.parse.Region
import app.yuliang.words.Language
import app.yuliang.words.W
import app.yuliang.words.Wording
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class WordingTest {
    private val sg = TimeZone.of("Asia/Singapore")
    private val zh = Wording.ZH
    private val en = Wording.EN
    private fun both(say: (Wording) -> String) = say(zh) to say(en)

    /** 两种语言填的是同样几样东西，少一样就会有一句话缺了数字。 */
    @Test fun bothLanguagesFillTheSameThings() {
        fun marks(text: String) = Regex("""\{(\w+)}""").findAll(text).map { it.groupValues[1] }.toSet()
        // 中文的“今天”“一种语言里用不到的零件”可以少，英文里不能冒出中文没有的
        for (w in W.entries) {
            assertEquals(marks(w.zh), marks(w.en), w.key)
            w.one?.let { assertEquals(marks(w.en), marks(it), w.key) }
        }
    }

    @Test fun numbersAndTimes() {
        val spans = listOf(0.minutes, 48.minutes, 86.minutes, 2.hours, 1.days, 77.hours)
        assertEquals(listOf("不到 1 分钟", "48 分钟", "1 小时 26 分", "2 小时", "1 天", "3 天"), spans.map(zh::duration))
        assertEquals(listOf("less than 1 min", "48 min", "1 h 26 min", "2 h", "1 day", "3 days"), spans.map(en::duration))
        assertEquals("1:06", Format.shortDuration(66.minutes))
        val times = listOf(NOW + 86.minutes, NOW + 10.hours, NOW + 72.hours, Instant.parse("2027-02-01T00:00:00Z"))
        assertEquals(listOf("15:46", "明天 00:20", "周一 14:20", "2 月 1 日"), times.map { zh.whenAt(it, NOW, sg) })
        assertEquals(listOf("15:46 重置", "明天 00:20 重置", "周一 14:20 重置", "2 月 1 日重置"), times.map { zh.resets(it, NOW, sg) })
        assertEquals(listOf("Resets at 15:46", "Resets tomorrow at 00:20", "Resets Mon at 14:20", "Resets on Feb 1"), times.map { en.resets(it, NOW, sg) })
        val before = listOf(12.minutes, 1.days, 10.days).map { NOW - it }
        assertEquals(listOf("今天 14:08", "昨天 14:20", "1 月 5 日 14:20"), before.map { zh.past(it, NOW, sg) })
        assertEquals(listOf("today at 14:08", "yesterday at 14:20", "Jan 5 at 14:20"), before.map { en.past(it, NOW, sg) })
        assertEquals("12 分钟前更新" to "Updated 12 min ago", both { it.updated(before[0], NOW) })
        assertEquals("上次读到：昨天 14:20" to "Last read yesterday at 14:20", both { it.lastRead(before[1], NOW, sg) })
        val tokens = listOf(999L, 9_999, 19_999, 1_590_000, 11_129_999, 123_999_999, 1_290_000_000)
        assertEquals(listOf("999", "9,999", "1.9 万", "159 万", "1,112 万", "1.2 亿", "12.9 亿"), tokens.map(zh::tokens))
        assertEquals(listOf("999", "9.9K", "19.9K", "1.5M", "11.1M", "123M", "1.2B"), tokens.map(en::tokens))
        assertEquals("456K", en.tokens(456_999))
        val shares = listOf(.04, .41, .5, .58, 1.0)
        assertEquals(listOf("一成", "四成", "一半", "六成", "几乎全部"), shares.map(zh::share))
        assertEquals(listOf("10%", "40%", "half", "60%", "almost all"), shares.map(en::share))
        assertEquals(listOf("$12.40", "¥36.80", "-¥3.50", "1.20 EUR"), listOf(Format.money(12.4, "USD"), Format.money(36.8, "CNY"), Format.money(-3.5, "CNY"), Format.money(1.2, "EUR")))
        assertEquals(listOf(22, 1, 0, 100), listOf(22.0, 0.4, 0.0, 100.0).map(Format::percent))
    }

    @Test fun namesAndChoices() {
        val (own, work) = Account(CLAUDE_CODE) to Account(CLAUDE_CODE, "公司")
        assertEquals("Claude Code · 公司" to "Claude · 公司", zh.title(work) to en.shortTitle(work))
        assertEquals("硅基流动" to "SiliconFlow", both { it.title(Account(Provider.SILICONFLOW)) })
        assertEquals("Claude Code、Codex、Kiro" to "Claude Code, Codex and Kiro", both { it.names(listOf(own, Account(CODEX), Account(KIRO))) })
        assertEquals("已经有一个“公司”了" to "There's already one called “公司”", both { it.nameProblem(NameProblem.TAKEN, " 公司 ") })
        for (tag in listOf("zh", "zh-CN", "zh_TW.UTF-8", "ZH-Hans")) assertEquals(Language.ZH, Language.of(tag), tag)
        for (tag in listOf("en", "en-US", "ja-JP", "", "C")) assertEquals(Language.EN, Language.of(tag), tag)
    }

    @Test fun cardLines() {
        val tools = Overview.from(listOf(reading(CODEX, FIVE_HOUR, 100.0, resetsIn = 86.minutes), reading(CODEX, WEEK, 37.0, resetsIn = 77.hours)) + SampleData.history(NOW).filter { it.provider == KIRO }, NOW).tools
        val (five, week) = tools.first().windows
        assertEquals("用完了，15:46 重置" to "Out, resets at 15:46", both { it.detail(five, NOW, zone = sg) })
        assertEquals("15:46 重置" to "Resets at 15:46", both { it.hint(five, NOW, zone = sg) })
        assertEquals("15:46 重置" to "Resets at 15:46", both { it.detail(five, NOW, old = true, zone = sg) })
        assertEquals("5 小时剩 0%，每周剩 63%" to "5-hour 0%, weekly 63%", both { it.windowsLeft(listOf(five, week)) })
        val kiro = tools.last().windows.single()
        assertEquals("剩 410，共 1,000，2 月 1 日重置" to "410 of 1,000 left, resets on Feb 1", both { it.detail(kiro, NOW, zone = TimeZone.UTC) })
        val fresh = Overview.from(listOf(reading(CODEX, FIVE_HOUR, 0.0, resetsIn = 5.hours)), NOW).tools.single().windows.single()
        assertEquals("用了才计时" to "Starts when you use it", both { it.hint(fresh, NOW, zone = sg) })
    }

    private val claude = (0..12).map { reading(CLAUDE_CODE, FIVE_HOUR, 78.0 - 22.0 * it / 12, (it * 5).minutes, 86.minutes) }
    private val codex = reading(CODEX, WEEK, 36.0, resetsIn = 77.hours)

    @Test fun englishHeadlines() {
        fun say(r: List<Reading>, lost: Boolean = false) = en.headline(Overview.from(r, NOW) { lost && it.provider == CLAUDE_CODE }, NOW, sg)
        fun line(r: List<Reading>, lost: Boolean = false) = say(r, lost).let { it.title to it.detail }
        assertEquals("Claude Code: 1 h left" to "Runs out at 15:20, resets at 15:46. Use Codex in between.", line(claude + codex))
        assertEquals(listOf("Claude Code:", "1 h", "left"), say(claude).let { listOf(it.label, it.value, it.after) })
        assertEquals("Claude Code is out, back in 1 h 26 min" to "Resets at 15:46. Use Codex for now.", line(listOf(reading(CLAUDE_CODE, FIVE_HOUR, 100.0, resetsIn = 86.minutes), codex)))
        assertEquals("No quota to show yet" to "Connect a tool and you'll see how long it will last.", line(emptyList()))
        assertEquals("Use Codex for now, 64% of its weekly limit left" to "Can't check Claude Code right now.", line(claude + codex, lost = true))
        assertEquals("Can't check Claude Code right now" to "These are the numbers from the last time it worked.", line(claude, lost = true))
    }

    @Test fun alertsInBothLanguages() {
        val o = Overview.from(claude + codex, NOW)
        fun say(w: Wording, level: Int) = w.alert(Alert(CLAUDE_CODE, FIVE_HOUR, level, NOW + 86.minutes), o, NOW, sg).let { it.title to it.text }
        assertEquals("Claude Code 快用完了" to "5 小时额度剩 22%，照现在的速度 15:20 用完，15:46 重置。中间可以先换 Codex。", say(zh, AlertEngine.SOON))
        assertEquals("Claude Code is running low" to "5-hour limit: 22% left. At this pace, it runs out at 15:20. Resets at 15:46. You can use Codex in between.", say(en, AlertEngine.SOON))
        assertEquals("Claude Code is out" to "5-hour limit used up. Resets at 15:46. You can use Codex for now.", say(en, AlertEngine.GONE))
        assertEquals("Claude Code is back" to "Your 5-hour limit has reset. Carry on where you left off.", say(en, AlertEngine.BACK))
    }

    /** 英文里不能漏下中文，也不能剩下没填的空。 */
    @Test fun nothingLeftOut() {
        val o = Overview.from(SampleData.history(NOW), NOW)
        val lanes = Timeline.of(o, NOW, sg)
        for (w in listOf(zh, en)) {
            val usage = UsageRange.entries.flatMap { range -> UsageReport.of(SampleData.usage(NOW, sg), range, NOW, sg).let { r -> r.bars.flatMap { listOf(w.barLabel(it, range), w.barTitle(it)) } + r.busiest!!.let { listOf(w.hours(it.from, it.to), w.share(it.share)) } } }
            val said = Provider.entries.flatMap { listOf(w.name(it), w.shortName(it)) } + WindowKind.entries.flatMap { listOf(w.window(it), w.quota(it)) } +
                Region.entries.map(w::region) + NameProblem.entries.map { w.nameProblem(it, "box") } + AddressProblem.entries.map(w::addressProblem) + listOf(401, 404, 500).map(w::serverStatus) +
                Trouble.entries.flatMap { listOf(w.troubleHere(it, Account(CODEX)), w.troubleThere(it, Account(CODEX), "box")) } + lanes.lanes.map { w.lane(it, NOW, sg) } + lanes.ticks.map(w::tick) + Trend.ticks(NOW - 7.days, NOW, sg).map(w::tick) +
                o.tools.flatMap { t -> t.windows.flatMap { listOf(w.hint(it, NOW), w.detail(it, NOW)) } + w.windowsLeft(t.windows) } + usage + w.percent(null) + w.left(3)
            assertEquals(emptyList(), said.filter { '{' in it || '}' in it })
            if (w === en) assertEquals(emptyList(), said.filter { text -> text.any { it.code in 0x2E80..0xFFEF } })
        }
        val timeline = Timeline.of(Overview.from(claude + codex, NOW), NOW, sg)
        assertEquals("Claude Code：15:20 用完，15:46 又能用" to "Claude Code: runs out at 15:20, available again at 15:46", both { it.lane(timeline.lanes[0], NOW, sg) })
        assertEquals("Codex：接下来 6 小时都能用" to "Codex: available for the next 6 hours", both { it.lane(timeline.lanes[1], NOW, sg) })
    }
}
