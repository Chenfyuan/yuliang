package app.yuliang.forecast

import app.yuliang.model.Provider
import app.yuliang.model.Reading
import app.yuliang.model.WindowKind
import kotlinx.serialization.Serializable
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

@Serializable
data class Alert(val provider: Provider, val window: WindowKind, val level: Int, val resetsAt: Instant?)

/** 记住每个窗口已经提醒到哪一档，同一档只提醒一次。 */
@Serializable
data class AlertMemory(val entries: List<Entry> = emptyList()) {
    @Serializable
    data class Entry(val provider: Provider, val window: WindowKind, val level: Int, val resetsAt: Instant?)
}

object AlertEngine {
    val LEVELS = listOf(80, 95, 100)

    /** level 为 0 表示额度回来了。 */
    fun evaluate(memory: AlertMemory, latest: List<Reading>, now: Instant): Pair<AlertMemory, List<Alert>> {
        val alerts = mutableListOf<Alert>()
        val entries = memory.entries.associateBy { it.provider to it.window }.toMutableMap()
        for (reading in latest) {
            val used = reading.usedShare ?: continue
            if (reading.window == WindowKind.BALANCE) continue
            val key = reading.provider to reading.window
            var known = entries[key]
            if (known != null && hasReset(known, reading, now)) {
                // 只有用完过才值得说一声“回来了”
                if (known.level >= 100) alerts += Alert(reading.provider, reading.window, 0, null)
                entries.remove(key)
                known = null
            }
            if (reading.resetsAt != null && reading.resetsAt <= now) continue
            val level = LEVELS.lastOrNull { used >= it } ?: continue
            if (level > (known?.level ?: 0)) {
                alerts += Alert(reading.provider, reading.window, level, reading.resetsAt)
                entries[key] = AlertMemory.Entry(reading.provider, reading.window, level, reading.resetsAt)
            }
        }
        return AlertMemory(entries.values.toList()) to alerts
    }

    private fun hasReset(known: AlertMemory.Entry, reading: Reading, now: Instant): Boolean {
        val old = known.resetsAt ?: return (reading.usedShare ?: 0.0) < LEVELS.first()
        if (old <= now) return true
        return reading.resetsAt != null && reading.resetsAt - old > 10.minutes && (reading.usedShare ?: 0.0) < known.level
    }
}

object Alerts {
    /** 通知的标题和正文。 */
    fun text(alert: Alert, overview: Overview, now: Instant): Pair<String, String> {
        val name = alert.provider.displayName
        val window = if (alert.window == WindowKind.FIVE_HOUR) "5 小时额度" else if (alert.window == WindowKind.WEEK) "周额度" else "月额度"
        val back = alert.resetsAt?.takeIf { it > now }?.let { "${app.yuliang.model.Format.clock(it, now)} 重置。" }.orEmpty()
        // 两次读数之间可能一下跳过好几个点，通知里写真实的剩余，不写档位
        val left = overview.tools.firstOrNull { it.provider == alert.provider }?.windows?.firstOrNull { it.kind == alert.window }?.leftPercent ?: (100.0 - alert.level)
        val next = overview.advice.switchTo?.takeIf { it != alert.provider }?.let { "可以先换 ${it.displayName}。" }.orEmpty()
        return when (alert.level) {
            0 -> "$name 额度回来了" to "${window}已重置，可以接着用。"
            100 -> "$name 的${window}用完了" to (back + next).ifEmpty { "先换别的工具。" }
            else -> "$name 的${window}只剩 ${app.yuliang.model.Format.percent(left)}%" to (back + next).ifEmpty { "注意用量。" }
        }
    }
}
