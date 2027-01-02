package app.yuanque.data

import app.yuliang.forecast.Outlook
import app.yuliang.forecast.Overview
import app.yuliang.forecast.ToolState
import app.yuliang.forecast.WindowState
import app.yuliang.model.Account
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

/** 一件要紧的事：[account] 在 [at] 用完。[window] 是空的，说的就是余额。 */
data class Matter(val account: Account, val at: Instant, val window: WindowState?) {
    /** 已经用完了，在等重置。 */
    val gone: Boolean get() = window?.forecast?.outlook == Outlook.EXHAUSTED
}

/**
 * 首页的大字先说哪一件，这是安卓自己的规矩：一天以内会用完的，最早用完的先说，额度和余额一起比；
 * 一天以内都没有会用完的，才说够用。早就用完、也没在用的不一直占着首页。
 */
object Urgent {
    private val SOON = 24.hours

    /** 最急的在前。 */
    fun of(s: Snapshot, seen: Overview, now: Instant): List<Matter> {
        val quotas = seen.readable.mapNotNull { tool ->
            val w = tool.tightest ?: return@mapNotNull null
            when (w.forecast.outlook) {
                Outlook.EXHAUSTED -> Matter(tool.owner, now, w).takeIf { seen.advice.current == tool.owner }
                Outlook.RUNS_OUT -> Matter(tool.owner, w.forecast.runsOutAt ?: now, w)
                else -> null
            }
        }
        return (quotas + purses(s, seen, now)).filter { it.at - now < SOON }.sortedBy { it.at }
    }

    /** 一天以后才用完的里面最早的那个。 */
    fun later(seen: Overview): Matter? =
        seen.readable.mapNotNull { tool -> tool.tightest?.takeIf { it.forecast.outlook == Outlook.RUNS_OUT }?.let { w -> w.forecast.runsOutAt?.let { Matter(tool.owner, it, w) } } }.minByOrNull { it.at }

    private fun purses(s: Snapshot, seen: Overview, now: Instant): List<Matter> = seen.balances.map { it.owner }.distinct()
        .filter { a -> s.ledger.line(a)?.let { s.lost(it, now) } != true }
        .mapNotNull { a -> s.burn(a, now)?.lasts?.let { Matter(a, now + it, null) } }

    /** [from] 在 [at] 用完以后可以换谁：到那时还有得用，一个钟头里也不会用完。剩得最多的先推荐。 */
    fun next(s: Snapshot, all: Overview, from: Account, at: Instant): Account? = all.readable
        .filter { it.owner != from && it.owner.key !in s.settings.hidden && it.usableAt(at) }.maxByOrNull { it.tightest?.leftPercent ?: 0.0 }?.owner

    /** 套餐都不够用时，还有余额的那个。几个都有的，用得最久的先推荐。 */
    fun purse(s: Snapshot, seen: Overview, from: Account, now: Instant, at: Instant): Account? = seen.balances
        .filter { it.owner != from && it.amount > 0 && s.ledger.line(it.owner)?.let { l -> s.lost(l, now) } != true }
        .map { it.owner }.distinct().map { it to s.burn(it, now) }.filter { (_, b) -> b == null || b.lasts == null || now + b.lasts > at + 1.hours }
        .maxByOrNull { (_, b) -> b?.lasts ?: 0.hours }?.first

    private fun ToolState.usableAt(at: Instant): Boolean = windows.isNotEmpty() && windows.all { w ->
        when (w.forecast.outlook) {
            Outlook.EXHAUSTED -> w.resetsAt.let { it != null && it <= at }
            Outlook.RUNS_OUT -> w.forecast.runsOutAt.let { it != null && it > at + 1.hours }
            else -> (w.leftPercent ?: 0.0) >= 5.0
        }
    }
}
