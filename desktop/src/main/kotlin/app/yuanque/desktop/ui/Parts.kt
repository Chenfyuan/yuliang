package app.yuanque.desktop.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.ScrollbarStyle
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties

/** 键盘走到哪，哪里就有一圈蓝色。 */
@Composable
private fun Modifier.ring(on: Boolean, shape: Shape) = if (on) border(2.dp, look.primary.copy(alpha = .8f), shape) else this

@Composable
private fun Modifier.press(shape: Shape, base: Color, enabled: Boolean = true, role: Role = Role.Button, says: String? = null, onClick: () -> Unit): Modifier {
    val touch = remember { MutableInteractionSource() }
    val over by touch.collectIsHoveredAsState()
    val down by touch.collectIsPressedAsState()
    val focus by touch.collectIsFocusedAsState()
    val ink = if (base == look.primary) Color.White else look.text
    val tint by animateColorAsState(if (!enabled) Color.Transparent else if (down) ink.copy(alpha = .14f) else if (over) ink.copy(alpha = .07f) else Color.Transparent, tween(90))
    return clip(shape).background(base).background(tint).ring(focus, shape)
        .then(if (says == null) Modifier else Modifier.semantics { contentDescription = says })
        .clickable(touch, null, enabled, role = role, onClick = onClick)
}

/** 按钮。[main] 是一页里最该点的那个，[danger] 是删东西的。 */
@Composable
fun Push(text: String, main: Boolean = false, danger: Boolean = false, enabled: Boolean = true, m: Modifier = Modifier, says: String? = null, onClick: () -> Unit) {
    val look = look
    val alpha = if (enabled) 1f else .45f
    Row(
        m.heightIn(min = 32.dp).press(RoundedCornerShape(9.dp), (if (main) look.primary else look.control).let { it.copy(alpha = it.alpha * alpha) }, enabled, says = says, onClick = onClick).padding(14.dp, 5.dp),
        Arrangement.Center, Alignment.CenterVertically,
    ) { T(text, 14.sp, (if (main) look.onPrimary else if (danger) look.critical else look.text).let { it.copy(alpha = it.alpha * alpha) }, 500, align = TextAlign.Center) }
}

/** 标题栏上的图标按钮。 */
@Composable
fun IconPush(glyph: Glyph, says: String, size: Dp = 34.dp, icon: Dp = 15.dp, base: Color = Color.Transparent, shape: Shape = RoundedCornerShape(9.dp), onClick: () -> Unit) =
    Box(Modifier.size(size).press(shape, base, says = says, onClick = onClick), Alignment.Center) { Icon(glyph, look.text, icon) }

@Composable
fun Card(m: Modifier = Modifier, pad: PaddingValues = PaddingValues(16.dp), says: String? = null, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column((if (onClick == null) m.clip(shape).background(look.card) else m.press(shape, look.card, says = says, onClick = onClick)).border(1.dp, look.cardLine, shape).padding(pad), content = content)
}

@Composable
fun Tag(text: String) = T(text, 12.sp, look.text2, m = Modifier.clip(RoundedCornerShape(5.dp)).background(look.control).padding(horizontal = 7.dp, vertical = 1.dp), lines = 1)

@Composable
fun Toggle(on: Boolean, says: String, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val look = look
    val touch = remember { MutableInteractionSource() }
    val focus by touch.collectIsFocusedAsState()
    val at by animateDpAsState(if (on) 22.dp else 0.dp, tween(120))
    val back by animateColorAsState(if (on) look.primary else look.track, tween(120))
    Box(
        Modifier.size(48.dp, 26.dp).clip(CircleShape).background(back.copy(alpha = back.alpha * if (enabled) 1f else .5f)).ring(focus, CircleShape)
            .semantics { contentDescription = says }.toggleable(on, touch, null, enabled, Role.Switch, onChange).padding(3.dp),
    ) { Box(Modifier.offset { IntOffset(at.roundToPx(), 0) }.size(20.dp).clip(CircleShape).background(Color.White)) }
}

/** 几个里选一个，一直摆在外面。 */
@Composable
fun Segments(names: List<String>, on: Int, m: Modifier = Modifier, onPick: (Int) -> Unit) = Row(m.height(34.dp).clip(RoundedCornerShape(9.dp)).background(look.control).padding(3.dp)) {
    names.forEachIndexed { i, name ->
        val touch = remember { MutableInteractionSource() }
        val over by touch.collectIsHoveredAsState()
        val focus by touch.collectIsFocusedAsState()
        val shape = RoundedCornerShape(6.dp)
        Box(
            Modifier.defaultMinSize(72.dp).fillMaxHeight().clip(shape).background(if (i == on) (if (look.dark) Color(0xFF5E5E64) else Color.White) else if (over) look.hover else Color.Transparent).ring(focus, shape)
                .selectable(i == on, touch, null, role = Role.Tab) { onPick(i) }.padding(horizontal = 14.dp),
            Alignment.Center,
        ) { T(name, 14.sp, weight = 600, lines = 1) }
    }
}

/** 点开才看得到选项的下拉。 */
@Composable
fun Pick(names: List<String>, on: Int, says: String, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.heightIn(min = 32.dp).press(RoundedCornerShape(9.dp), look.control, role = Role.DropdownList, says = "$says, ${names[on]}") { open = true }.padding(start = 12.dp, end = 10.dp, top = 5.dp, bottom = 5.dp),
            Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
        ) { T(names[on], 14.sp, lines = 1); Icon(Glyph.DOWN, look.text2, 11.dp) }
        if (open) Menu({ open = false }, Alignment.TopEnd, 36) { names.forEachIndexed { i, name -> MenuItem(name, chosen = i == on) { open = false; if (i != on) onPick(i) } } }
    }
}

/** 弹出来的一小块菜单。点别处或者按 Esc 就收起来。 */
@Composable
fun Menu(onClose: () -> Unit, align: Alignment = Alignment.TopEnd, down: Int = 0, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Popup(align, IntOffset(0, with(androidx.compose.ui.platform.LocalDensity.current) { down.dp.roundToPx() }), onClose, properties = PopupProperties(focusable = true)) {
        Box(Modifier.padding(10.dp)) {
            Column(Modifier.shadow(10.dp, shape).clip(shape).background(look.popover).border(1.dp, look.edge, shape).padding(6.dp).width(androidx.compose.foundation.layout.IntrinsicSize.Max), content = content)
        }
    }
}

@Composable
fun MenuItem(text: String, chosen: Boolean = false, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 32.dp).press(RoundedCornerShape(7.dp), Color.Transparent, role = Role.Button, onClick = onClick).padding(12.dp, 5.dp),
    Arrangement.spacedBy(20.dp), Alignment.CenterVertically,
) { T(text, 14.sp, m = Modifier.weight(1f), lines = 1); if (chosen) Icon(Glyph.CHECK, look.text, 13.dp) else Spacer(Modifier.width(13.dp)) }

@Composable
fun MenuLine() = Box(Modifier.padding(vertical = 5.dp).fillMaxWidth().height(1.dp).background(look.divider))

/** GNOME 那样连成一组的行。 */
@Composable
fun Group(rows: List<@Composable () -> Unit>) = Card(Modifier.fillMaxWidth(), PaddingValues(0.dp)) {
    rows.forEachIndexed { i, row -> if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(look.divider)); row() }
}

@Composable
fun Line(glyph: Glyph?, title: String, detail: String? = null, onClick: (() -> Unit)? = null, end: @Composable () -> Unit = {}) = Row(
    Modifier.fillMaxWidth().then(if (onClick == null) Modifier else Modifier.press(RoundedCornerShape(0.dp), Color.Transparent, onClick = onClick)).heightIn(min = 54.dp).padding(16.dp, 8.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    if (glyph != null) Box(Modifier.width(20.dp), Alignment.Center) { Icon(glyph, look.text, 17.dp) }
    Column(Modifier.padding(start = if (glyph != null) 16.dp else 0.dp, end = 16.dp).weight(1f)) { T(title, 14.sp, line = 1.35f); if (!detail.isNullOrEmpty()) T(detail, 12.sp, look.text2) }
    end()
}

@Composable
fun Head(text: String, top: Dp = 22.dp) = T(text, 14.sp, weight = 600, m = Modifier.padding(top = top, bottom = 8.dp))

@Composable
fun Done(text: String) = Row(verticalAlignment = Alignment.CenterVertically) { Icon(Glyph.CHECK, look.accent, 14.dp); T(text, 14.sp, look.text2, m = Modifier.padding(start = 6.dp), lines = 1) }

/** 页面顶上的一条提示。[warn] 是黄的，别的是灰的。窄的时候按钮换到下一行。 */
@Composable
fun Banner(title: String, detail: String, warn: Boolean = true, m: Modifier = Modifier, button: String? = null, says: String? = null, onClick: () -> Unit = {}) {
    val shape = RoundedCornerShape(12.dp)
    Row(m.fillMaxWidth().clip(shape).background(if (warn) look.banner else look.control).border(1.dp, look.cardLine, shape).padding(16.dp, 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.align(Alignment.Top).padding(top = 2.dp)) { if (warn) Warn(16.dp) else Icon(Glyph.EYE, look.text2, 16.dp) }
        Column(Modifier.padding(start = 14.dp).weight(1f)) { T(title, 14.sp, weight = 600); if (detail.isNotEmpty()) T(detail, 13.sp, look.text2, m = Modifier.padding(top = 2.dp)) }
        if (button != null) { Spacer(Modifier.width(16.dp)); Push(button, says = says, onClick = onClick, m = Modifier.widthIn(max = 200.dp)) }
    }
}

@Composable
fun Field(label: String, value: String, onChange: (String) -> Unit, m: Modifier = Modifier, hint: String = "", secret: Boolean = false, problem: String? = null, note: String? = null, onEnter: () -> Unit = {}) {
    val look = look
    val touch = remember { MutableInteractionSource() }
    val focus by touch.collectIsFocusedAsState()
    val shape = RoundedCornerShape(9.dp)
    Column(m.fillMaxWidth()) {
        T(label, 13.sp, look.text2, m = Modifier.padding(bottom = 5.dp))
        BasicTextField(
            value, onChange, Modifier.fillMaxWidth().semantics { contentDescription = label }, singleLine = true, interactionSource = touch,
            textStyle = textStyle(14.sp, look.text), cursorBrush = SolidColor(look.accent),
            visualTransformation = if (secret) PasswordVisualTransformation('•') else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions { onEnter() },
            decorationBox = { inner ->
                Box(Modifier.fillMaxWidth().heightIn(min = 36.dp).clip(shape).background(look.control).border(if (focus) 2.dp else 1.dp, if (problem != null) look.critical else if (focus) look.primary else Color.Transparent, shape).padding(12.dp, 7.dp), Alignment.CenterStart) {
                    if (value.isEmpty()) T(hint, 14.sp, look.text3, lines = 1)
                    inner()
                }
            },
        )
        (problem ?: note)?.let { T(it, 12.sp, if (problem != null) look.critical else look.text2, m = Modifier.padding(top = 5.dp)) }
    }
}

/** 竖着滚的一页，右边有细滚动条。内容太宽时居中。 */
@Composable
fun Scroll(pad: PaddingValues, m: Modifier = Modifier, state: ScrollState = rememberScrollState(), width: Dp = 1000.dp, content: @Composable ColumnScope.() -> Unit) = Box(m) {
    Column(Modifier.fillMaxSize().verticalScroll(state), horizontalAlignment = Alignment.CenterHorizontally) { Column(Modifier.widthIn(max = width).fillMaxWidth().padding(pad), content = content) }
    Bar(state)
}

@Composable
fun BoxScope.Bar(state: ScrollState) {
    if (state.maxValue == 0 || state.maxValue == Int.MAX_VALUE) return
    VerticalScrollbar(rememberScrollbarAdapter(state), Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(2.dp), style = ScrollbarStyle(40.dp, 7.dp, CircleShape, 200, look.text.copy(alpha = .18f), look.text.copy(alpha = .4f)))
}

/** 盖在窗口上的对话框。 */
@Composable
fun Dialog(title: String, onClose: () -> Unit, width: Dp = 460.dp, closing: String, buttons: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) = Box(Modifier.fillMaxSize(), Alignment.Center) {
    val nothing = remember { MutableInteractionSource() }
    Box(Modifier.fillMaxSize().background(Color(0x66000006)).clickable(nothing, null, onClick = onClose))
    val shape = RoundedCornerShape(15.dp)
    Column(Modifier.padding(24.dp).widthIn(max = width).fillMaxWidth().shadow(18.dp, shape).clip(shape).background(look.layer).border(1.dp, if (look.dark) look.edge else Color.Transparent, shape).hoverable(nothing).clickable(remember { MutableInteractionSource() }, null, enabled = false) {}) {
        Row(Modifier.fillMaxWidth().heightIn(min = 47.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.width(34.dp))
            T(title, 14.sp, weight = 700, m = Modifier.weight(1f).padding(8.dp), align = TextAlign.Center)
            RoundClose(closing, onClose)
        }
        val state = rememberScrollState()
        Box(Modifier.weight(1f, fill = false)) {
            Column(Modifier.verticalScroll(state).padding(28.dp, 6.dp, 28.dp, if (buttons == null) 26.dp else 10.dp), content = content)
            Box(Modifier.matchParentSize()) { Bar(state) }
        }
        if (buttons != null) Row(Modifier.fillMaxWidth().padding(28.dp, 10.dp, 28.dp, 24.dp), Arrangement.spacedBy(10.dp, Alignment.End), Alignment.CenterVertically) { buttons() }
    }
}

@Composable
fun RoundClose(says: String, onClick: () -> Unit) = Box(Modifier.size(34.dp), Alignment.Center) { IconPush(Glyph.CLOSE, says, 24.dp, 11.dp, look.control, CircleShape, onClick) }
