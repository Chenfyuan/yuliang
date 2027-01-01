package app.yuliang.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 剩余低于这个百分比就变红。 */
const val LOW = 25.0

/** 一排细刻度，深色的是还剩下的。 */
@Composable
fun Ticks(left: Double?, modifier: Modifier = Modifier, faded: Boolean = false, pitch: Dp = 5.dp, thick: Dp = 2.dp) {
    val p = palette
    val share by animateFloatAsState(((left ?: 0.0) / 100).toFloat(), tween(700))
    val color = when {
        left != null && left < LOW -> p.alert
        faded -> p.mute
        else -> p.ink
    }
    Canvas(modifier.semantics { contentDescription = if (left == null) "没有数据" else "剩余 ${left.toInt()}%" }) {
        val n = (size.width / pitch.toPx()).toInt().coerceAtLeast(2)
        val step = (size.width - thick.toPx()) / (n - 1)
        // 还剩一点点也至少亮一根，用完才全灭
        val on = if (share <= 0f) 0 else (n * share).let { if (it < 1f) 1 else kotlin.math.round(it).toInt() }
        for (i in 0 until n) {
            drawRoundRect(if (i < on) color else p.tick, Offset(i * step, 0f), Size(thick.toPx(), size.height), CornerRadius(thick.toPx() / 2))
        }
    }
}

@Composable
fun Rule(modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(1.dp).background(palette.line))

/** 可点的文字或图标，悬停和按下时底色变一点。 */
@Composable
fun Tappable(onClick: () -> Unit, modifier: Modifier = Modifier, label: String? = null, content: @Composable () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    Box(
        modifier.clip(RoundedCornerShape(8.dp))
            .background(if (hovered || pressed) palette.press else Color.Transparent)
            .hoverable(source)
            .clickable(source, indication = null, role = Role.Button, onClickLabel = label, onClick = onClick)
            .then(if (label != null) Modifier.semantics { contentDescription = label } else Modifier),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
fun SlidersIcon(color: Color = palette.ink) = Canvas(Modifier.size(18.dp)) {
    val u = size.width / 18
    fun row(y: Float, knob: Float) {
        drawLine(color, Offset(2 * u, y * u), Offset(16 * u, y * u), 1.5f * u, StrokeCap.Round)
        drawCircle(color, 2.6f * u, Offset(knob * u, y * u))
    }
    row(5.5f, 11.5f)
    row(12.5f, 6.5f)
}

@Composable
fun BackIcon(color: Color = palette.ink) = Canvas(Modifier.size(18.dp)) {
    val u = size.width / 18
    drawLine(color, Offset(11 * u, 4 * u), Offset(6 * u, 9 * u), 1.6f * u, StrokeCap.Round)
    drawLine(color, Offset(6 * u, 9 * u), Offset(11 * u, 14 * u), 1.6f * u, StrokeCap.Round)
}

@Composable
fun SolidButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val p = palette
    Box(
        modifier.clip(RoundedCornerShape(10.dp)).background(if (enabled) p.ink else p.tick)
            .clickable(enabled, role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = 40.dp).padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) { Txt(text, 14.sp, color = if (enabled) p.paper else p.mute, weight = 500) }
}

@Composable
fun LineButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) = Tappable(
    onClick, modifier.border(1.dp, palette.line, RoundedCornerShape(8.dp)),
) { Box(Modifier.defaultMinSize(minHeight = 32.dp).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) { Txt(text, 13.sp, weight = 500) } }

@Composable
fun Toggle(on: Boolean, onChange: (Boolean) -> Unit, label: String) {
    val p = palette
    val x by animateFloatAsState(if (on) 1f else 0f, tween(160))
    Box(Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Switch, onClickLabel = label) { onChange(!on) }.semantics { contentDescription = label + if (on) "，已开" else "，已关" }) {
        Canvas(Modifier.size(40.dp, 24.dp)) {
            val r = size.height / 2
            drawRoundRect(if (on) p.ink else p.tick, cornerRadius = CornerRadius(r))
            drawCircle(if (on) p.paper else if (p.dark) p.mute else p.paper, r - 3.dp.toPx(), Offset(r + x * (size.width - 2 * r), r))
        }
    }
}

@Composable
fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    hint: String = "",
    secret: Boolean = false,
    keyboard: KeyboardType = KeyboardType.Text,
) {
    val p = palette
    Column(modifier) {
        Txt(label, 12.sp, color = p.mute)
        BasicTextField(
            value, onChange,
            Modifier.fillMaxWidth().padding(top = 6.dp),
            textStyle = TextStyle(color = p.ink, fontSize = 15.sp, fontFamily = LocalGeist.current),
            singleLine = true,
            cursorBrush = SolidColor(p.ink),
            keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else keyboard, autoCorrectEnabled = false),
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            decorationBox = { inner ->
                Box(Modifier.fillMaxWidth().border(1.dp, p.line, RoundedCornerShape(8.dp)).height(42.dp).padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Txt(hint, 15.sp, color = p.mute.copy(alpha = .6f), maxLines = 1)
                    inner()
                }
            },
        )
    }
}

/** 设置页的一组：标题、说明和内容，用细线隔开。 */
@Composable
fun Section(title: String, note: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Rule()
    Column(Modifier.padding(vertical = 18.dp)) {
        Txt(title, 15.sp, weight = 600)
        if (note != null) Txt(note, 13.sp, Modifier.padding(top = 3.dp), color = palette.mute)
        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
    }
}

/** 设置页的一行：左边名称和状态，右边操作。 */
@Composable
fun SettingRow(title: String, status: String? = null, alert: Boolean = false, action: @Composable () -> Unit = {}) =
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Txt(title, 14.sp)
            if (status != null) Txt(status, 12.sp, color = if (alert) palette.alert else palette.mute)
        }
        Spacer(Modifier.width(12.dp))
        action()
    }
