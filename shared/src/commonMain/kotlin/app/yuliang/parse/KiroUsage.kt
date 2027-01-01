package app.yuliang.parse

import app.yuliang.model.Provider
import app.yuliang.model.Reading
import app.yuliang.model.Source
import app.yuliang.model.WindowKind
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/**
 * `kiro-cli chat --no-interactive "/usage" --v2` 打印的文字。这不是稳定接口，版本一换就可能变样，
 * 所以只找三样东西：已用多少、总共多少、哪天重置。没有总量就不出读数，不猜。
 */
object KiroUsage {
    private val ansi = Regex("\u001B\\[[0-9;?]*[ -/]*[@-~]")
    private val covered = Regex("""([\d,]+(?:\.\d+)?)\s+of\s+([\d,]+(?:\.\d+)?)\s+(?:credits\s+)?covered""", RegexOption.IGNORE_CASE)
    private val ratio = Regex("""credits(?:\s+used)?\s*:\s*([\d,]+(?:\.\d+)?)\s*(?:/|of)\s*([\d,]+(?:\.\d+)?)""", RegexOption.IGNORE_CASE)
    private val resets = Regex("""resets\s+on\s+(?:(\d{4})-)?(\d{1,2})[/-](\d{1,2})""", RegexOption.IGNORE_CASE)

    /** 999999 是 Kiro 给“没有个人上限”的占位数。 */
    private const val NO_LIMIT = 999_999.0

    fun parse(output: String, observedAt: Instant): List<Reading> {
        val text = ansi.replace(output, "")
        val match = covered.find(text) ?: ratio.find(text) ?: return emptyList()
        val used = match.groupValues[1].replace(",", "").toDoubleOrNull() ?: return emptyList()
        val limit = match.groupValues[2].replace(",", "").toDoubleOrNull() ?: return emptyList()
        if (limit <= 0 || limit >= NO_LIMIT) return emptyList()
        return listOf(
            Reading(
                provider = Provider.KIRO,
                window = WindowKind.MONTH,
                observedAt = observedAt,
                source = Source.KIRO_CLI,
                used = used,
                limit = limit,
                unit = "credits",
                resetsAt = resetDate(text, observedAt) ?: nextMonth(observedAt),
            ),
        )
    }

    private fun resetDate(text: String, now: Instant): Instant? {
        val (year, month, day) = resets.find(text)?.destructured ?: return null
        val today = now.toLocalDateTime(TimeZone.UTC).date
        val candidates = if (year.isNotEmpty()) listOf(year.toInt()) else listOf(today.year, today.year + 1)
        return candidates.firstNotNullOfOrNull { y ->
            runCatching { LocalDate(y, month.toInt(), day.toInt()).atStartOfDayIn(TimeZone.UTC) }.getOrNull()
                ?.takeIf { it > now && it - now < 40.days }
        }
    }

    /** 官方说明：额度在每月 1 日 00:00 UTC 重置。 */
    fun nextMonth(now: Instant): Instant {
        val date = now.toLocalDateTime(TimeZone.UTC).date
        val next = if (date.month.number == 12) LocalDate(date.year + 1, 1, 1) else LocalDate(date.year, date.month.number + 1, 1)
        return next.atStartOfDayIn(TimeZone.UTC)
    }
}
