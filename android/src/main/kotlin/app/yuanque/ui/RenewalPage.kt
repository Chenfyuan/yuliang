package app.yuanque.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.yuanque.R
import app.yuanque.data.Renewal
import app.yuanque.view.RenewalView
import app.yuanque.words.A
import app.yuanque.words.say
import app.yuanque.words.sayCount
import app.yuliang.words.W
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/**
 * 填套餐哪天到期：选一天，到了会不会自动续，提前几天提醒。改一下就存一下，没有“保存”。
 * [metered] 是有额度窗口的套餐，这类多半每月自动续，先替用户选上。
 */
@Composable
fun RenewalPage(r: RenewalView, today: LocalDate, metered: Boolean, blocked: Boolean, insets: PaddingValues, onUnblock: () -> Unit, onSave: (Renewal?) -> Unit) = Page(insets) {
    var choosing by rememberSaveable { mutableStateOf<String?>(null) }
    val set = r.set
    fun save(next: Renewal) = onSave(next.copy(since = today))
    val every = listOf(A.RENEW_ONCE, A.RENEW_MONTH, A.RENEW_YEAR).map { say(it) }
    val ahead = Renewal.AHEAD.map { n -> if (n == null) say(A.RENEW_AHEAD_NONE) else if (n == 0) say(A.RENEW_AHEAD_DAY) else sayCount(A.RENEW_AHEAD_DAYS, n) }
    @Composable fun Value(text: String) = T(text, 15.sp, color = tones.accent, weight = 600)

    T(say(A.RENEW_INTRO), 15.sp, Modifier.padding(start = 4.dp, end = 4.dp, bottom = 18.dp), tones.text2, line = 1.5f)
    Group(listOfNotNull(
        { Entry(say(A.RENEW_DATE), onClick = { choosing = "date" }) { Value(r.date.ifEmpty { say(A.RENEW_PICK) }) } },
        if (set == null) null else ({ Entry(say(A.RENEW_EVERY), onClick = { choosing = "every" }) { Value(every[set.every.ordinal]) } }),
        if (set == null) null else ({ Entry(say(A.RENEW_AHEAD), onClick = { choosing = "ahead" }) { Value(ahead[Renewal.AHEAD.indexOf(set.ahead).coerceAtLeast(0)]) } }),
    ))
    if (set != null) {
        GroupNote(r.note)
        if (blocked && set.ahead != null) {
            Spacer(Modifier.height(18.dp))
            Group(listOf { Entry(say(A.BLOCKED_TITLE), say(A.BLOCKED_NOTE), lead = { Glyph(R.drawable.g_warn, tones.caution, 21.dp) }, onClick = onUnblock) { Next() } })
        }
        TextAct(say(A.RENEW_DROP), { onSave(null) }, Modifier.padding(top = 8.dp), 15.sp, tones.critical)
    }

    val no = { choosing = null }
    when (choosing) {
        // 日子没改的不动：31 号续的，二月显示 28 号，不能就这么变成 28 号
        "date" -> PickDay(r.next ?: today, no) { no(); if (it != r.next) save(set?.copy(date = it) ?: Renewal(it, if (metered) Renewal.Every.MONTH else Renewal.Every.ONCE)) }
        "every" -> Choose(say(A.RENEW_EVERY), every, set?.every?.ordinal ?: 0, no) { no(); if (set != null) save(set.copy(every = Renewal.Every.entries[it])) }
        "ahead" -> Choose(say(A.RENEW_AHEAD), ahead, Renewal.AHEAD.indexOf(set?.ahead), no) { no(); if (set != null) save(set.copy(ahead = Renewal.AHEAD[it])) }
    }
}

/** 系统样子的日历。它里面的日子都按 UTC 算。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PickDay(on: LocalDate, onNo: () -> Unit, onPick: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(on.atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds(), yearRange = on.year - 1..on.year + 5)
    val colors = DatePickerDefaults.colors(containerColor = tones.card)
    DatePickerDialog(
        onNo, { TextAct(say(A.DONE), { state.selectedDateMillis?.let { onPick(Instant.fromEpochMilliseconds(it).toLocalDateTime(TimeZone.UTC).date) } ?: onNo() }, size = 15.sp) },
        dismissButton = { TextAct(say(W.BUTTON_CANCEL), onNo, size = 15.sp) }, colors = colors,
    ) { Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState())) { DatePicker(state, title = { T(say(A.RENEW_DATE), 14.sp, Modifier.padding(start = 24.dp, top = 18.dp), tones.text2) }, showModeToggle = false, colors = colors) } }
}
