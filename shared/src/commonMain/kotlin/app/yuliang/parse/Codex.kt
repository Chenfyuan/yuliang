package app.yuliang.parse

import app.yuliang.model.Provider
import app.yuliang.model.Reading
import app.yuliang.model.Source
import app.yuliang.model.WindowKind
import kotlinx.serialization.json.JsonObject
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

object Codex {
    /**
     * 会话日志 ~/.codex/sessions 里的一行。只认 token_count 事件里账号级的额度，
     * 单个模型自己的额度（limit_id 不是 codex）跳过。
     */
    fun parseLogLine(line: String): List<Reading> {
        if ("\"rate_limits\"" !in line) return emptyList()
        val event = parseObject(line) ?: return emptyList()
        val payload = event.obj("payload") ?: return emptyList()
        if (payload.str("type") != "token_count") return emptyList()
        val at = event.str("timestamp")?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: return emptyList()
        val limits = payload.obj("rate_limits") ?: return emptyList()
        if (limits.str("limit_id") !in setOf(null, "codex")) return emptyList()
        return windows(limits, at, Source.CODEX_LOG, "used_percent", "window_minutes", "resets_at")
    }

    /** `codex app-server` 对 account/rateLimits/read 的回复，整个 JSON-RPC 对象或只有 result 都行。 */
    fun parseRateLimitsResponse(json: String, observedAt: Instant): List<Reading> {
        val root = parseObject(json) ?: return emptyList()
        val result = root.obj("result") ?: root
        val limits = result.obj("rateLimitsByLimitId").obj("codex") ?: result.obj("rateLimits") ?: return emptyList()
        return windows(limits, observedAt, Source.CODEX_APP_SERVER, "usedPercent", "windowDurationMins", "resetsAt")
    }

    /** JSON-RPC 回复的编号；通知没有编号，返回 null。 */
    fun replyId(line: String): Int? = parseObject(line)?.takeIf { "method" !in it }.num("id")?.toInt()

    private fun windows(limits: JsonObject, at: Instant, source: Source, used: String, minutes: String, resets: String): List<Reading> {
        val found = linkedMapOf<WindowKind, Reading>()
        for ((slot, fallback) in listOf("primary" to WindowKind.FIVE_HOUR, "secondary" to WindowKind.WEEK)) {
            val window = limits.obj(slot) ?: continue
            val percent = window.num(used) ?: continue
            val length = window.num(minutes)?.toLong()
            val kind = if (length == null) fallback else windowOf(length) ?: continue
            if (kind in found) continue
            found[kind] = Reading(
                provider = Provider.CODEX,
                window = kind,
                observedAt = at,
                source = source,
                usedPercent = percent.coerceIn(0.0, 100.0),
                // 旧版日志写的是“几秒后重置”
                resetsAt = window.seconds(resets) ?: window.num("resets_in_seconds")?.let { at + it.seconds },
            )
        }
        return found.values.toList()
    }
}
