package app.yuliang.forecast

import app.yuliang.model.Account
import app.yuliang.model.Format
import app.yuliang.model.Provider
import app.yuliang.model.Reading
import app.yuliang.model.WindowKind
import kotlinx.datetime.TimeZone
import kotlinx.serialization.Serializable
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** [level] 见 [AlertEngine]：快用完了、只剩 5%、用完了，或者额度回来了。 */
@Serializable
data class Alert(val provider: Provider, val window: WindowKind, val level: Int, val resetsAt: Instant?, val account: String? = null) {
    val owner: Account get() = Account(provider, account)
}

/** 记住每个窗口已经提醒到哪一档，同一档只提醒一次。 */
@Serializable
data class AlertMemory(val entries: List<Entry> = emptyList()) {
    @Serializable
    data class Entry(val provider: Provider, val window: WindowKind, val level: Int, val resetsAt: Instant? = null, val account: String? = null) {
        val owner: Account get() = Account(provider, account)
    }
}

object AlertEngine {
    /** 照现在的速度，大约还能用 1 小时。 */
    const val SOON = 80
    /** 只剩 5%。 */
    const val LOW = 95
    const val GONE = 100
    /** 用完过的额度回来了。 */
    const val BACK = 0

    /** 刚开始用时速度忽高忽低，剩得还多就先不说。 */
    private const val SOON_BELOW = 50.0

    fun evaluate(memory: AlertMemory, overview: Overview, now: Instant): Pair<AlertMemory, List<Alert>> {
        val fired = mutableListOf<Alert>()
        val entries = memory.entries.associateBy { it.owner to it.window }.toMutableMap()
        for (tool in overview.tools) for (window in tool.windows) {
            val left = window.leftPercent ?: continue
            val key = tool.owner to window.kind
            var known = entries[key]
            if (known != null && hasReset(known, window, left, now)) {
                // 只有用完过才值得说一声“回来了”
                if (known.level >= GONE) fired += Alert(tool.provider, window.kind, BACK, null, tool.account)
                entries.remove(key)
                known = null
            }
            val level = levelOf(window, left, now)
            if (level <= (known?.level ?: 0)) continue
            entries[key] = AlertMemory.Entry(tool.provider, window.kind, level, window.resetsAt, tool.account)
            fired += Alert(tool.provider, window.kind, level, window.resetsAt, tool.account)
        }
        return AlertMemory(entries.values.toList()) to fired
    }

    /** 只有每个窗口最新的一条时用这个，速度按窗口的平均值估，不如带全部读数的准。 */
    fun evaluate(memory: AlertMemory, latest: List<Reading>, now: Instant): Pair<AlertMemory, List<Alert>> = evaluate(memory, Overview.from(latest, now), now)

    private fun levelOf(window: WindowState, left: Double, now: Instant): Int {
        val out = window.forecast.runsOutAt.takeIf { window.forecast.outlook == Outlook.RUNS_OUT }
        return when {
            left <= 0 -> GONE
            left <= 5 -> LOW
            out != null && out - now <= 1.hours && left <= SOON_BELOW -> SOON
            else -> 0
        }
    }

    private fun hasReset(known: AlertMemory.Entry, window: WindowState, left: Double, now: Instant): Boolean {
        val old = known.resetsAt ?: return left > 20
        val new = window.resetsAt ?: return old <= now || left > 20
        return old <= now || new - old > 10.minutes
    }
}

object Alerts {
    /** 通知的标题和正文。 */
    fun text(alert: Alert, overview: Overview, now: Instant, zone: TimeZone = TimeZone.currentSystemDefault()): Pair<String, String> {
        val name = alert.owner
        val quota = alert.window.quota
        val window = overview.tool(name)?.windows?.firstOrNull { it.kind == alert.window }
        val back = alert.resetsAt?.takeIf { it > now }?.let { Format.clock(it, now, zone, "重置") }
        val other = overview.advice.next?.takeIf { it != name }?.title
        return when (alert.level) {
            AlertEngine.BACK -> name.then("额度回来了") to "${quota}已重置，可以接着用。"
            AlertEngine.GONE -> name.then("用完了") to "${quota}用完了${back?.let { "，$it" }.orEmpty()}。${other?.let { "可以先换 $it。" }.orEmpty()}"
            else -> {
                // 两次读数之间可能一下跳过好几个点，通知里写真实的剩余，不写档位
                val left = Format.percent(window?.leftPercent ?: (100.0 - alert.level))
                val out = window?.forecast?.takeIf { it.outlook == Outlook.RUNS_OUT }?.runsOutAt?.let { "照现在的速度 ${Format.clock(it, now, zone, "用完")}" }
                val facts = listOfNotNull("${quota}剩 $left%", out, back).joinToString("，")
                name.then(if (alert.level == AlertEngine.LOW) "只剩 $left% 了" else "快用完了") to "$facts。${other?.let { "中间可以先换 $it。" }.orEmpty()}"
            }
        }
    }
}
