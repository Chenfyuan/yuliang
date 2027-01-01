package app.yuliang.parse

import app.yuliang.model.Provider
import app.yuliang.model.Reading
import app.yuliang.model.Source
import app.yuliang.model.WindowKind
import kotlin.time.Instant

/** 官方终端版对 account.getQuota 的回答，编号是 1。登录后的数字还没用真账号试过，见 docs/功能清单.md。 */
object Copilot {
    fun isReply(json: String): Boolean = parseObject(json).num("id") == 1.0

    /** 不限量的不显示，是空列表。 */
    fun parse(json: String, at: Instant): List<Reading> {
        val quota = parseObject(json).obj("result").obj("quotaSnapshots").obj("premium_interactions") ?: return emptyList()
        val limit = quota.num("entitlementRequests")
        if (quota.str("isUnlimitedEntitlement") == "true" || limit == -1.0) return emptyList()
        val left = quota.num("remainingPercentage") ?: return emptyList()
        val reset = quota.str("resetDate")?.let { runCatching { Instant.parse(it) }.getOrNull() }
        return listOf(
            Reading(
                Provider.COPILOT, WindowKind.MONTH, at, Source.OFFICIAL_API, usedPercent = (100 - left).coerceIn(0.0, 100.0),
                used = quota.num("usedRequests"), limit = limit, unit = "requests", resetsAt = reset,
            ),
        )
    }

    fun isSignedOut(json: String): Boolean = parseObject(json).obj("error").str("message").orEmpty().contains("Not authenticated", ignoreCase = true)
}
