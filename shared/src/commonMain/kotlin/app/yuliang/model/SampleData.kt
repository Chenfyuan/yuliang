package app.yuliang.model

import app.yuliang.parse.KiroUsage
import kotlinx.datetime.TimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** “先用示例数据看看”用的数字。界面里必须同时标明是示例；不存盘、不同步，也不和真的读数混在一起。 */
object SampleData {
    fun history(now: Instant): List<Reading> = buildList {
        fun used(p: Provider, w: WindowKind, reset: Instant, vararg points: Pair<Int, Double>) =
            points.forEach { (minutes, percent) -> add(Reading(p, w, now - at(minutes), Source.SAMPLE, usedPercent = percent, resetsAt = reset)) }

        // 上一个 5 小时用完过，这一个照现在的速度也撑不到重置
        used(Provider.CLAUDE_CODE, WindowKind.FIVE_HOUR, now - 215.minutes, 510 to 2.0, 470 to 11.0, 430 to 26.0, 390 to 48.0, 350 to 71.0, 310 to 90.0, 285 to 100.0)
        used(
            Provider.CLAUDE_CODE, WindowKind.FIVE_HOUR, now + 85.minutes,
            205 to 2.0, 170 to 12.0, 140 to 24.0, 110 to 39.0, 80 to 51.0, 60 to 57.0, 45 to 62.0, 30 to 67.5, 15 to 73.0, 0 to 78.0,
        )
        used(Provider.CLAUDE_CODE, WindowKind.WEEK, now + 98.hours, 4000 to 4.0, 2900 to 15.0, 1500 to 27.0, 400 to 36.0, 0 to 39.0)
        used(Provider.CODEX, WindowKind.FIVE_HOUR, now - 91.minutes, 400 to 3.0, 330 to 14.0, 260 to 20.0, 120 to 21.0)
        used(Provider.CODEX, WindowKind.FIVE_HOUR, now + 209.minutes, 85 to 1.0, 50 to 5.0, 25 to 9.0, 0 to 12.0)
        used(Provider.CODEX, WindowKind.WEEK, now + 77.hours, 5000 to 6.0, 3600 to 18.0, 2000 to 27.0, 500 to 34.0, 0 to 36.0)
        for ((minutes, spent) in listOf(8000 to 540.0, 4000 to 566.0, 0 to 590.0)) {
            add(Reading(Provider.KIRO, WindowKind.MONTH, now - at(minutes), Source.SAMPLE, used = spent, limit = 1000.0, unit = "credits", resetsAt = KiroUsage.nextMonth(now)))
        }
        add(Reading(Provider.OPENROUTER, WindowKind.BALANCE, now - 6.minutes, Source.SAMPLE, balance = 12.4, unit = "USD"))
        add(Reading(Provider.DEEPSEEK, WindowKind.BALANCE, now - 6.minutes, Source.SAMPLE, balance = 36.8, unit = "CNY"))
    }

    /** 0 是半分钟前刚读到的。 */
    private fun at(minutes: Int) = if (minutes == 0) 30.seconds else minutes.minutes

    val plans: Map<Account, String> = mapOf(Account(Provider.CLAUDE_CODE) to "Max", Account(Provider.CODEX) to "Plus")

    fun ranOut(now: Instant): List<RanOut> =
        listOf(12.days, 4.days, 2.days, 285.minutes).map { RanOut(Provider.CLAUDE_CODE, WindowKind.FIVE_HOUR, now - it) }

    /** 最近 31 天：白天忙，下午最忙，周末少。 */
    fun usage(now: Instant, zone: TimeZone = TimeZone.currentSystemDefault()): List<Spend> = buildList {
        val hour = Instant.fromEpochSeconds(now.epochSeconds / 3600 * 3600)
        for (i in 0 until 31 * 24) {
            val at = hour - i.hours
            val t = at.toLocalDateTime(zone)
            val busy = when (t.hour) {
                in 9..11 -> 9
                in 12..13 -> 4
                in 14..17 -> 21
                in 18..19 -> 8
                in 20..22 -> 5
                else -> continue
            }
            val week = if (t.date.dayOfWeek.isoDayNumber > 5) 0.2 else 1.0
            val wave = 0.75 + (t.date.day * 7 + t.hour * 3) % 11 / 20.0
            add(Spend(Provider.CLAUDE_CODE, at, (busy * week * wave * 11_000).toLong()))
            if (t.hour % 3 != 0) add(Spend(Provider.CODEX, at, (busy * week * wave * 5_000).toLong()))
        }
    }
}
