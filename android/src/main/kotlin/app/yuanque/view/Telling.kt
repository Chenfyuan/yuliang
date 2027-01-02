package app.yuanque.view

import app.yuanque.data.Call
import app.yuanque.data.Portion
import app.yuanque.data.Shelf
import app.yuanque.data.Snapshot
import app.yuanque.words.A
import app.yuanque.words.amount
import app.yuanque.words.inDays
import app.yuanque.words.tight
import app.yuliang.forecast.Alert
import app.yuliang.forecast.AlertEngine
import app.yuliang.model.Format
import app.yuliang.words.Wording
import kotlinx.datetime.TimeZone
import kotlinx.datetime.daysUntil
import kotlinx.datetime.toLocalDateTime
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/** 提醒怎么说：一个标题，一段正文。通知在圆缺外面，锁了圆缺的也要遮住金额。 */
class Telling(private val say: Wording, private val zone: TimeZone = TimeZone.currentSystemDefault()) {
    fun of(s: Snapshot, c: Call, now: Instant): Pair<String, String> {
        val name = "name" to say.title(c.account)
        val veiled = s.settings.veiled(outside = true)
        return when (c) {
            is Call.Near -> say.alert(c.alert, s.overview(now), now, zone).let { it.title to it.text }
            // 和“只剩 5%”说的是同一种话，数字写真实的剩余
            is Call.Line -> say.alert(Alert(c.account.provider, c.window, AlertEngine.LOW, c.resetsAt, c.account.name), s.overview(now), now, zone).let { it.title to it.text }
            is Call.Spare -> say[A.CALL_SPARE, name, "left" to c.left] to say[A.CALL_SPARE_TEXT, "quota" to say.quota(c.window, c.account.provider), "reset" to say.whenAt(c.resetsAt, now, zone)]
            is Call.Today -> say[A.CALL_TODAY, name] to say[A.CALL_TODAY_TEXT, "quota" to say.quota(c.portion.window, c.account.provider), "share" to Shares(c.portion).share, "spent" to Shares(c.portion).spent]
            is Call.Money -> if (c.amount <= 0) say[A.CALL_MONEY_OUT, name] to say[A.MONEY_OUT] else (if (veiled) say[A.CALL_MONEY_LOW, name] else say[A.CALL_MONEY, name, "amount" to say.amount(c.amount, c.unit)]) to when {
                c.lasts != null -> say[A.MONEY_STORY, "duration" to say.mid(A.ABOUT_DURATION, "duration" to say.duration(if (c.lasts >= 1.days) (c.lasts / 1.days).roundToInt().days else c.lasts))]
                veiled -> say[A.CALL_MONEY_BELOW]
                else -> say[A.CALL_MONEY_FLOOR, "floor" to say.amount(c.floor ?: 0.0, c.unit)]
            }
            is Call.Dead -> if (Shelf.login(c.account.provider)) say[A.LOGIN_DEAD, name] to say[A.LOGIN_DEAD_TEXT] else say[if (Shelf.of(c.account.provider).token) A.DEAD_TOKEN else A.DEAD_KEY, name] to say[A.DEAD_TEXT]
            is Call.Plan -> ("when" to say.inDays(now.toLocalDateTime(zone).date.daysUntil(c.day).coerceAtLeast(0))).let { at -> say[if (c.auto) A.CALL_PLAN_AUTO else A.CALL_PLAN_ONCE, name, at] to say[if (c.auto) A.CALL_PLAN_AUTO_TEXT else A.CALL_PLAN_ONCE_TEXT, "date" to say.day(c.day)] }
            is Call.Renew -> say[A.LOGIN_SOON, name] to say[A.LOGIN_SOON_NOTE, "when" to say.whenAt(c.at, now, zone)]
        }.let { (title, text) -> title.tight() to text.tight() }
    }
}

/** 今天的份额写成百分比。每月的额度分到一天只有百分之三左右，小于 10 的写一位小数，三个数加得起来。 */
class Shares(p: Portion) {
    private val fine = p.share < 10
    private val a = tenths(p.share)
    private val b = tenths(p.spent)
    val share = text(a)
    val spent = text(b)
    /** 还没用完就不写 0。 */
    val left = text((a - b).coerceAtLeast(if (fine) 1 else 10))

    private fun tenths(x: Double) = if (fine) (x * 10).roundToInt() else x.roundToInt() * 10
    private fun text(n: Int) = (if (n % 10 == 0) "${n / 10}" else "${n / 10}.${n % 10}") + "%"
}
