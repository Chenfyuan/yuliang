package app.yuliang.parse

import app.yuliang.model.Provider
import app.yuliang.model.Reading
import app.yuliang.model.Source
import app.yuliang.model.WindowKind
import kotlin.time.Instant

/**
 * Claude Code 官方状态栏脚本从标准输入收到的 JSON。
 * 只取 rate_limits，里面的会话、路径等信息一概不留。
 * 文档：https://code.claude.com/docs/en/statusline
 */
object ClaudeStatusLine {
    fun parse(json: String, observedAt: Instant): List<Reading> {
        val limits = parseObject(json).obj("rate_limits") ?: return emptyList()
        return listOf("five_hour" to WindowKind.FIVE_HOUR, "seven_day" to WindowKind.WEEK).mapNotNull { (key, kind) ->
            val window = limits.obj(key)
            val used = window.num("used_percentage") ?: return@mapNotNull null
            Reading(
                provider = Provider.CLAUDE_CODE,
                window = kind,
                observedAt = observedAt,
                source = Source.CLAUDE_STATUS_LINE,
                usedPercent = used.coerceIn(0.0, 100.0),
                resetsAt = window.seconds("resets_at"),
            )
        }
    }
}
