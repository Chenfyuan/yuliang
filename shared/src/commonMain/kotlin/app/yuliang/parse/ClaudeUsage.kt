package app.yuliang.parse

import app.yuliang.model.Provider
import app.yuliang.model.Reading
import app.yuliang.model.Source
import app.yuliang.model.WindowKind
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlin.time.Instant

/**
 * 官方终端版执行 claude -p "/usage" --output-format stream-json --verbose 的输出。这是本地命令，不发消息给模型，不消耗额度。
 * 文档：https://code.claude.com/docs/en/agent-sdk/typescript 里的 SDKUsageReport，标着“实验性”，所以认不出就当没有。
 */
object ClaudeUsage {
    /** 没有用量报告返回 null：没登录、不是订阅账号，或者版本太旧。有报告但暂时没有数字是空列表。 */
    fun parse(output: String, at: Instant): List<Reading>? {
        val report = output.lineSequence().filter { "\"usage_report\"" in it }.firstNotNullOfOrNull { parseObject(it).obj("usage_report") } ?: return null
        val rows = report.obj("rate_limits")?.get("limits") as? JsonArray ?: return emptyList()
        return rows.filterIsInstance<JsonObject>().mapNotNull { row ->
            // 还有按模型单算的每周额度（weekly_scoped），首页只看总的
            val kind = when (row.str("kind")) {
                "session" -> WindowKind.FIVE_HOUR
                "weekly_all" -> WindowKind.WEEK
                else -> return@mapNotNull null
            }
            val used = row.num("percent") ?: return@mapNotNull null
            val reset = row.str("resets_at")?.let { runCatching { Instant.parse(it) }.getOrNull() }
            Reading(Provider.CLAUDE_CODE, kind, at, Source.OFFICIAL_API, usedPercent = used.coerceIn(0.0, 100.0), resetsAt = reset)
        }.distinctBy { it.window }
    }

    /** 2.1.273 起才有结构化的用量报告。 */
    fun isTooOld(output: String): Boolean {
        val version = output.lineSequence().filter { "claude_code_version" in it }.firstNotNullOfOrNull { parseObject(it).str("claude_code_version") } ?: return "unknown option" in output
        val parts = version.split('.').map { it.toIntOrNull() ?: return false }
        val needed = listOf(2, 1, 273)
        return needed.indices.map { (parts.getOrElse(it) { 0 }).compareTo(needed[it]) }.firstOrNull { it != 0 }.let { it != null && it < 0 }
    }

    /** claude auth status 的输出里的登录方式，没登录是 null。 */
    fun loginOf(status: String): String? = parseObject(status)?.takeIf { it.str("loggedIn") == "true" }?.let { it.str("authMethod").orEmpty() }
}

/** 套餐的名字。只认得这几个，别的当不知道，不乱写。 */
object Plans {
    private val known = listOf("Free", "Go", "Plus", "Pro", "Max", "Ultra", "Team", "Business", "Enterprise", "Edu")

    /** claude auth status 里的 subscriptionType。别的内容（邮箱、组织）不看。 */
    fun ofClaude(status: String): String? = name(parseObject(status).str("subscriptionType"))

    /** codex 回复里的 planType。 */
    fun ofCodex(json: String): String? {
        val root = parseObject(json)
        val result = root.obj("result") ?: root
        return name((result.obj("rateLimitsByLimitId").obj("codex") ?: result.obj("rateLimits")).str("planType"))
    }

    private fun name(plan: String?): String? = known.firstOrNull { it.equals(plan, ignoreCase = true) }
}
