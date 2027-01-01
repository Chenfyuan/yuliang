package app.yuliang.forecast

import app.yuliang.model.Account
import app.yuliang.model.Format
import app.yuliang.model.WindowKind
import kotlin.time.Instant

enum class VerdictKind {
    /** 还没有数据。 */
    EMPTY,
    /** 只有以前的读数，现在一个都问不到。 */
    UNREADABLE,
    /** 照现在的速度，重置前会用完。 */
    RUNS_OUT,
    /** 已经用完了。 */
    GONE,
    /** 平时在用的那个问不到，先用 [Verdict.about]。 */
    INSTEAD,
    /** 所有额度都还没开始用。 */
    FULL,
    /** 数据还不够估，剩得不多了。 */
    UNSURE_LOW,
    /** 数据还不够估，剩得还多。 */
    UNSURE,
    /** 撑得到重置。 */
    ENOUGH,
}

/** 首屏的结论，只有取值和数字。要说成一句话，用 [app.yuliang.words.Wording.headline]。 */
data class Verdict(
    val kind: VerdictKind,
    /** 说的是哪个账户。 */
    val about: Account? = null,
    val runsOutAt: Instant? = null,
    val backAt: Instant? = null,
    /** 中间可以换去哪个。 */
    val next: Account? = null,
    /** 有别的工具，但也不够用。 */
    val nothingElse: Boolean = false,
    /** [about] 最先卡住你的那个额度，和它还剩百分之几。 */
    val window: WindowKind? = null,
    val left: Int? = null,
    /** 说的那个额度是满的，用了才开始计时。 */
    val idle: Boolean = false,
    /** [about] 够用，但别的工具里有快用完的。 */
    val othersShort: Boolean = false,
    /** 现在问不到的账户。 */
    val lost: List<Account> = emptyList(),
) {
    companion object {
        fun of(overview: Overview, now: Instant): Verdict {
            val a = overview.advice
            val lost = overview.unreadable
            val about = a.current ?: return Verdict(if (lost.isEmpty()) VerdictKind.EMPTY else VerdictKind.UNREADABLE, lost = lost)
            val tight = overview.tool(about)?.tightest
            val base = Verdict(VerdictKind.ENOUGH, about, window = tight?.kind, left = tight?.leftPercent?.let(Format::percent), idle = tight?.idle == true, lost = lost)
            if (a.kind != AdviceKind.FINE) {
                val out = a.runsOutAt?.takeIf { it > now }
                return base.copy(
                    kind = if (out != null) VerdictKind.RUNS_OUT else VerdictKind.GONE, runsOutAt = out, backAt = a.backAt?.takeIf { it > now },
                    next = a.next, nothingElse = a.next == null && overview.readable.size > 1,
                )
            }
            return when {
                lost.isNotEmpty() -> base.copy(kind = VerdictKind.INSTEAD)
                overview.readable.all { t -> t.windows.all { it.idle } } -> base.copy(kind = VerdictKind.FULL)
                tight?.forecast?.outlook == Outlook.UNKNOWN -> base.copy(kind = if (base.left != null && base.left <= 20) VerdictKind.UNSURE_LOW else VerdictKind.UNSURE)
                else -> base.copy(othersShort = overview.readable.any { t -> t.tightest?.forecast?.outlook.let { it == Outlook.EXHAUSTED || it == Outlook.RUNS_OUT } })
            }
        }
    }
}
