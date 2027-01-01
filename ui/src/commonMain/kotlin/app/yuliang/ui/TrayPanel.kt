package app.yuliang.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.yuliang.forecast.Headline
import app.yuliang.forecast.Overview
import app.yuliang.forecast.ToolState
import app.yuliang.model.Format
import kotlin.time.Instant

/** 每个工具一行，只显示最先卡住你的那个窗口。托盘面板和安卓小组件的排版一致。 */
@Composable
fun CompactRow(tool: ToolState, now: Instant) {
    val w = tool.tightest ?: return
    val left = w.leftPercent
    Row(verticalAlignment = Alignment.CenterVertically) {
        Txt(tool.provider.shortName, 13.sp, Modifier.width(62.dp), weight = 500, maxLines = 1)
        Ticks(left, Modifier.weight(1f).height(14.dp), faded = tool.stale)
        Txt(
            left?.let { "${Format.percent(it)}%" } ?: "未知", 14.sp, Modifier.width(48.dp),
            color = if (left != null && left < LOW) palette.alert else palette.ink, weight = 500, align = TextAlign.End, maxLines = 1,
        )
        Txt(w.resetsAt?.let { Format.shortDuration(it - now) }.orEmpty(), 12.sp, Modifier.width(58.dp), color = palette.mute, align = TextAlign.End, maxLines = 1)
    }
}

@Composable
fun TrayPanel(
    overview: Overview,
    now: Instant,
    onOpen: () -> Unit,
    onSettings: () -> Unit,
    onQuit: () -> Unit,
    modifier: Modifier = Modifier,
    sample: Boolean = false,
) {
    val shape = RoundedCornerShape(14.dp)
    val h = Headline.of(overview, now)
    Column(modifier.width(360.dp).clip(shape).background(palette.paper).border(1.dp, palette.line, shape)) {
        Column(Modifier.padding(20.dp)) {
            Txt(h.line, 17.sp, weight = 600, tracking = -.01f)
            Txt(if (sample) "样例数据。${h.detail}" else h.detail, 12.5.sp, Modifier.padding(top = 3.dp), color = palette.mute)
            if (overview.tools.isNotEmpty()) {
                Spacer(Modifier.height(18.dp))
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { overview.tools.forEach { CompactRow(it, now) } }
            }
        }
        if (overview.balances.isNotEmpty()) {
            Rule()
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                overview.balances.take(2).forEach { b ->
                    Row {
                        Txt(b.provider.displayName, 12.sp, color = palette.mute)
                        Spacer(Modifier.width(6.dp))
                        Txt(Format.money(b.amount, b.unit), 12.sp, weight = 500)
                    }
                }
            }
        }
        Rule()
        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            PanelButton("打开圆缺", onOpen, strong = true)
            Spacer(Modifier.weight(1f))
            PanelButton("设置", onSettings)
            PanelButton("退出", onQuit)
        }
    }
}

@Composable
private fun PanelButton(text: String, onClick: () -> Unit, strong: Boolean = false) = Tappable(onClick) {
    Box(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
        Txt(text, 12.5.sp, color = if (strong) palette.ink else palette.mute, weight = if (strong) 500 else 400)
    }
}
