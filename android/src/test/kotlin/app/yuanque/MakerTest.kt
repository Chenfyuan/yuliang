package app.yuanque

import app.yuanque.data.Snapshot
import app.yuanque.view.Maker
import app.yuanque.view.Mood
import app.yuanque.view.Range
import app.yuanque.words.A
import app.yuanque.words.amount
import app.yuliang.words.Wording
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 同一份数据，中文和英文各说什么。数字和设计图对得上。 */
class MakerTest {
    private val zh = Maker(Wording.ZH, Fakes.zone)
    private val en = Maker(Wording.EN, Fakes.zone)
    private fun Maker.board(s: Snapshot) = board(s, Fakes.now)

    @Test fun home() {
        val b = zh.board(Fakes.home)
        assertEquals(listOf("Claude Code", "还能用 1 小时 3 分", "17:41 用完，18:03 重置。中间先换 Codex。"), b.head.run { listOf(first, second, detail) })
        assertEquals("Claude Code 还能用约 1 小时", b.head.rough)
        assertEquals(listOf("Claude Code 22% 17:41 用完 每周剩 61%，今天可用 10%", "Codex 64% 周一 21:38 重置 5 小时剩 88%，今天可用 15%", "Kiro 41% 2 月 1 日重置 今天可用 1.3%"), b.quotas.map { "${it.title} ${it.main!!.percent} ${it.main!!.fate} ${it.note}" })
        assertEquals(listOf("OpenRouter $12.40", "DeepSeek ¥36.80"), b.money.map { "${it.title} ${it.money}" })
        assertEquals(listOf("还能用", "约 1 小时", "17:41 用完，换 Codex"), b.quotas[0].main!!.run { listOf(lead, hero, tail) })
        assertEquals(listOf("撑得到重置", "周一 21:38", "每周额度剩 64%"), b.quotas[1].main!!.run { listOf(lead, hero, tail) })
        assertEquals("书房电脑，刚刚更新", b.quotas[0].from)
        assertNull(b.notice)

        val e = en.board(Fakes.home)
        assertEquals(listOf("Claude Code", "1 h 3 min left", "Runs out at 17:41, resets at 18:03. Use Codex in between."), e.head.run { listOf(first, second, detail) })
        assertEquals("Claude Code: about 1 h left", e.head.rough)
        assertEquals(listOf("Time left", "About 1 h", "Runs out at 17:41, then Codex"), e.quotas[0].main!!.run { listOf(lead, hero, tail) })
        assertEquals(listOf("Lasts until reset", "Mon at 21:38", "Weekly limit: 64% left"), e.quotas[1].main!!.run { listOf(lead, hero, tail) })
    }

    /** 换了供应商：先说眼下能用哪个，旧数字变淡、写明是什么时候的，不拿来预测。 */
    @Test fun switched() {
        val b = zh.board(Fakes.switched)
        assertEquals("先用 Codex" to "每周额度还剩 64%", b.head.first to b.head.second)
        assertEquals("“书房电脑”上的 Claude Code 正在用其他供应商", b.notice!!.title)
        val claude = b.quotas.last()
        assertTrue(claude.faded && claude.title == "Claude Code")
        assertEquals("上次读到：今天 16:12", claude.note)
        assertEquals(Mood.OK, claude.main!!.mood)
        assertTrue("Claude Code" !in b.lanes.map { it.name })
    }

    @Test fun offline() {
        val b = zh.board(Fakes.offline)
        assertEquals(listOf("书房电脑", "3 小时 3 分没有消息"), b.head.run { listOf(first, second) })
        assertEquals("电脑可能关机、睡着或断网了", b.notice!!.title)
        assertTrue(b.quotas.all { it.faded } && b.money.none { it.faded } && b.lanes.isEmpty())
        // 过了重置时间也不当成满的
        assertEquals("已经重置", b.quotas.first { it.name == "Codex" }.quotas.first { it.title == "5 小时额度" }.resets)
    }

    @Test fun out() {
        val b = zh.board(Fakes.out)
        assertEquals(listOf("Claude Code 用完了", "还要等 1 小时 25 分"), b.head.run { listOf(first, second) })
        assertEquals(listOf("还要等", "约 1 小时", "18:03 重置，先用 Codex"), b.quotas.first().main!!.run { listOf(lead, hero, tail) })
        assertEquals(Mood.OUT, b.quotas.first().main!!.mood)
    }

    @Test fun manyAccounts() {
        val b = zh.board(Fakes.many)
        assertEquals(listOf("Claude Code", "Claude Code · 公司"), b.accounts.take(2).map { it.title })
        // 有额度的都有一条时间线，画几条由小组件看着办
        assertEquals(b.quotas.count { !it.faded }, b.lanes.size)
        assertEquals("Claude Code", b.lanes.first().name)
        assertTrue(b.lanes.any { it.name == "Claude · 公司" })
        // 两台电脑里只有一台出问题，说的是那一台
        assertEquals("Codex · 开源项目维护用的 要在“公司笔记本”上重新登录", b.notice!!.title)
    }

    @Test fun hiddenLeavesTheVerdict() {
        val s = Snapshot(Fakes.home.settings.copy(hidden = setOf("CLAUDE_CODE/")), Fakes.home.ledger, Fakes.home.feeds)
        val b = zh.board(s)
        assertEquals(listOf("CLAUDE_CODE/"), b.hidden.map { it.id })
        assertEquals("额度够用", b.head.first)
        assertTrue(b.lanes.none { it.name == "Claude Code" })
    }

    @Test fun details() {
        val d = zh.detail(Fakes.home, "CLAUDE_CODE/", Fakes.now)
        assertEquals("5 小时额度", d.trendTitle)
        assertNotNull(d.trend)
        assertTrue(d.watch!!.note.contains("18:03 自动结束"))
        // 撑得到重置的没什么好盯
        assertNull(zh.detail(Fakes.home, "CODEX/", Fakes.now).watch)
        assertTrue(zh.detail(Fakes.watching, "CLAUDE_CODE/", Fakes.now).watch!!.on)

        val u = zh.usage(Fakes.home, Range.WEEK, Fakes.now)
        assertEquals(7, u.bars.size)
        assertTrue(u.bars.maxOf { it.parts.sum() } <= u.top && u.bars.last().now)
        assertEquals("1 次" to "都是 Claude Code 的 5 小时额度", u.ranOut to u.ranOutNote)
        assertEquals("还没有用量", zh.usage(Fakes.onlyMoney, Range.WEEK, Fakes.now).totalTitle)
    }

    /** 只有手机、没有电脑时，首页、账户页和用量页都用手机自己查到的数。 */
    @Test fun phoneAlone() {
        val board = zh.board(Fakes.solo)
        assertEquals(listOf("72%", "39%"), board.quotas.map { it.main!!.percent })
        assertEquals(listOf("约 17 小时", "约 18 天"), board.money.map { it.moneyFate })
        assertTrue(board.accounts.all { it.from.startsWith("这台手机") })
        val u = zh.usage(Fakes.solo, Range.WEEK, Fakes.now)
        assertEquals(null to listOf("OpenRouter" to "$26.90", "DeepSeek" to "¥14.40"), u.total to u.spent)
        assertEquals("照最近 7 天的花法，还能用约 17 小时。", board.accounts.single { it.id == "OPENROUTER/" }.moneyStory)
        // 刚加上，还算不出来
        val head = zh.board(Fakes.onlyMoney, Fakes.now).head
        assertEquals(Triple("OpenRouter", "余额 $3.10", "再用一天，就能算出还能用多久。"), Triple(head.first, head.second, head.detail))
        // 每一家都要有打开网页的按钮；中转站的网址是用户自己填的，没有
        assertEquals(listOf("NEW_API"), zh.services(Fakes.fresh).filter { it.own }.map { it.id })
        assertTrue(zh.services(Fakes.fresh).filter { !it.own }.all { s -> s.pages.size == s.hosts.size && s.pages.isNotEmpty() && s.pages.all { it.startsWith("https://") } && (s.hosts.size == 1 || s.hosts.size == s.choices.size) })
        assertEquals("api.deepseek.com", zh.detail(Fakes.solo, "DEEPSEEK/", Fakes.now).host)
        // 硅基流动国内版的余额接口停了，不让人白填
        assertEquals(listOf("api.siliconflow.com") to emptyList<String>(), zh.services(Fakes.fresh).single { it.id == "SILICONFLOW" }.let { it.hosts to it.choices })
    }

    /** 手机先有的三家：MiMo 的一期可能是一年，不说“本月”；Key 不能用了要说怎么办；接口不是官方公开的要写明。 */
    @Test fun plans() {
        val board = zh.board(Fakes.plans)
        assertEquals(listOf("智谱 GLM 53%", "Kimi Code 50%", "小米 MiMo 85%"), board.quotas.map { "${it.title} ${it.main!!.percent}" }.sorted().let { some -> listOf("智谱 GLM", "Kimi Code", "小米 MiMo").map { n -> some.single { it.startsWith(n) } } })
        val mimo = board.account("MIMO/")!!
        assertEquals("套餐额度", mimo.main!!.title)
        assertTrue("本月" !in mimo.toString() + zh.detail(Fakes.plans, "MIMO/", Fakes.now))
        assertEquals("DeepSeek 的 Key 不能用了" to "换一个新的就能接着查，以前的记录都还在。", board.account("DEEPSEEK/")!!.trouble!!.let { it.title to it.body })
        // Key 不能用了马上在概览里说，中文名两边不多空一格
        assertEquals("DeepSeek 的 Key 不能用了", board.notice!!.title)
        assertTrue(Regex("\\p{IsHan} \\p{IsHan}").containsMatchIn(board.head.toString()).not())
        assertEquals("打开智谱 GLM 的网页，新建一个 Key", zh.services(Fakes.fresh).single { it.id == "GLM" }.step)
        assertEquals(listOf("GLM", "KIMI_CODE"), zh.services(Fakes.fresh).filter { it.caution != null }.map { it.id })
        assertEquals(listOf(true, false, false, false), listOf(zh.nap(Fakes.plans, true), zh.nap(Fakes.plans, false), zh.nap(Fakes.fresh, true), zh.nap(Fakes.example, true)))
    }

    /** 小组件上写明几点读的；读不到的写几个字的原因，数字还当真的不写。 */
    @Test fun widgets() {
        val board = zh.board(Fakes.plans)
        assertEquals("16:37 读到", board.read)
        assertEquals(listOf(null, null, null, "Key 不能用了"), listOf("GLM/", "KIMI_CODE/", "MIMO/", "DEEPSEEK/").map { board.account(it)!!.why })
        assertEquals("在用其他供应商" to "16:12 读到", zh.board(Fakes.switched).account("CLAUDE_CODE/")!!.let { it.why to it.read })
        // 全都旧了，标题里已经写了是几点的
        assertEquals("电脑没有消息" to "", zh.board(Fakes.offline).let { it.account("CODEX/")!!.why to it.read })
        // 眼下用完了的，不说今天还能用多少
        assertEquals("每周剩 64%", zh.board(Fakes.out).account("CLAUDE_CODE/")!!.note)
        assertEquals("Read 16:37", en.board(Fakes.solo).read)
        assertEquals(listOf("今天还能放开用", "每周剩 61%"), zh.board(Fakes.home).account("CLAUDE_CODE/")!!.today!!.let { listOf(it.title, it.tail) })
    }

    /** 二十一家分四组，名字、别的叫法都搜得到。能建只读令牌的不说“也能花余额”。 */
    @Test fun services() {
        val all = zh.services(Fakes.fresh)
        assertEquals(listOf("编程套餐" to 7, "API 余额" to 11, "中转站" to 2, "网页抓取" to 1), all.groupBy { it.group }.map { it.key to it.value.size })
        assertEquals(listOf("COPILOT", "NANO_GPT", "DEEPINFRA", "KILO", "APIYI"), all.filter { !it.spends }.map { it.id })
        fun find(text: String) = all.filter { it.matches(text) }.map { it.id }
        assertEquals(listOf("GLM"), find("zhipu"))
        assertEquals(listOf("KIMI_CODE", "MOONSHOT"), find("月之暗面"))
        assertEquals(listOf("NEW_API", "APIYI"), find("中转"))
        assertEquals(emptyList<String>(), find("没有这一家"))
        assertEquals(listOf("$5.50", "1,500 点", "88.50"), listOf("USD" to 5.5, "points" to 1500.0, "" to 88.5).map { (unit, n) -> Wording.ZH.amount(n, unit) })
    }

    /** 英文界面里不能漏出一个汉字。用户自己起的名字除外。 */
    @Test fun englishIsEnglish() {
        val own = listOf("书房电脑", "公司笔记本", "公司", "开源项目维护用的")
        for (s in listOf(Fakes.home, Fakes.switched, Fakes.offline, Fakes.out, Fakes.many, Fakes.money, Fakes.example, Fakes.watching, Fakes.fresh, Fakes.solo, Fakes.onlyMoney, Fakes.plans)) {
            val all = listOf(en.board(s), en.services(s).map { it.copy(also = "") }, en.official(), en.settings(s, Fakes.now, "2.0.0", false).endpoints, Range.entries.map { en.usage(s, it, Fakes.now) }, s.ledger.lines.map { en.detail(s, "${it.account.provider}/${it.account.name.orEmpty()}", Fakes.now) })
            val text = own.fold(all.toString()) { t, name -> t.replace(name, "") }
            assertEquals("", Regex("""\p{IsHan}[^,)]*""").findAll(text).joinToString { it.value })
        }
    }

    /** 两种语言填的空要一样，英文里不能有中文标点。 */
    @Test fun words() = A.entries.forEach { w ->
        fun blanks(t: String) = Regex("""\{\w+\}""").findAll(t).map { it.value }.toSet()
        assertEquals(w.key, blanks(w.zh), blanks(w.en))
        w.one?.let { assertEquals(w.key, blanks(w.en), blanks(it)) }
        assertTrue(w.key, Regex("""[\p{IsHan}，。：；？！]""").containsMatchIn(w.en).not())
    }
}
