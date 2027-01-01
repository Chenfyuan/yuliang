package app.yuliang.forecast

import app.yuliang.model.Account
import app.yuliang.model.Ledger
import app.yuliang.model.Provider
import app.yuliang.model.Reading
import app.yuliang.model.WindowKind
import kotlinx.serialization.Serializable
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

@Serializable
data class WindowState(
    val kind: WindowKind,
    val leftPercent: Double?,
    val used: Double? = null,
    val limit: Double? = null,
    val resetsAt: Instant? = null,
    val forecast: Forecast,
    /** 这个窗口还没开始计时：刚重置，或者一直没用过。 */
    val idle: Boolean = false,
)

/** 一个账户的额度。 */
@Serializable
data class ToolState(
    val provider: Provider,
    val windows: List<WindowState>,
    val observedAt: Instant,
    val stale: Boolean,
    /** 最近一次用量真的涨了的时间。定时查询会让 observedAt 一直是新的，看不出你在用谁。 */
    val usedAt: Instant? = null,
    val account: String? = null,
) {
    val owner: Account get() = Account(provider, account)

    /** 最先卡住你的那个窗口：先看谁会先用完，都撑得住就看谁剩得少。 */
    val tightest: WindowState?
        get() = windows.minWithOrNull(
            compareBy<WindowState> {
                when (it.forecast.outlook) {
                    Outlook.EXHAUSTED -> 0
                    Outlook.RUNS_OUT -> 1
                    else -> 2
                }
            }.thenBy { it.forecast.runsOutAt ?: Instant.DISTANT_FUTURE }.thenBy { it.leftPercent ?: 101.0 },
        )
}

@Serializable
data class BalanceState(val provider: Provider, val amount: Double, val unit: String, val observedAt: Instant, val account: String? = null) {
    val owner: Account get() = Account(provider, account)
}

@Serializable
enum class AdviceKind {
    /** 当前工具快用完，到点换另一个。 */
    SWITCH_SOON,
    /** 已经用完，现在就换。 */
    SWITCH_NOW,
    /** 会用完或已用完，但没有别的可换。 */
    WAIT,
    /** 都撑得到重置。 */
    FINE,
    /** 还没有数据。 */
    EMPTY,
}

/** [current] 是说的哪个账户，[next] 是建议换去的账户，可能是同一家的另一个。 */
@Serializable
data class Advice(
    val kind: AdviceKind,
    val current: Account? = null,
    val runsOutAt: Instant? = null,
    val backAt: Instant? = null,
    val next: Account? = null,
) {
    val tool: Provider? get() = current?.provider
    val switchTo: Provider? get() = next?.provider
}

@Serializable
data class Overview(
    val tools: List<ToolState>,
    val balances: List<BalanceState>,
    val advice: Advice,
    val updatedAt: Instant?,
    /** 有以前的读数，但现在问不到的账户。数字照样给出来，只是不拿来算该用谁。 */
    val unreadable: List<Account> = emptyList(),
) {
    /** 现在问得到的。 */
    val readable: List<ToolState> get() = tools.filter { it.owner !in unreadable }

    fun tool(owner: Account?): ToolState? = tools.firstOrNull { it.owner == owner }

    companion object {
        fun from(ledger: Ledger, now: Instant): Overview = from(ledger.readings, now, Account.orderOf(ledger.lines.map { it.account })) { ledger.line(it)?.trouble != null }

        fun from(history: List<Reading>, now: Instant, order: Comparator<Account> = Account.ORDER, unreadable: (Account) -> Boolean = { false }): Overview {
            val byOwner = history.filter { it.observedAt <= now }.groupBy { it.owner }.entries.sortedWith(compareBy(order) { it.key })
            val tools = byOwner.filter { it.key.provider.metered }.mapNotNull { (owner, readings) -> toolOf(owner, readings, now) }
            val balances = byOwner.filter { !it.key.provider.metered }.flatMap { (owner, readings) ->
                readings.filter { it.window == WindowKind.BALANCE }.groupBy { it.unit }.mapNotNull { (unit, same) ->
                    val latest = same.maxBy { it.observedAt }
                    latest.balance?.let { BalanceState(owner.provider, it, unit ?: "USD", latest.observedAt, owner.name) }
                }
            }
            val lost = tools.map { it.owner }.filter(unreadable)
            return Overview(tools, balances, Advisor.advise(tools.filter { it.owner !in lost }, now), history.maxOfOrNull { it.observedAt }, lost)
        }

        private fun toolOf(owner: Account, readings: List<Reading>, now: Instant): ToolState? {
            val byWindow = readings.groupBy { it.window }
            val windows = WindowKind.entries.mapNotNull { kind -> byWindow[kind]?.let { same -> same.maxBy { it.observedAt } to same } }
            if (windows.isEmpty()) return null
            val seen = windows.maxOf { it.first.observedAt }
            // 套餐变化后会少一个窗口，比同一工具最新读数旧一天以上的窗口不再显示
            val states = windows.filter { seen - it.first.observedAt < 24.hours }.map { (latest, same) ->
                val current = latest.at(now)
                WindowState(
                    kind = latest.window,
                    leftPercent = current.usedShare?.let { 100 - it },
                    used = current.used,
                    limit = current.limit,
                    resetsAt = current.resetsAt,
                    forecast = Forecaster.forecast(same, now),
                    idle = isIdle(latest, now),
                )
            }
            return ToolState(owner.provider, states, seen, now - seen > Reading.STALE_AFTER, windows.mapNotNull { lastRise(it.second) }.maxOrNull(), owner.name)
        }

        /**
         * 一点没用时，服务端给的重置时间总是“现在起满一个窗口”，每问一次都往后挪。
         * 这个时间不能当真，真正的倒计时从第一次用才开始。
         */
        private fun isIdle(latest: Reading, now: Instant): Boolean {
            if (latest.window != WindowKind.FIVE_HOUR && latest.window != WindowKind.WEEK) return false
            val reset = latest.resetsAt ?: return latest.usedShare == 0.0
            return reset <= now || (latest.usedShare == 0.0 && (reset - latest.observedAt - latest.window.length!!).absoluteValue < 2.minutes)
        }

        private fun lastRise(readings: List<Reading>): Instant? = readings.sortedBy { it.observedAt }
            .zipWithNext { a, b -> if ((b.usedShare ?: 0.0) > (a.at(b.observedAt).usedShare ?: 0.0)) b.observedAt else null }
            .lastOrNull { it != null }
    }
}

object Advisor {
    fun advise(tools: List<ToolState>, now: Instant): Advice {
        if (tools.isEmpty()) return Advice(AdviceKind.EMPTY)
        // 你最近在用谁，就围着谁说。这个月早就用完的 Kiro 不该一直占着首屏
        val current = tools.filter { it.usedAt != null }.maxByOrNull { it.usedAt!! }
        val pressed = (if (current != null) listOf(current) else tools).mapNotNull { t -> t.tightest?.let { t to it } }
            .filter { (_, w) -> w.forecast.outlook == Outlook.RUNS_OUT || w.forecast.outlook == Outlook.EXHAUSTED }
        if (pressed.isEmpty()) {
            val shown = current ?: tools.minBy { it.tightest?.leftPercent ?: 101.0 }
            return Advice(AdviceKind.FINE, current = shown.owner, backAt = shown.tightest?.resetsAt)
        }
        val (tool, window) = pressed.minBy { it.second.forecast.runsOutAt ?: Instant.DISTANT_FUTURE }
        val out = window.forecast.outlook == Outlook.EXHAUSTED
        val at = if (out) now else window.forecast.runsOutAt ?: now
        val next = tools.filter { it.owner != tool.owner && it.usableAt(at) }
            .maxByOrNull { it.tightest?.leftPercent ?: 0.0 }
        return Advice(
            kind = when {
                next == null -> AdviceKind.WAIT
                out -> AdviceKind.SWITCH_NOW
                else -> AdviceKind.SWITCH_SOON
            },
            current = tool.owner,
            runsOutAt = window.forecast.runsOutAt,
            backAt = window.resetsAt,
            next = next?.owner,
        )
    }

    /** 到 [at] 那一刻还有得用：没有哪个窗口已经用完，也不会在那之后一小时内用完。 */
    private fun ToolState.usableAt(at: Instant): Boolean = windows.isNotEmpty() && windows.all { w ->
        when (w.forecast.outlook) {
            Outlook.EXHAUSTED -> w.resetsAt != null && w.resetsAt <= at
            Outlook.RUNS_OUT -> w.forecast.runsOutAt!! > at + 1.hours
            else -> (w.leftPercent ?: 0.0) >= 5.0
        }
    }
}
