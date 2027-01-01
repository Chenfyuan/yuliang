package app.yuliang.model

import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** 样例数据，界面里必须同时标明“样例数据”。 */
object SampleData {
    fun history(now: Instant): List<Reading> {
        fun r(p: Provider, w: WindowKind, used: Double, ago: Duration, resetsIn: Duration) =
            Reading(p, w, now - ago, Source.SAMPLE, usedPercent = used, resetsAt = now + resetsIn)
        val claude = (0..12).map { i -> r(Provider.CLAUDE_CODE, WindowKind.FIVE_HOUR, 78.0 - 27.5 * i * 5 / 60, (1 + i * 5).minutes, 86.minutes) }
        return claude + listOf(
            r(Provider.CLAUDE_CODE, WindowKind.WEEK, 20.0, 40.hours, 4.days + 2.hours),
            r(Provider.CLAUDE_CODE, WindowKind.WEEK, 39.0, 1.minutes, 4.days + 2.hours),
            r(Provider.CODEX, WindowKind.FIVE_HOUR, 12.0, 24.minutes, 210.minutes),
            r(Provider.CODEX, WindowKind.WEEK, 36.0, 24.minutes, 3.days + 5.hours),
            Reading(Provider.KIRO, WindowKind.MONTH, now - 20.minutes, Source.SAMPLE, used = 590.0, limit = 1000.0, unit = "credits", resetsAt = now + 12.days + 3.hours),
            Reading(Provider.OPENROUTER, WindowKind.BALANCE, now - 6.minutes, Source.SAMPLE, balance = 12.4, unit = "USD"),
            Reading(Provider.DEEPSEEK, WindowKind.BALANCE, now - 6.minutes, Source.SAMPLE, balance = 36.8, unit = "CNY"),
        )
    }
}
