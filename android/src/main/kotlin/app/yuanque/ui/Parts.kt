package app.yuanque.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.yuanque.R
import app.yuanque.view.Mood
import app.yuanque.view.Notice
import app.yuanque.words.A
import app.yuanque.words.say
import app.yuliang.words.W

/** 卡片圆角。分组列表里相邻的角小，两头的角大。 */
private val Round = 20.dp
private val Tight = 5.dp

fun styleOf(size: TextUnit, color: Color, weight: Int = 400, align: TextAlign = TextAlign.Start, line: Float = 1.4f) =
    TextStyle(color = color, fontSize = size, fontWeight = FontWeight(weight), textAlign = align, lineHeight = line.em, fontFeatureSettings = "tnum")

@Composable
fun T(text: String, size: TextUnit, modifier: Modifier = Modifier, color: Color = tones.text, weight: Int = 400, align: TextAlign = TextAlign.Start, line: Float = 1.4f, maxLines: Int = Int.MAX_VALUE) =
    BasicText(text, modifier, styleOf(size, color, weight, align, line), maxLines = maxLines, overflow = TextOverflow.Ellipsis)

@Composable
fun T(text: AnnotatedString, size: TextUnit, modifier: Modifier = Modifier, color: Color = tones.text, weight: Int = 400, line: Float = 1.4f, maxLines: Int = Int.MAX_VALUE) =
    BasicText(text, modifier, styleOf(size, color, weight, TextAlign.Start, line), maxLines = maxLines, overflow = TextOverflow.Ellipsis)

@Composable
fun Glyph(@DrawableRes id: Int, color: Color = tones.text, size: Dp = 23.dp, modifier: Modifier = Modifier) =
    Image(painterResource(id), null, modifier.size(size), colorFilter = ColorFilter.tint(color))

/** 细圆环：剩多少画多少。 */
@Composable
fun Ring(left: Int?, color: Color, size: Dp, stroke: Dp, modifier: Modifier = Modifier) {
    val track = tones.track
    val share by animateFloatAsState((left ?: 0) / 100f, spring(dampingRatio = .9f, stiffness = 90f), label = "ring")
    Canvas(modifier.size(size)) {
        val w = stroke.toPx()
        val at = Offset(w / 2, w / 2)
        val box = Size(this.size.width - w, this.size.height - w)
        drawArc(track, 0f, 360f, false, at, box, style = Stroke(w * .55f))
        if (left != null && left > 0) drawArc(color, -90f, 360f * share, false, at, box, style = Stroke(w, cap = StrokeCap.Round))
    }
}

@Composable
fun Gauge(left: Int?, mood: Mood, @DrawableRes glyph: Int, size: Dp = 38.dp, stroke: Dp = 2.6.dp, faded: Boolean = false) = Box(contentAlignment = Alignment.Center) {
    Ring(left, if (faded) tones.text3 else mood.color(), size, stroke)
    Glyph(glyph, if (faded) tones.text3 else tones.text, size * .42f)
}

@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(Round)).background(tones.card).padding(horizontal = 18.dp, vertical = 16.dp), content = content)

/** 分组列表：每行一块，整组的四个角是大圆角。 */
@Composable
fun Group(rows: List<@Composable () -> Unit>, modifier: Modifier = Modifier) = Column(modifier.fillMaxWidth(), Arrangement.spacedBy(2.dp)) {
    rows.forEachIndexed { i, row ->
        val a = if (i == 0) Round else Tight
        val b = if (i == rows.lastIndex) Round else Tight
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(a, a, b, b)).background(tones.card)) { row() }
    }
}

@Composable
fun Entry(
    title: String,
    note: String? = null,
    faded: Boolean = false,
    lead: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    clickLabel: String? = null,
    below: Alignment.Horizontal = Alignment.Start,
    end: @Composable () -> Unit = {},
) = Row(
    Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClickLabel = clickLabel, role = Role.Button, onClick = onClick) else Modifier)
        .heightIn(min = if (note == null) 56.dp else 72.dp).padding(horizontal = 16.dp, vertical = if (note == null) 8.dp else 11.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    if (lead != null) Box(Modifier.padding(end = 14.dp).width(38.dp), Alignment.Center) { lead() }
    Sides(Modifier.weight(1f), below, {
        Column {
            T(title, 16.sp, color = if (faded) tones.text2 else tones.text, weight = if (note != null && lead != null) 500 else 400, line = 1.3f, maxLines = 2)
            if (note != null) T(note, 14.sp, color = tones.text2, line = 1.35f)
        }
    }, end)
}

/** 左边说是什么，右边是多少。字调大了或者右边太长，一行挤不下时右边换到下面，不把左边挤成窄窄一条。 */
@Composable
fun Sides(modifier: Modifier = Modifier, below: Alignment.Horizontal = Alignment.Start, left: @Composable () -> Unit, right: @Composable () -> Unit) = Layout({ Box { left() }; Box { right() } }, modifier) { (a, b), c ->
    val all = c.maxWidth
    val gap = 10.dp.roundToPx()
    val want = b.maxIntrinsicWidth(Constraints.Infinity)
    if (want == 0 || all - want - gap >= minOf(a.maxIntrinsicWidth(Constraints.Infinity), all / 2)) {
        val r = b.measure(Constraints(maxWidth = all))
        val l = a.measure(Constraints(maxWidth = all - r.width - if (want == 0) 0 else gap))
        val h = maxOf(l.height, r.height)
        layout(all, h) { l.placeRelative(0, (h - l.height) / 2); r.placeRelative(all - r.width, (h - r.height) / 2) }
    } else {
        val l = a.measure(Constraints(maxWidth = all))
        val r = b.measure(Constraints(maxWidth = all))
        val top = l.height + 2.dp.roundToPx()
        layout(all, top + r.height) { l.placeRelative(0, 0); r.placeRelative(below.align(r.width, all, layoutDirection), top) }
    }
}

@Composable
fun SwitchEntry(title: String, on: Boolean, onChange: (Boolean) -> Unit, note: String? = null, enabled: Boolean = true, lead: (@Composable () -> Unit)? = null) = Row(
    Modifier.fillMaxWidth().toggleable(on, enabled, Role.Switch, onValueChange = onChange).heightIn(min = if (note == null) 56.dp else 72.dp).padding(horizontal = 16.dp, vertical = if (note == null) 8.dp else 11.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    if (lead != null) Box(Modifier.padding(end = 14.dp).width(38.dp), Alignment.Center) { lead() }
    Column(Modifier.weight(1f).padding(end = 10.dp)) {
        T(title, 16.sp, color = if (enabled) tones.text else tones.text3, weight = if (note != null && lead != null) 500 else 400, line = 1.3f)
        if (note != null) T(note, 14.sp, color = tones.text2, line = 1.35f)
    }
    Switch(
        on, null, enabled = enabled,
        thumbContent = if (on) ({ Glyph(R.drawable.g_check, tones.accent, 13.dp) }) else null,
        colors = SwitchDefaults.colors(checkedTrackColor = tones.accent, checkedThumbColor = tones.onAccent, uncheckedTrackColor = tones.control, uncheckedBorderColor = tones.text3, uncheckedThumbColor = tones.text3),
    )
}

@Composable
fun Lead(@DrawableRes glyph: Int): @Composable () -> Unit = { Glyph(glyph, tones.text2) }

@Composable
fun Next() = Glyph(R.drawable.g_next, tones.text3, 14.dp)

@Composable
fun GroupTitle(text: String, top: Dp = 18.dp) = T(text, 14.sp, Modifier.padding(start = 16.dp, top = top, bottom = 8.dp).semantics { heading() }, tones.accent, 600)

@Composable
fun GroupNote(text: String) = T(text, 13.sp, Modifier.padding(start = 16.dp, top = 8.dp, end = 16.dp), tones.text2, line = 1.45f)

@Composable
fun Hero(first: String, second: String?, detail: String, modifier: Modifier = Modifier, aside: Dp = 0.dp) = Column(modifier.padding(start = 4.dp, end = 4.dp, bottom = 18.dp)) {
    Column(Modifier.semantics(mergeDescendants = true) { heading() }) {
        T(first, 32.sp, Modifier.padding(end = aside), weight = 500, line = 1.22f)
        if (second != null) T(second, 32.sp, weight = 500, line = 1.22f)
    }
    T(detail, 16.sp, Modifier.padding(top = 8.dp), tones.text2)
}

@Composable
fun PageTitle(text: String) = T(text, 32.sp, Modifier.padding(start = 4.dp, top = 12.dp, bottom = 14.dp).semantics { heading() }, weight = 500)

@Composable
fun Act(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, main: Boolean = true, wide: Boolean = false, enabled: Boolean = true, @DrawableRes glyph: Int? = null) {
    val t = tones
    val color = if (!enabled) t.text3 else if (main) t.onAccent else t.onTonal
    Row(
        modifier.then(if (wide) Modifier.fillMaxWidth() else Modifier).clip(CircleShape).background(if (!enabled) t.control else if (main) t.accent else t.tonal)
            .clickable(enabled, role = Role.Button, onClick = onClick).heightIn(min = if (wide) 52.dp else 40.dp).padding(horizontal = 18.dp),
        Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
    ) {
        if (glyph != null) Glyph(glyph, color, 17.dp)
        T(text, if (wide) 16.sp else 14.sp, color = color, weight = 600, maxLines = 1)
    }
}

@Composable
fun TextAct(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, size: TextUnit = 16.sp, color: Color = tones.accent) =
    Box(modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 18.dp), Alignment.Center) { T(text, size, color = color, weight = 600, align = TextAlign.Center) }

@Composable
fun NoticeCard(notice: Notice, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) =
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(Round)).background(tones.notice).padding(16.dp)) {
        Glyph(R.drawable.g_warn, tones.caution, 20.dp)
        Column(Modifier.padding(start = 13.dp)) {
            T(notice.title, 16.sp, weight = 600, line = 1.25f)
            T(notice.body, 14.sp, Modifier.padding(top = 4.dp), tones.text2, line = 1.45f)
            action?.invoke()
        }
    }

/** 金额遮住了，读屏时说“遮住了”，不念四个圆点。 */
@Composable
fun Modifier.covered(on: Boolean): Modifier = if (!on) this else say(A.VEIL_SAID).let { name -> clearAndSetSemantics { contentDescription = name } }

/** 遮住余额时，点一下看一眼，再点一下遮住。 */
@Composable
fun Eye(open: Boolean, onClick: () -> Unit) = Box(Modifier.size(48.dp).clickNamed(say(if (open) A.VEIL_HIDE else A.VEIL_SHOW), onClick), Alignment.Center) { Glyph(if (open) R.drawable.g_veil else R.drawable.g_eye, tones.text2, 20.dp) }

/** 圆缺自己的图标：一个缺了一角的圆环。 */
@Composable
fun Logo(size: Dp, dark: Boolean = true) = Box(Modifier.size(size).clip(RoundedCornerShape(size * .24f)).background(if (dark) Color(0xFF16181B) else Color.White), Alignment.Center) {
    val name = say(W.APP_NAME)
    Canvas(Modifier.size(size * .56f).semantics { contentDescription = name }) {
        val w = this.size.width * .17f
        val color = if (dark) Color.White else Color(0xFF16181B)
        val at = Offset(w / 2, w / 2)
        val box = Size(this.size.width - w, this.size.height - w)
        drawArc(color.copy(alpha = .28f), 0f, 360f, false, at, box, style = Stroke(w * .5f))
        drawArc(color, -90f, 255f, false, at, box, style = Stroke(w, cap = StrokeCap.Round))
    }
}

fun Modifier.clipCircle(color: Color): Modifier = clip(CircleShape).background(color)

/** 三选一的那排按钮，选中的是胶囊形。 */
@Composable
fun Segments(names: List<String>, on: Int, modifier: Modifier = Modifier, onPick: (Int) -> Unit) = Row(modifier.fillMaxWidth().selectableGroup(), Arrangement.spacedBy(2.dp)) {
    val t = tones
    names.forEachIndexed { i, name ->
        val round by animateDpAsState(if (i == on) 20.dp else 6.dp, label = "corner")
        val a = if (i == 0) 20.dp else round
        val b = if (i == names.lastIndex) 20.dp else round
        Box(
            Modifier.weight(1f).clip(RoundedCornerShape(a, b, b, a)).background(if (i == on) t.accent else t.control)
                .selectable(i == on, role = Role.Tab) { onPick(i) }.heightIn(min = 40.dp).padding(vertical = 8.dp),
            Alignment.Center,
        ) { T(name, 14.sp, color = if (i == on) t.onAccent else t.text2, weight = 500, maxLines = 1) }
    }
}

fun Modifier.clickNamed(name: String, onClick: () -> Unit): Modifier = clip(CircleShape).clickable(onClickLabel = name, role = Role.Button, onClick = onClick).semantics { contentDescription = name }

/** 换行只在逗号、句号和空格那里换，不把“重置”拆成两行。 */
fun String.byClause(): String = buildString { this@byClause.forEachIndexed { i, c -> if (i > 0 && c != ' ' && this@byClause[i - 1] !in " ，。") append('\u2060'); append(c) } }
