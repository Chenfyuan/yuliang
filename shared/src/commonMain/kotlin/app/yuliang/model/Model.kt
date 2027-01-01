package app.yuliang.model

import kotlinx.serialization.Serializable
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** 顺序就是界面上显示的顺序，见 docs/功能清单.md。[metered] 的有额度窗口，其余的是余额。 */
@Serializable
enum class Provider(val displayName: String, val shortName: String, val metered: Boolean) {
    CLAUDE_CODE("Claude Code", "Claude", true),
    CODEX("Codex", "Codex", true),
    GROK("Grok", "Grok", true),
    COPILOT("GitHub Copilot", "Copilot", true),
    KIRO("Kiro", "Kiro", true),
    MINIMAX("MiniMax", "MiniMax", true),
    MOONSHOT("Kimi API", "Kimi API", false),
    SILICONFLOW("硅基流动", "硅基流动", false),
    OPENROUTER("OpenRouter", "OpenRouter", false),
    DEEPSEEK("DeepSeek", "DeepSeek", false),
}

/**
 * 界面上的一个账户：哪家服务，加上用户给它起的名字，没起就是空的。
 * 几台电脑上 [provider] 和 [name] 都一样的，当成一个账户显示；存的时候按编号分开，见 [Tracked]。
 */
@Serializable
data class Account(val provider: Provider, val name: String? = null) {
    /** Claude Code，或者 Claude Code · 公司。 */
    val title: String get() = named(provider.displayName)

    /** 地方小的时候用：Claude · 公司。 */
    val shortTitle: String get() = named(provider.shortName)

    private fun named(base: String) = if (name == null) base else "$base · $name"

    /** 名字后面接着说话，中间空一格：Claude Code 用完了、Claude Code · 公司 用完了。 */
    fun then(text: String): String = "$title $text"

    companion object {
        /** 没有名单可照时的顺序：同一家里没起名字的在前，其余按名字排。 */
        val ORDER: Comparator<Account> = compareBy<Account> { it.provider }.thenBy { it.name != null }.thenBy { it.name.orEmpty() }

        /** 先按服务排，同一家里照 [list] 里的先后。 */
        fun orderOf(list: List<Account>): Comparator<Account> =
            compareBy<Account> { it.provider }.thenBy { list.indexOf(it).let { i -> if (i < 0) Int.MAX_VALUE else i } }.then(ORDER)
    }
}

@Serializable
enum class WindowKind(val label: String, val length: Duration?) {
    FIVE_HOUR("5 小时", 5.hours),
    WEEK("每周", 7.days),
    /** 自然月长度不固定，平均速度按 30 天估。 */
    MONTH("本月", 30.days),
    BALANCE("余额", null);

    /** 5 小时额度、每周额度、本月额度。 */
    val quota: String get() = label + "额度"

    /** 接在“的”后面时，汉字和数字之间空一格：的 5 小时额度、的每周额度。 */
    internal val spaced: String get() = if (this == FIVE_HOUR) " $quota" else quota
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
    /** 账户的名字，没起就是空的。存盘和同步时不写在这里，按账户的编号分开，见 [Book]。 */
    val account: String? = null,
) {
    val owner: Account get() = Account(provider, account)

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
