package app.yuliang.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.yuliang.forecast.AdviceKind
import app.yuliang.forecast.BalanceState
import app.yuliang.forecast.Headline
import app.yuliang.forecast.Overview
import app.yuliang.forecast.ToolState
import app.yuliang.forecast.WindowState
import app.yuliang.model.Format
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** 首屏。窄窗口一栏，宽窗口左边结论、右边明细。 */
@Composable
fun OverviewScreen(
    overview: Overview,
    now: Instant,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
    sample: Boolean = false,
    notice: String? = null,
    emptyAction: String = "接入工具",
) = BoxWithConstraints(modifier.fillMaxSize().background(palette.paper)) {
    val wide = maxWidth >= 720.dp
    val scroll = rememberScrollState()
    if (wide) {
        Column(Modifier.fillMaxSize().padding(horizontal = 40.dp)) {
            TopBar(overview, now, sample, onSettings, Modifier.padding(top = 20.dp, bottom = 12.dp))
            Row(Modifier.weight(1f)) {
                Column(Modifier.weight(1f).widthIn(max = 420.dp).padding(top = 28.dp, end = 48.dp)) {
                    Hero(overview, now, notice, emptyAction, onSettings)
                    if (overview.balances.isNotEmpty()) {
                        Spacer(Modifier.height(32.dp))
                        Rule()
                        BalanceRow(overview.balances)
                    }
                }
                Column(Modifier.weight(1.15f).widthIn(max = 560.dp).verticalScroll(scroll).padding(bottom = 32.dp)) {
                    overview.tools.forEachIndexed { i, t -> if (i > 0) Rule(); ToolBlock(t, now) }
                }
            }
        }
    } else {
        Column(Modifier.fillMaxSize().verticalScroll(scroll), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(horizontal = 24.dp)) {
                TopBar(overview, now, sample, onSettings, Modifier.padding(top = 10.dp))
                Spacer(Modifier.height(30.dp))
                Hero(overview, now, notice, emptyAction, onSettings)
                Spacer(Modifier.height(30.dp))
                overview.tools.forEach { Rule(); ToolBlock(it, now) }
                if (overview.balances.isNotEmpty()) {
                    Rule()
                    BalanceRow(overview.balances)
                }
                Spacer(Modifier.height(28.dp))
            }
        }
    }
}

@Composable
private fun TopBar(overview: Overview, now: Instant, sample: Boolean, onSettings: () -> Unit, modifier: Modifier) =
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Txt("余量", 15.sp, weight = 600)
        Spacer(Modifier.weight(1f))
        Txt(if (sample) "样例数据" else overview.updatedAt?.let { ago(it, now) }.orEmpty(), 12.sp, color = palette.mute)
        Spacer(Modifier.width(6.dp))
        Tappable(onSettings, Modifier.offset(x = 11.dp).size(40.dp), label = "设置") { SlidersIcon() }
    }

@Composable
private fun Hero(overview: Overview, now: Instant, notice: String?, emptyAction: String, onSettings: () -> Unit) {
    val h = Headline.of(overview, now)
    val empty = overview.advice.kind == AdviceKind.EMPTY
    Txt(h.label, if (empty) 24.sp else 15.sp, color = if (empty) palette.ink else palette.mute, weight = if (empty) 600 else 400)
    FlowRow(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        h.figures.forEach { f ->
            Row(verticalAlignment = Alignment.Bottom) {
                Txt(f.number, 72.sp, weight = 500, tracking = -.05f, line = 1.05f)
                Txt(f.unit, 20.sp, Modifier.padding(start = 8.dp, bottom = 11.dp), weight = 500)
            }
        }
    }
    Txt(h.detail, 14.sp, Modifier.padding(top = 6.dp), color = palette.mute)
    if (notice != null) Txt(notice, 13.sp, Modifier.padding(top = 10.dp), color = palette.alert)
    if (empty) SolidButton(emptyAction, onSettings, Modifier.padding(top = 20.dp))
}

@Composable
private fun ToolBlock(tool: ToolState, now: Instant) = Column(Modifier.padding(vertical = 15.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Txt(tool.provider.displayName, 15.sp, weight = 600)
        Spacer(Modifier.weight(1f))
        if (tool.stale) Txt(ago(tool.observedAt, now), 11.sp, color = palette.mute)
    }
    tool.windows.forEach { WindowRow(it, now, tool.stale) }
}

@Composable
private fun WindowRow(w: WindowState, now: Instant, stale: Boolean) {
    val left = w.leftPercent
    Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.width(118.dp)) {
            Txt(w.kind.label, 13.sp)
            Txt(w.resetsAt?.let { Format.duration(it - now) + "后重置" } ?: "已重置", 11.sp, Modifier.padding(top = 1.dp), color = palette.mute, maxLines = 1)
        }
        Ticks(left, Modifier.weight(1f).height(16.dp), faded = stale)
        Txt(
            left?.let { "${Format.percent(it)}%" } ?: "未知",
            17.sp,
            Modifier.width(56.dp),
            color = if (left != null && left < LOW) palette.alert else palette.ink,
            weight = 500, tracking = -.02f, align = TextAlign.End, maxLines = 1,
        )
    }
}

@Composable
private fun BalanceRow(balances: List<BalanceState>) = Row(Modifier.height(IntrinsicSize.Min).padding(top = 15.dp)) {
    balances.take(3).forEachIndexed { i, b ->
        if (i > 0) Box(Modifier.fillMaxHeight().width(1.dp).background(palette.line))
        Column(Modifier.weight(1f).padding(start = if (i > 0) 20.dp else 0.dp)) {
            Txt(b.provider.displayName, 12.sp, color = palette.mute, maxLines = 1)
            Txt(Format.money(b.amount, b.unit), 20.sp, weight = 500, tracking = -.02f, maxLines = 1)
        }
    }
}

fun ago(at: Instant, now: Instant): String = (now - at).let { if (it < 1.minutes) "刚刚更新" else Format.duration(it) + "前" }
