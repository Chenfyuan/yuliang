package app.yuanque.desktop.ui

import app.yuanque.desktop.D
import app.yuanque.desktop.host.AppState
import app.yuanque.desktop.host.Fix
import app.yuanque.desktop.host.LocalAccount
import app.yuanque.desktop.host.Problem
import app.yuliang.forecast.Headline
import app.yuliang.forecast.Outlook
import app.yuliang.forecast.Overview
import app.yuliang.forecast.Timeline
import app.yuliang.forecast.WindowState
import app.yuliang.model.Account
import app.yuliang.model.Format
import app.yuliang.model.Provider
import app.yuliang.model.Trouble
import app.yuliang.model.WindowKind
import app.yuliang.words.Language
import app.yuliang.words.W
import app.yuliang.words.Wording
import kotlin.time.Instant

/** OLD 是上次读到的数字，现在问不到，只用灰色。 */
enum class Level { OK, LOW, OUT, OLD }

/** 一个额度窗口在界面上的样子。 */
data class QuotaView(val kind: WindowKind, val left: Double, val leftText: String, val name: String, val label: String, val hint: String, val detail: String, val level: Level, val spoken: String)

/** 一个账户：概览上的卡片、托盘面板上的一行、侧栏里的一项和详情页，看的都是它。 */
data class AccountView(
    val account: Account,
    val title: String,
    val short: String,
    /** 这台电脑上跟踪的那个。只在别的电脑上有时是空的。 */
    val here: LocalAccount?,
    /** 还有哪些电脑在报它。 */
    val computers: List<String>,
    val plan: String?,
    val quotas: List<QuotaView>,
    /** 最先卡住你的那个额度，卡片上放大的就是它。 */
    val main: QuotaView?,
    val amount: String,
    val money: String,
    val updated: String,
    val level: Level,
    /** 为什么还没有额度。有数字时是空的。 */
    val note: String,
    val fix: Fix?,
) {
    val provider: Provider get() = account.provider
    val glyph: Glyph get() = Glyph.of(provider)
    val others: List<QuotaView> get() = quotas.filter { it != main }
    /** 侧栏最右边的字：22% 或 $12.40。 */
    val brief: String get() = main?.leftText ?: money
    val hasData: Boolean get() = main != null || money.isNotEmpty()
}

/** 概览顶上的提示：哪个账户问不到，为什么，怎么办。 */
data class TroubleView(val account: Account, val title: String, val detail: String, val fix: Fix?, val here: Boolean)

/** 主窗口和托盘看的是同一份。 */
class Board(
    val overview: Overview,
    val headline: Headline,
    val timeline: Timeline,
    /** 所有账户，侧栏里列的。 */
    val accounts: List<AccountView>,
    /** 概览和托盘面板里的，藏起来的不在里面。 */
    val shown: List<AccountView>,
    val troubles: List<TroubleView>,
) {
    val tools: List<AccountView> get() = shown.filter { it.provider.metered }
    val balances: List<AccountView> get() = shown.filter { !it.provider.metered }

    /** 首屏说的那个账户还剩多少，托盘图标画的就是它。没有数据是空的。 */
    val tightest: Double? get() = (overview.tool(headline.about) ?: overview.tools.firstOrNull())?.tightest?.leftPercent
    val level: Level get() = accounts.firstOrNull { it.account == headline.about }?.level ?: Level.OK

    fun find(account: Account): AccountView? = accounts.firstOrNull { it.account == account }

    companion object {
        fun of(state: AppState, now: Instant, words: Wording): Board {
            val everything = state.everything(now)
            val overview = state.overview(now)
            val accounts = everyone(state).map { view(state, it, everything, now, words) }.filter { a ->
                // 没装的工具不占地方，在“添加账户”里能找到
                a.hasData || a.note.isNotEmpty()
            }
            return Board(
                overview, words.headline(overview, now), Timeline.of(overview, now), accounts, accounts.filter { it.account !in state.config.hidden },
                overview.unreadable.map { trouble(state, it, everything, now, words) },
            )
        }

        private fun everyone(state: AppState): List<Account> = (state.config.accounts.map { it.account } + state.ledger.lines.map { it.account }).distinct().sortedWith(state.ledger.order)

        private fun view(state: AppState, account: Account, everything: Overview, now: Instant, words: Wording): AccountView {
            val here = state.local(account)
            val line = state.ledger.line(account)
            val link = state.link(account)
            val tool = everything.tool(account)
            val balances = everything.balances.filter { it.owner == account }
            val lost = state.ledger.isLost(account, now)
            val quotas = tool?.windows.orEmpty().map { quota(it, lost, now, words) }
            val tight = tool?.tightest
            val seen = tool?.observedAt ?: balances.maxOfOrNull { it.observedAt }
            val updated = when { seen == null -> ""; lost -> words.lastRead(seen, now); else -> words.updated(seen, now) }
            val main = quotas.firstOrNull { it.kind == tight?.kind }
            val problem = link?.problem
            return AccountView(
                account, words.title(account), if (account.name == null) words.title(account) else words.shortTitle(account), here, line?.computers.orEmpty(), link?.plan ?: line?.plan, quotas, main,
                amount = if (quotas.size == 1 && tight != null) words.amount(tight) else "",
                money = balances.joinToString("  ") { Format.money(it.amount, it.unit) }, updated = updated,
                level = main?.level ?: if (lost) Level.OLD else Level.OK,
                note = when {
                    seen != null -> ""
                    problem != null && problem != Problem.MISSING -> words.say(problem, account)
                    here == null && line?.trouble != null -> words.troubleThere(line.trouble!!, account, line.troubleAt.orEmpty())
                    else -> ""
                },
                fix = link?.fix,
            )
        }

        private fun quota(w: WindowState, old: Boolean, now: Instant, words: Wording): QuotaView {
            val left = w.leftPercent ?: 0.0
            val level = when {
                old -> Level.OLD
                w.forecast.outlook == Outlook.EXHAUSTED || left <= 5 -> Level.OUT
                w.forecast.outlook == Outlook.RUNS_OUT || left <= 20 -> Level.LOW
                else -> Level.OK
            }
            return QuotaView(w.kind, left, words.percent(w.leftPercent), words.quota(w.kind), words.window(w.kind), words.hint(w, now, old), words.detail(w, now, old), level,
                words[D.QUOTA_SPOKEN, "quota" to words.quota(w.kind), "left" to words.percent(w.leftPercent), "detail" to words.inside(words.detail(w, now, old))])
        }

        private fun trouble(state: AppState, account: Account, everything: Overview, now: Instant, words: Wording): TroubleView {
            val here = state.local(account)
            val link = state.link(account)
            val line = state.ledger.line(account)
            val why = state.troubleOf(account) ?: Trouble.FAILED
            val seen = everything.tool(account)?.observedAt ?: now
            val mine = here != null && link?.problem != null
            return TroubleView(
                account,
                if (mine) words.say(link.problem!!, account) else words.troubleThere(why, account, line?.troubleAt.orEmpty()),
                if (mine && why == Trouble.OTHER_PROVIDER) words[W.TROUBLE_SWITCHED_DETAIL] else words[if (mine) W.TROUBLE_STALE_HERE else W.TROUBLE_STALE_THERE, "past" to words.past(seen, now)],
                link?.fix.takeIf { mine && why != Trouble.OTHER_PROVIDER }, mine,
            )
        }
    }
}

/** 单独一行的话要放进句子中间：英文第一个字母改回小写。 */
fun Wording.inside(text: String): String = if (language == Language.EN) text.replaceFirstChar { it.lowercase() } else text

/** 这台电脑上为什么问不到，比同步出去的原因细一点。 */
fun Wording.say(problem: Problem, account: Account): String {
    val provider = "provider" to name(account.provider)
    return when (problem) {
        Problem.SILENT -> get(D.PROBLEM_SILENT, provider)
        Problem.NO_NUMBERS -> get(D.PROBLEM_NO_NUMBERS, provider)
        Problem.UNREADABLE -> get(D.PROBLEM_UNREADABLE, provider)
        Problem.LOGS_ONLY -> get(D.PROBLEM_LOGS_ONLY)
        Problem.NO_LIMIT -> get(D.PROBLEM_NO_LIMIT)
        Problem.OFFLINE -> get(D.PROBLEM_OFFLINE, provider)
        Problem.MISSING, Problem.SIGNED_OUT, Problem.TOO_OLD, Problem.SWITCHED, Problem.NO_PLAN, Problem.BAD_KEY -> troubleHere(problem.trouble, account)
    }
}
