package app.yuliang.model

import kotlinx.serialization.Serializable
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** 某个账户在某个钟头里用了多少 token，重复读的缓存不算。 */
@Serializable
data class Spend(val provider: Provider, val hour: Instant, val tokens: Long, val account: String? = null) {
    val owner: Account get() = Account(provider, account)
}

/** 某个额度用完过一次。读数只留 9 天，这个留着，用量页看 30 天时才数得清。 */
@Serializable
data class RanOut(val provider: Provider, val window: WindowKind, val at: Instant, val resetsAt: Instant? = null, val account: String? = null) {
    val owner: Account get() = Account(provider, account)

    private fun sameAs(later: RanOut): Boolean {
        val reset = resetsAt ?: return later.at - at < 1.hours
        return later.at <= reset || (later.resetsAt != null && (later.resetsAt - reset).absoluteValue < 10.minutes)
    }

    companion object {
        /** 从读数里找：已用比例到了 100% 的那几条。 */
        fun of(readings: List<Reading>): List<RanOut> =
            readings.filter { (it.usedShare ?: 0.0) >= 100 }.map { RanOut(it.provider, it.window, it.observedAt, it.resetsAt, it.account) }

        /** 同一个窗口里的合成一次。 */
        fun join(items: List<RanOut>): List<RanOut> = items.sortedBy { it.at }.fold(emptyList()) { once, next ->
            if (once.any { it.owner == next.owner && it.window == next.window && it.sameAs(next) }) once else once + next
        }
    }
}
