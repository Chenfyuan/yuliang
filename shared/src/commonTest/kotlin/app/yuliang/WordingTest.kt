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
import app.yuliang.words.Event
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

    @Test fun numbersAndTimes() {
        assertEquals(listOf("不到 1 分钟", "48 分钟", "1 小时 26 分", "2 小时", "3 天"), listOf(0.minutes, 48.minutes, 86.minutes, 2.hours, 77.hours).map(zh::duration))
        assertEquals(listOf("under 1 min", "48 min", "1 hr 26 min", "2 hr", "1 day", "3 days"), listOf(0.minutes, 48.minutes, 86.minutes, 2.hours, 1.days, 77.hours).map(en::duration))
        assertEquals("1:06", Format.shortDuration(66.minutes))
        val feb = Instant.parse("2027-02-01T00:00:00Z")
        val times = listOf(NOW + 86.minutes, NOW + 10.hours, NOW + 72.hours, feb)
        assertEquals(listOf("15:46", "明天 00:20", "周一 14:20", "2 月 1 日"), times.map { zh.clock(it, NOW, sg) })
        assertEquals(listOf("15:46 重置", "明天 00:20 重置", "周一 14:20 重置", "2 月 1 日重置"), times.map { zh.event(Event.RESET, it, NOW, sg) })
        assertEquals(listOf("Resets at 15:46", "Resets tomorrow at 00:20", "Resets Mon at 14:20", "Resets on Feb 1"), times.map { en.event(Event.RESET, it, NOW, sg) })
        val before = listOf(12.minutes, 1.days, 10.days).map { NOW - it }
        assertEquals(listOf("今天 14:08", "昨天 14:20", "1 月 5 日 14:20"), before.map { zh.past(it, NOW, sg) })
        assertEquals(listOf("today at 14:08", "yesterday at 14:20", "Jan 5 at 14:20"), before.map { en.past(it, NOW, sg) })
        assertEquals("12 分钟前更新" to "Updated 12 min ago", both { it.ago(before[0], NOW) })
        val tokens = listOf(9_321L, 16_000, 1_590_000, 11_120_000, 123_000_000, 1_230_000_000)
        assertEquals(listOf("9,321", "1.6 万", "159 万", "1,112 万", "1.2 亿", "12.3 亿"), tokens.map(zh::tokens))
        assertEquals(listOf("9,321", "16.0K", "1.5M", "11.1M", "123M", "1.2B"), tokens.map(en::tokens))
        assertEquals(listOf("$12.40", "¥36.80", "-¥3.50"), listOf(Format.money(12.4, "USD"), Format.money(36.8, "CNY"), Format.money(-3.5, "CNY")))
        assertEquals(listOf(22, 1, 0, 100), listOf(22.0, 0.4, 0.0, 100.0).map(Format::percent))
    }

    @Test fun namesAndChoices() {
        assertEquals("Claude Code · 公司" to "Claude Code · 公司", both { it.title(Account(CLAUDE_CODE, "公司")) })
        assertEquals("硅基流动" to "SiliconFlow", both { it.title(Account(Provider.SILICONFLOW)) })
        for (tag in listOf("zh", "zh-CN", "zh_TW.UTF-8", "ZH-Hans")) assertSame(zh, Wording.of(tag), tag)
        for (tag in listOf("en", "en-US", "ja-JP", "", "C")) assertSame(en, Wording.of(tag), tag)
    }

    @Test fun cardLines() {
        val o = Overview.from(SampleData.history(NOW), NOW)
        val claude = o.tools.first().windows
        assertEquals("15:20 用完，15:46 重置", zh.detail(claude[0], NOW, zone = sg).replace(Regex("15:\\d\\d 用完"), "15:20 用完").replace(Regex("15:\\d\\d 重置"), "15:46 重置"))
        assertTrue(Regex("Runs out at 15:\\d\\d, resets at 15:\\d\\d").matches(en.detail(claude[0], NOW, zone = sg)), en.detail(claude[0], NOW, zone = sg))
        // 旧数字不预测
        assertTrue("用完" !in zh.detail(claude[0], NOW, old = true, zone = sg))
        val kiro = o.tools.first { it.provider == KIRO }.windows.single()
        assertEquals("剩 410，共 1,000，2 月 1 日重置" to "410 of 1,000 left, resets on Feb 1", both { it.detail(kiro, NOW, zone = TimeZone.UTC) })
        val fresh = Overview.from(listOf(reading(CODEX, FIVE_HOUR, 0.0, resetsIn = 5.hours)), NOW).tools.single().windows.single()
        assertEquals("用了才计时" to "Starts when you use it", both { it.hint(fresh, NOW, zone = sg) })
    }

    @Test fun englishHeadlines() {
        fun say(vararg r: Reading, lost: Boolean = false) = en.headline(Overview.from(r.toList(), NOW) { lost && it.provider == CLAUDE_CODE }, NOW, sg).let { it.title to it.detail }
        val claude = (0..12).map { reading(CLAUDE_CODE, FIVE_HOUR, 78.0 - 22.0 * it / 12, (it * 5).minutes, 86.minutes) }.toTypedArray()
        val codex = reading(CODEX, WEEK, 36.0, resetsIn = 77.hours)
        assertEquals("Claude Code lasts 1 hr" to "Runs out at 15:20, resets at 15:46. Switch to Codex in between.", say(*claude, codex))
        assertEquals("Claude Code is used up, back in 1 hr 26 min" to "Resets at 15:46. Use Codex for now.", say(reading(CLAUDE_CODE, FIVE_HOUR, 100.0, resetsIn = 86.minutes), codex))
        assertEquals("No usage data yet" to "Add a tool to see how long you can keep going.", say())
        assertEquals("Use Codex, 64% of its weekly limit left" to "Can't read Claude Code right now.", say(*claude, codex, lost = true))
        assertEquals("Can't read Claude Code right now" to "These are the last numbers we got.", say(*claude, lost = true))
    }

    @Test fun englishAlerts() {
        val o = Overview.from((0..12).map { reading(CLAUDE_CODE, FIVE_HOUR, 78.0 - 22.0 * it / 12, (it * 5).minutes, 86.minutes) } + reading(CODEX, WEEK, 36.0, resetsIn = 77.hours), NOW)
        fun say(level: Int) = en.alert(Alert(CLAUDE_CODE, FIVE_HOUR, level, NOW + 86.minutes), o, NOW, sg).let { it.title to it.text }
        assertEquals("Claude Code is running low" to "5-hour limit: 22% left, runs out at 15:20 at this pace, resets at 15:46. Switch to Codex in between.", say(AlertEngine.SOON))
        assertEquals("Claude Code is used up" to "5-hour limit used up, resets at 15:46. Switch to Codex for now.", say(AlertEngine.GONE))
        assertEquals("Claude Code is back" to "Your 5-hour limit has reset. You can pick up where you left off.", say(AlertEngine.BACK))
    }

    /** 英文里不能漏下中文，用户自己起的名字除外。 */
    @Test fun nothingLeftInChinese() {
        val o = Overview.from(SampleData.history(NOW), NOW)
        val lanes = Timeline.of(o, NOW, sg)
        val usage = UsageRange.entries.flatMap { range -> UsageReport.of(SampleData.usage(NOW, sg), range, NOW, sg).let { r -> r.bars.flatMap { listOf(en.barLabel(it, range), en.barTitle(it)) } + r.busiest!!.let { listOf(en.hours(it.from, it.to), en.share(it.share)) } } }
        val said = Provider.entries.flatMap { listOf(en.name(it), en.shortName(it)) } + WindowKind.entries.flatMap { listOf(en.window(it), en.quota(it)) } +
            Region.entries.map(en::region) + NameProblem.entries.map(en::nameProblem) + AddressProblem.entries.map(en::addressProblem) + listOf(401, 404, 500).map(en::serverStatus) +
            Trouble.entries.flatMap { listOf(en.elsewhere(it, "box"), en.elsewhere(it, null)) } + lanes.lanes.map { en.lane(it, NOW, sg) } + lanes.ticks.map(en::tick) + Trend.ticks(NOW - 7.days, NOW, sg).map(en::tick) +
            o.tools.flatMap { t -> t.windows.flatMap { listOf(en.hint(it, NOW), en.detail(it, NOW)) } } + usage + listOf(en.today, en.unknown, en.left(3))
        assertEquals(emptyList(), said.filter { text -> text.any { it.code in 0x2E80..0xFFEF } })
        assertEquals("Claude Code: runs out at 15:20, back at 15:46", en.lane(lanes.lanes.first(), NOW, sg).replace(Regex("at 15:\\d\\d, back at 15:\\d\\d"), "at 15:20, back at 15:46"))
    }
}
