package app.yuliang.forecast

import app.yuliang.model.Provider
import app.yuliang.model.Reading
import app.yuliang.model.WindowKind
import kotlinx.serialization.Serializable
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

@Serializable
data class WindowState(
    val kind: WindowKind,
    val leftPercent: Double?,
    val used: Double? = null,
    val limit: Double? = null,
    val resetsAt: Instant? = null,
    val forecast: Forecast,
)

@Serializable
data class ToolState(
    val provider: Provider,
    val windows: List<WindowState>,
    val observedAt: Instant,
    val stale: Boolean,
    /** 最近一次用量真的涨了的时间。定时查询会让 observedAt 一直是新的，看不出你在用谁。 */
    val usedAt: Instant? = null,
) {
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
data class BalanceState(val provider: Provider, val amount: Double, val unit: String, val observedAt: Instant)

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

@Serializable
data class Advice(
    val kind: AdviceKind,
    val tool: Provider? = null,
    val runsOutAt: Instant? = null,
    val backAt: Instant? = null,
    val switchTo: Provider? = null,
)

@Serializable
data class Overview(
    val tools: List<ToolState>,
    val balances: List<BalanceState>,
    val advice: Advice,
    val updatedAt: Instant?,
) {
    companion object {
        fun from(history: List<Reading>, now: Instant): Overview {
            val byWindow = history.filter { it.observedAt <= now }.groupBy { it.provider to it.window }
            val tools = Provider.entries.filter { it.metered }.mapNotNull { provider ->
                val windows = WindowKind.entries.mapNotNull { kind ->
                    val readings = byWindow[provider to kind] ?: return@mapNotNull null
                    readings.maxBy { it.observedAt } to readings
                }
                if (windows.isEmpty()) return@mapNotNull null
                val seen = windows.maxOf { it.first.observedAt }
                // 套餐变化后会少一个窗口，比同一工具最新读数旧一天以上的窗口不再显示
                val states = windows.filter { seen - it.first.observedAt < 24.hours }.map { (latest, readings) ->
                    val current = latest.at(now)
                    WindowState(
                        kind = latest.window,
                        leftPercent = current.usedShare?.let { 100 - it },
                        used = current.used,
                        limit = current.limit,
                        resetsAt = current.resetsAt,
                        forecast = Forecaster.forecast(readings, now),
                    )
                }
                ToolState(provider, states, seen, now - seen > Reading.STALE_AFTER, windows.mapNotNull { lastRise(it.second) }.maxOrNull())
            }
            val balances = Provider.entries.filter { !it.metered }.flatMap { provider ->
                byWindow[provider to WindowKind.BALANCE].orEmpty()
                    .groupBy { it.unit }
                    .mapNotNull { (unit, readings) ->
                        val latest = readings.maxBy { it.observedAt }
                        latest.balance?.let { BalanceState(provider, it, unit ?: "USD", latest.observedAt) }
                    }
            }
            return Overview(tools, balances, Advisor.advise(tools, now), history.maxOfOrNull { it.observedAt })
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
            return Advice(AdviceKind.FINE, tool = shown.provider, backAt = shown.tightest?.resetsAt)
        }
        val (tool, window) = pressed.minBy { it.second.forecast.runsOutAt ?: Instant.DISTANT_FUTURE }
        val out = window.forecast.outlook == Outlook.EXHAUSTED
        val at = if (out) now else window.forecast.runsOutAt ?: now
        val next = tools.filter { it.provider != tool.provider && it.usableAt(at) }
            .maxByOrNull { it.tightest?.leftPercent ?: 0.0 }
        return Advice(
            kind = when {
                next == null -> AdviceKind.WAIT
                out -> AdviceKind.SWITCH_NOW
                else -> AdviceKind.SWITCH_SOON
            },
            tool = tool.provider,
            runsOutAt = window.forecast.runsOutAt,
            backAt = window.resetsAt,
            switchTo = next?.provider,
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
