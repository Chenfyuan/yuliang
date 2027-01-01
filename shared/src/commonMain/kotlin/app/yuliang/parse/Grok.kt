package app.yuliang.parse

import app.yuliang.model.Provider
import app.yuliang.model.Reading
import app.yuliang.model.Source
import app.yuliang.model.WindowKind
import kotlinx.serialization.json.JsonNull
import kotlin.time.Instant

/** 官方终端版的 grok usage --json。字段来自官方论坛上的答复，没有用真账号试过，见 docs/功能清单.md。 */
object Grok {
    /** 2.0 起才有这条命令。认不出版本号时当作没有，不冒险把 usage 当提问发出去。 */
    fun canTellUsage(version: String): Boolean = Regex("""(\d+)\.\d+""").find(version)?.groupValues?.get(1)?.toIntOrNull()?.let { it >= 2 } == true

    /** 前面可能多一行别的说明，从第一个大括号看起。认不出返回 null；认得出但没有能用的数字是空列表。 */
    fun parse(output: String, at: Instant): Pair<List<Reading>, String?>? {
        val root = parseObject(output.substring(output.indexOf('{').coerceAtLeast(0))) ?: return null
        val status = root.str("status") ?: return null
        if (status != "ok" || root["partialFailure"].let { it != null && it !is JsonNull }) return emptyList<Reading>() to null
        val window = when (root.str("period")) {
            "weekly" -> WindowKind.WEEK
            "monthly" -> WindowKind.MONTH
            else -> return emptyList<Reading>() to null
        }
        val used = root.num("usedPercent") ?: return emptyList<Reading>() to null
        val reset = root.str("resetsAt")?.let { runCatching { Instant.parse(it) }.getOrNull() }
        return listOf(Reading(Provider.GROK, window, at, Source.OFFICIAL_API, usedPercent = used.coerceIn(0.0, 100.0), resetsAt = reset)) to root.str("plan")?.takeIf { it.length <= 20 }
    }

    fun isUnknownCommand(said: String): Boolean = Regex("unknown (sub)?command|unrecognized (sub)?command|unexpected argument|invalid (sub)?command", RegexOption.IGNORE_CASE).containsMatchIn(said)
    fun isSignedOut(said: String): Boolean = Regex("not (logged|signed) in|not authenticated|unauthenticated|grok login", RegexOption.IGNORE_CASE).containsMatchIn(said)
}
