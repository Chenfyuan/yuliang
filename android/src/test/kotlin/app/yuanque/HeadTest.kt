package app.yuanque

import app.yuanque.data.KeyAccount
import app.yuanque.data.Settings
import app.yuanque.data.Snapshot
import app.yuanque.view.Maker
import app.yuanque.view.Mood
import app.yuliang.model.Book
import app.yuliang.model.Provider
import app.yuliang.model.Reading
import app.yuliang.model.Source
import app.yuliang.model.Tracked
import app.yuliang.model.WindowKind
import app.yuliang.words.Wording
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/** 首页的大字先说哪一件：一天以内会用完的，最早的先说；都不急才说够用。 */
class HeadTest {
    private val now = Fakes.now
    private val zh = Maker(Wording.ZH, Fakes.zone)
    private val en = Maker(Wording.EN, Fakes.zone)

    private class Given(val provider: Provider, val readings: List<Reading>)

    /** 5 小时额度，一路用到 [used]，[reset] 以后重置。 */
    private fun short(p: Provider, used: Double, reset: Duration, over: Duration = 2.hours) =
        Given(p, (0..4).map { i -> Reading(p, WindowKind.FIVE_HOUR, now - 1.minutes - over * ((4 - i) / 4.0), Source.OFFICIAL_API, usedPercent = used * (i + 1) / 5, resetsAt = now + reset) })

    private fun flat(p: Provider, w: WindowKind, used: Double, reset: Duration, ago: Duration = 1.minutes) =
        Given(p, listOf(Reading(p, w, now - ago, Source.OFFICIAL_API, usedPercent = used, resetsAt = now + reset)))

    private fun money(p: Provider, unit: String, left: Double, perDay: Double) =
        Given(p, (0..6).map { d -> Reading(p, WindowKind.BALANCE, now - d.days - 1.minutes, Source.OFFICIAL_API, balance = left + perDay * d, unit = unit) })

    private fun shot(vararg some: Given): Snapshot {
        val book = Book()
        val keys = some.map { g -> Tracked("k${g.provider}", g.provider).also { book.put(it); book.record(it.id, g.readings) }.let { KeyAccount(it) } }
        return Snapshot.of(Settings(keys = keys), mapOf(Snapshot.PHONE to book))
    }

    private fun Maker.head(s: Snapshot) = board(s, now).head.let { listOf(it.first, it.second, it.detail) }

    /** 在用的那个还早，别的快用完了：先说快用完的，和列表对得上。 */
    @Test fun soonestFirst() {
        assertEquals(listOf("MiniMax", "还能用 1 小时 36 分", "18:14 用完，18:48 重置。中间先换 GitHub Copilot。OpenRouter 的余额也只够用约 17 小时。"), zh.head(Fakes.solo))
        assertEquals(listOf("MiniMax", "1 h 36 min left", "Runs out at 18:14, resets at 18:48. Use GitHub Copilot in between. The OpenRouter balance lasts only about 17 h."), en.head(Fakes.solo))
        assertEquals("MINIMAX/", zh.board(Fakes.solo, now).head.account)
    }

    @Test fun balanceFirst() {
        val s = shot(money(Provider.OPENROUTER, "USD", 3.1, 6.0), flat(Provider.GLM, WindowKind.WEEK, 20.0, 90.hours))
        assertEquals(listOf("OpenRouter", "余额还能用约 12 小时", "余额还有 $3.10。到时可以换智谱 GLM。"), zh.head(s))
    }

    /** 没有套餐可换：有余额的先用余额，都没有才说谁最早回来。 */
    @Test fun nothingElse() {
        val glm = short(Provider.GLM, 80.0, 3.hours)
        val kimi = flat(Provider.KIMI_CODE, WindowKind.FIVE_HOUR, 100.0, 150.minutes)
        assertTrue(zh.head(shot(glm, kimi, money(Provider.DEEPSEEK, "CNY", 36.8, 0.5)))[2]!!.endsWith("中间可以先用 DeepSeek，余额还有 ¥36.80。"))
        assertTrue(zh.head(shot(glm, kimi))[2]!!.endsWith("其他几家到时也不够用，最早是 Kimi Code，19:08 重置。"))
        assertTrue(en.head(shot(glm, kimi))[2]!!.endsWith("Your other tools will be out by then too. Kimi Code is back first: resets at 19:08."))
        assertTrue(zh.head(shot(glm, flat(Provider.KIMI_CODE, WindowKind.FIVE_HOUR, 100.0, 4.hours)))[2]!!.endsWith("其他几家到时也不够用。"))
        // 只有这一家时不提别的
        assertEquals(2, zh.head(shot(glm))[2]!!.count { it == '，' || it == '。' })
    }

    /** 桌边画面说的和首页是同一件事，时刻放最大。夜里调暗。 */
    @Test fun desk() {
        fun Maker.desk(s: Snapshot) = desk(s, board(s, now), now)
        zh.desk(Fakes.solo).run {
            assertEquals(listOf("MiniMax 能用到", "18:14", "还有 1 小时 36 分", "18:48 重置。中间先换 GitHub Copilot。OpenRouter 的余额也只够用约 17 小时。"), listOf(lead, hero, tail, detail))
            assertEquals(listOf(39, Mood.LOW, false), listOf(left, mood, night))
            assertEquals(listOf("COPILOT/", "OPENROUTER/", "DEEPSEEK/").sorted(), rest.map { it.id }.sorted())
        }
        assertEquals(listOf("MiniMax lasts until", "18:14", "1 h 36 min left"), en.desk(Fakes.solo).run { listOf(lead, hero, tail) })
        assertEquals(listOf("Claude Code 用完了，等到", "18:03", "还要等 1 小时 25 分", "现在先用 Codex。", Mood.OUT), zh.desk(Fakes.out).run { listOf(lead, hero, tail, detail, mood) })
        assertEquals(listOf("", "眼下都够用", Mood.OK), zh.desk(Fakes.plans).run { listOf(lead, hero, mood) })
        val purse = shot(money(Provider.OPENROUTER, "USD", 3.1, 6.0), flat(Provider.GLM, WindowKind.WEEK, 20.0, 90.hours))
        assertEquals(listOf("OpenRouter 余额还能用", "约 12 小时", "余额还有 $3.10"), zh.desk(purse).run { listOf(lead, hero, tail) })
        // 只有一家、好几天以后才用完的，写那一天
        val one = shot(Given(Provider.COPILOT, listOf(Reading(Provider.COPILOT, WindowKind.MONTH, now - 17.hours, Source.OFFICIAL_API, usedPercent = 10.0, resetsAt = now + 20.days), Reading(Provider.COPILOT, WindowKind.MONTH, now - 1.minutes, Source.OFFICIAL_API, usedPercent = 30.0, resetsAt = now + 20.days))))
        assertEquals("GitHub Copilot 能用到", zh.desk(one).lead)
        val late = now + 8.hours
        assertTrue(zh.desk(Fakes.solo, zh.board(Fakes.solo, late), late).night)
    }

    @Test fun calm() {
        assertEquals(listOf("眼下都够用", null, "照现在的速度，最早是 Kimi Code，1 月 11 日用完，1 月 21 日重置。今天还能放开用 2.4%。"), zh.head(Fakes.plans))
        assertEquals(listOf("眼下都够用", null, "智谱 GLM 今天的份额用完了，再用就占后面几天的。今天可以多用 Kimi Code。"), zh.head(Fakes.spent))
        // 早先用完的今天就回来，说一声；别处还有用不了的，就不说“都”
        val back = zh.head(shot(short(Provider.GLM, 10.0, 3.hours), flat(Provider.KIMI_CODE, WindowKind.FIVE_HOUR, 100.0, 2.hours)))
        assertTrue("都" !in back[0]!! && back[2]!!.endsWith("Kimi Code 用完了，18:38 重置。"))
    }

    /** 分到今天的只剩零头时不写百分之零点几；一年期的套餐不按天分。 */
    @Test fun smallShares() {
        val copilot = zh.board(Fakes.solo, now).accounts.first { it.id == "COPILOT/" }
        assertEquals("今天的快用完了", copilot.note)
        assertEquals(listOf("今天的份额", "快用完了", Mood.LOW), copilot.today!!.run { listOf(title, value, mood) })
        assertNull(zh.board(Fakes.plans, now).accounts.first { it.id == "MIMO/" }.today)
        val thin = shot(Given(Provider.COPILOT, listOf(Reading(Provider.COPILOT, WindowKind.MONTH, now - 17.hours, Source.OFFICIAL_API, usedPercent = 80.0, resetsAt = now + 30.days), Reading(Provider.COPILOT, WindowKind.MONTH, now - 1.minutes, Source.OFFICIAL_API, usedPercent = 80.1, resetsAt = now + 30.days))))
        assertEquals("今天省着用", zh.board(thin, now).accounts.single().note)
    }
}
