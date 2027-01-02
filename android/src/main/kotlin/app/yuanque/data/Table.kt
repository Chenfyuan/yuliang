package app.yuanque.data

import app.yuanque.words.A
import app.yuliang.model.Format
import app.yuliang.model.Reading
import app.yuliang.words.Wording
import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/** 把走势写成表格（CSV），用 Excel 和别的表格软件都能打开。没有 Key，也没有账号信息，只有用户自己起的名字。 */
class Table(private val say: Wording, private val zone: TimeZone = TimeZone.currentSystemDefault()) {
    fun of(some: List<Reading>): String = buildString {
        // 开头这个看不见的记号让 Excel 认出是 UTF-8，不然中文会变成乱码
        append('\uFEFF')
        append(say[A.CSV_HEAD].split('|').joinToString(",") { cell(it) }).append("\r\n")
        for (r in some) append(
            listOf(
                time(r.observedAt), say.name(r.provider), r.account.orEmpty(), say.quota(r.window, r.provider),
                if (r.balance == null) r.usedShare?.let { number(100 - it) }.orEmpty() else "", r.balance?.let(::number).orEmpty(), if (r.balance != null) r.unit.orEmpty() else "", r.resetsAt?.let(::time).orEmpty(),
            ).joinToString(",", transform = ::cell),
        ).append("\r\n")
    }

    private fun number(n: Double): String = (Math.round(n * 100) / 100.0).toBigDecimal().stripTrailingZeros().toPlainString()

    private fun time(at: Instant): String = at.toLocalDateTime(zone).let { t -> "%04d-%02d-%02d %s".format(t.year, t.month.number, t.day, Format.hourMinute(t)) }

    /** 有逗号、引号的包起来。名字用 = + - @ 开头的，前面垫一个撇号，不让表格软件当成公式去算。 */
    private fun cell(text: String): String {
        val safe = if (text.firstOrNull()?.let { it in "=+-@\t" } == true && text.toDoubleOrNull() == null) "'$text" else text
        return if (safe.any { it in ",\"\r\n" }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
    }
}
