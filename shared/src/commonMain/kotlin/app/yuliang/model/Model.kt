package app.yuliang.model

import kotlinx.serialization.Serializable
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

@Serializable
enum class Provider(val displayName: String, val shortName: String, val metered: Boolean) {
    CLAUDE_CODE("Claude Code", "Claude", true),
    CODEX("Codex", "Codex", true),
    KIRO("Kiro", "Kiro", true),
    OPENROUTER("OpenRouter", "OpenRouter", false),
    DEEPSEEK("DeepSeek", "DeepSeek", false),
}

@Serializable
enum class WindowKind(val label: String, val length: Duration?) {
    FIVE_HOUR("5 小时", 5.hours),
    WEEK("每周", 7.days),
    /** 自然月长度不固定，平均速度按 30 天估。 */
    MONTH("本月", 30.days),
    BALANCE("余额", null),
}

@Serializable
enum class Source { CLAUDE_STATUS_LINE, CODEX_LOG, CODEX_APP_SERVER, KIRO_CLI, OFFICIAL_API, SAMPLE }

/** 某个工具某个额度窗口在某一刻的读数。界面和提醒全部从读数算出来。 */
@Serializable
data class Reading(
    val provider: Provider,
    val window: WindowKind,
    val observedAt: Instant,
    val source: Source,
    val usedPercent: Double? = null,
    val used: Double? = null,
    val limit: Double? = null,
    val balance: Double? = null,
    /** credits、USD、CNY 之一。 */
    val unit: String? = null,
    val resetsAt: Instant? = null,
) {
    /** 已用比例，0 到 100。拿不到上限时是 null。 */
    val usedShare: Double?
        get() = (usedPercent ?: if (used != null && limit != null && limit > 0) used / limit * 100 else null)
            ?.coerceIn(0.0, 100.0)

    /**
     * 重置时间一到就按满额算。Claude Code 和 Codex 空闲时不会产生新读数，
     * 不这样处理就会一直显示上个窗口的旧数字。
     */
    fun at(now: Instant): Reading =
        if (resetsAt != null && resetsAt <= now && window != WindowKind.BALANCE) {
            copy(usedPercent = 0.0, used = if (used != null) 0.0 else null, resetsAt = null)
        } else {
            this
        }

    fun isStale(now: Instant): Boolean = now - observedAt > STALE_AFTER

    companion object {
        val STALE_AFTER = 30.minutes
    }
}
