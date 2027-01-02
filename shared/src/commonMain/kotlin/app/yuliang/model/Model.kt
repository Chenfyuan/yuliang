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
    GLM("智谱 GLM", "GLM", true),
    KIMI_CODE("Kimi Code", "Kimi Code", true),
    MIMO("小米 MiMo", "MiMo", true),
    OLLAMA("Ollama Cloud", "Ollama", true),
    NANO_GPT("NanoGPT", "NanoGPT", true),
    NEW_API("New API", "New API", true),
    FIRECRAWL("Firecrawl", "Firecrawl", true),
    MOONSHOT("Kimi API", "Kimi API", false),
    SILICONFLOW("硅基流动", "硅基流动", false),
    OPENROUTER("OpenRouter", "OpenRouter", false),
    DEEPSEEK("DeepSeek", "DeepSeek", false),
    PPIO("PPIO", "PPIO", false),
    NOVITA("Novita AI", "Novita", false),
    STEPFUN("阶跃星辰", "阶跃星辰", false),
    APIYI("APIYI", "APIYI", false),
    VERCEL("Vercel AI Gateway", "Vercel", false),
    DEEPINFRA("DeepInfra", "DeepInfra", false),
    POE("Poe", "Poe", false),
    KILO("Kilo", "Kilo", false),
}

/**
 * 界面上的一个账户：哪家服务，加上用户给它起的名字，没起就是空的。
 * 几台电脑上 [provider] 和 [name] 都一样的，当成一个账户显示；存的时候按编号分开，见 [Tracked]。
 */
@Serializable
data class Account(val provider: Provider, val name: String? = null) {
    companion object {
        /** 没有名单可照时的顺序：同一家里没起名字的在前，其余按名字排。 */
        val ORDER: Comparator<Account> = compareBy<Account> { it.provider }.thenBy { it.name != null }.thenBy { it.name.orEmpty() }

        /** 先按服务排，同一家里照 [list] 里的先后。 */
        fun orderOf(list: List<Account>): Comparator<Account> =
            compareBy<Account> { it.provider }.thenBy { list.indexOf(it).let { i -> if (i < 0) Int.MAX_VALUE else i } }.then(ORDER)
    }
}

/** 额度的窗口。叫什么见 [app.yuliang.words.Wording.window]。 */
@Serializable
enum class WindowKind(val length: Duration?) {
    FIVE_HOUR(5.hours),
    WEEK(7.days),
    /** 自然月长度不固定，平均速度按 30 天估。 */
    MONTH(30.days),
    BALANCE(null),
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
    /** credits、points、USD、CNY 之一。对方没写是什么钱的，写成空的字。 */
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
