package app.yuanque.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.yuanque.R
import app.yuanque.view.AccountView
import app.yuanque.view.Board
import app.yuanque.view.Lane
import app.yuanque.view.Mark
import app.yuanque.view.Mood
import app.yuanque.view.Notice
import app.yuanque.view.QuotaView
import app.yuanque.view.Stretch
import app.yuanque.words.A
import app.yuanque.words.LocalWording
import app.yuanque.words.say
import app.yuliang.words.Language
import app.yuliang.words.W

/** 首页的两种卡片排法，选定一种以后另一种删掉。0 是现在的列表。 */
val LocalFront = staticCompositionLocalOf { 1 }

/** 首页卡片的圆角和间距，照桌面小组件来。 */
private val Big = 26.dp
private val Gap = 10.dp

/** 一张能点的卡片。 */
@Composable
private fun Plate(color: Color, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, label: String? = null, pad: Dp = 16.dp, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.clip(RoundedCornerShape(Big)).background(color).then(if (onClick == null) Modifier else Modifier.clickable(onClickLabel = label, role = Role.Button, onClick = onClick)).padding(pad), content = content)

private fun AccountView.mood(): Mood = if (dead) Mood.OUT else if (faded) Mood.OK else if (money != null) moneyMood else main?.mood ?: Mood.OK

@Composable
private fun AccountView.ground(): Color = when (mood()) { Mood.OK -> tones.card; Mood.LOW -> tones.notice; Mood.OUT -> tones.alarm }

/** 圆底的小按钮：刷新、排序、桌边画面。 */
@Composable
private fun Dot(glyph: Int, name: String, onClick: () -> Unit) = Box(Modifier.size(44.dp).clickNamed(name, onClick), Alignment.Center) { Glyph(glyph, tones.text2, 21.dp) }

/** 一排几张卡片，同一排的一样高。[span] 是占几格。 */
private class Cell(val span: Int = 1, val body: @Composable (Modifier) -> Unit)

@Composable
private fun Grid(cells: List<Cell>, columns: Int) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(Gap)) {
    val rows = mutableListOf<MutableList<Cell>>()
    var used = columns
    cells.forEach { c ->
        val n = minOf(c.span, columns)
        if (used + n > columns) { rows += mutableListOf<Cell>(); used = 0 }
        rows.last() += c; used += n
    }
    rows.forEach { row ->
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(Gap)) {
            row.forEach { c -> val n = minOf(c.span, columns); c.body(Modifier.weight(n.toFloat() + (n - 1) * .04f).fillMaxHeight()) }
            val left = columns - row.sumOf { minOf(it.span, columns) }
            if (left > 0) Spacer(Modifier.weight(left.toFloat() + (left - 1) * .04f))
        }
    }
}

// ---- 方案一：小卡片网格 ----

@Composable
fun GridFront(board: Board, onAccount: (String) -> Unit, onAdd: () -> Unit, onRefresh: () -> Unit, onOrder: () -> Unit, onDesk: () -> Unit) {
    val numbered = board.accounts.any { it.main != null || it.money != null }
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            T(say(W.PAGE_OVERVIEW), 28.sp, Modifier.semantics { heading() }, weight = 600, line = 1.2f)
            if (board.read.isNotEmpty() && !board.sample) T(board.read, 13.sp, color = tones.text2)
        }
        if (!board.sample) Dot(R.drawable.g_refresh, say(W.BUTTON_REFRESH), onRefresh)
        if (board.accounts.size > 1 && !board.sample) Dot(R.drawable.g_sort, say(A.ORDER), onOrder)
        if (numbered) Dot(R.drawable.g_desk, say(A.DESK_OPEN), onDesk)
    }
    val big = LocalDensity.current.fontScale
    BoxWithConstraints {
        val columns = if (maxWidth < 500.dp) (if (big > 1.35f) 1 else 2) else (maxWidth / (176.dp * big)).toInt().coerceIn(2, 5)
        val star = board.head.account?.let(board::account)?.takeIf { it in board.accounts && (it.mood() != Mood.OK && !it.faded || board.accounts.size == 1) }
        val rest = board.accounts.filter { it !== star }
        val cells = buildList {
            // 宽屏上最急的那张旁边还能放别的，提示就放到它上面去
            val word = board.notice?.let { n -> Cell(columns) { m -> Word(n, m) } }
            if (word != null && columns > 2) add(word)
            add(Cell(2) { m -> Star(board, star, m, if (star == null) null else ({ onAccount(star.id) })) })
            if (word != null && columns <= 2) add(word)
            val tiles = rest.map { a -> Cell { m -> Tile(a, m) { onAccount(a.id) } } } +
                // 只有一家时，把它的另外几个额度也摆出来
                if (board.accounts.size > 1 || star == null) emptyList() else star.quotas.drop(1).map { q -> Cell { m -> Small(q, m) { onAccount(star.id) } } }
            addAll(tiles)
            // 最后一排空着半格，正好放“添加”；排满了就单独占一排矮的
            val whole = columns == 1 || (if (columns == 2) tiles.size else tiles.size + 2) % columns == 0
            add(Cell(if (whole) columns else 1) { m -> Plus(m, whole, onAdd) })
        }
        Grid(cells, columns)
    }
}

/** 最上面那张大的：最急的那件事，连着它接下来 6 小时。 */
@Composable
private fun Star(board: Board, a: AccountView?, modifier: Modifier, onClick: (() -> Unit)?) {
    val h = board.head
    Plate(if (a == null || a.mood() == Mood.OK) tones.calm else a.ground(), modifier, onClick, a?.let { say(A.OPEN_ACCOUNT, "name" to it.title) }, 20.dp) {
        if (a != null) {
            Row(Modifier.padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    T(a.title, 17.sp, weight = 600, line = 1.3f, maxLines = 2)
                    T(if (a.money != null) "${a.note} ${a.money}" else a.quotas.joinToString(if (LocalWording.current.language == Language.ZH) "，" else ", ") { "${it.title} ${it.percent}" }, 14.sp, color = tones.text2)
                }
                Gauge(a.main?.left, a.mood(), a.glyph, 58.dp, 5.dp)
            }
            T(h.second ?: h.first, 30.sp, Modifier.semantics { heading() }, weight = 600, line = 1.2f)
        } else {
            T(h.first, 30.sp, Modifier.semantics { heading() }, weight = 600, line = 1.2f)
            if (h.second != null) T(h.second, 30.sp, weight = 600, line = 1.2f)
        }
        T(h.detail, 15.sp, Modifier.padding(top = 6.dp), tones.text2, line = 1.45f)
        val lane = a?.let { board.lanes.firstOrNull { l -> l.id == it.id } }
        if (lane != null) Strip(lane, board.ticks, Modifier.padding(top = 16.dp))
        else if (a != null && a.spark.isNotEmpty()) Spark(a.spark, a.mood().color(), Modifier.padding(top = 14.dp).fillMaxWidth().height(48.dp))
    }
}

/** 要说一声的事：哪家的 Key 不能用了、电脑没动静了。底色和别的卡片一样，不和最急的那张抢。 */
@Composable
private fun Word(n: Notice, modifier: Modifier = Modifier) = Row(modifier.fillMaxWidth().clip(RoundedCornerShape(Big)).background(tones.card).padding(16.dp)) {
    Glyph(R.drawable.g_warn, tones.caution, 20.dp)
    Column(Modifier.padding(start = 12.dp)) { T(n.title, 15.sp, weight = 600, line = 1.3f); if (n.body.isNotEmpty()) T(n.body, 13.sp, Modifier.padding(top = 3.dp), tones.text2, line = 1.45f) }
}

/** 一条时间线：现在到 6 小时以后，能用的是实的，用完到重置是虚的。 */
@Composable
private fun Strip(lane: Lane, ticks: List<Mark>, modifier: Modifier = Modifier) {
    val t = tones
    Column(modifier.clearAndSetSemantics { contentDescription = lane.spoken }) {
        Canvas(Modifier.fillMaxWidth().height(10.dp)) {
            val d = 1.dp.toPx(); val y = size.height / 2; val w = size.width; val thick = 8 * d
            lane.stretches.forEach { s ->
                val a = w * s.from; val b = w * s.to
                if (s.kind == Stretch.Kind.GONE) { if (b - a > 6 * d) drawLine(t.text3, Offset(a + 4 * d, y), Offset(b - 2 * d, y), 1.5f * d, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3 * d, 4 * d))) }
                else {
                    val from = a + thick / 2
                    drawLine(if (s.kind == Stretch.Kind.TIGHT) t.caution else t.accent, Offset(from, y), Offset(maxOf(from + .1f, b - thick / 2), y), thick, StrokeCap.Round)
                }
            }
        }
        Marks(ticks, 12.sp, t.text2, Modifier.padding(top = 5.dp), first = say(A.NOW), edge = t.text2)
    }
}

@Composable
private fun Tile(a: AccountView, modifier: Modifier, onClick: () -> Unit) {
    val q = a.main
    val dim = a.faded || a.dead
    val ink = if (dim) tones.text2 else tones.text
    Plate(a.ground(), modifier, onClick, say(A.OPEN_ACCOUNT, "name" to a.title)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (a.money != null) Badge(a.glyph, a.mood(), dim) else Gauge(q?.left, a.mood(), a.glyph, 50.dp, 4.5.dp, dim)
            if (a.spark.isNotEmpty() && !dim) Spark(a.spark, a.mood().color(), Modifier.padding(start = 14.dp).weight(1f).height(38.dp))
            else Column(Modifier.padding(start = 8.dp).weight(1f), horizontalAlignment = Alignment.End) {
                T(if (a.money != null) a.note.takeIf { !dim }.orEmpty() else q?.title.orEmpty(), 13.sp, color = tones.text2, align = TextAlign.End, line = 1.3f, maxLines = 2)
                val day = a.today?.takeIf { !dim && a.mood() != Mood.OUT }
                if (day?.brief != null) T(day.brief, 13.sp, color = if (day.mood == Mood.OK) tones.text2 else day.mood.color(), align = TextAlign.End, line = 1.3f, maxLines = 2)
            }
        }
        Spacer(Modifier.height(12.dp).weight(1f, true))
        val number = a.money ?: q?.percent
        if (number != null) T(number, if (number.length > 7) 26.sp else 32.sp, Modifier.covered(a.veiled), ink, 600, line = 1.2f, maxLines = 1)
        T(a.title, 15.sp, color = ink, weight = 500, line = 1.35f, maxLines = 2)
        val (foot, color) = a.foot()
        if (foot.isNotEmpty()) T(foot, 13.sp, Modifier.padding(top = 1.dp), color, line = 1.35f, maxLines = 2)
    }
}

/** 卡片最下面那行：几点用完、几点重置；读不到的写原因或者上次是几点读的。 */
@Composable
private fun AccountView.foot(): Pair<String, Color> {
    val m = mood()
    return when {
        why != null -> why to (if (dead) tones.critical else tones.text2)
        faded -> note to tones.text2
        money != null -> (moneyFate?.let { it } ?: note) to if (m == Mood.OK) tones.text2 else m.color()
        main != null -> main!!.fate to if (m == Mood.OK) tones.text2 else m.color()
        else -> note to tones.text2
    }
}

/** 只有一家时，它的另外几个额度也各占一张。 */
@Composable
private fun Small(q: QuotaView, modifier: Modifier, onClick: () -> Unit) = Plate(tones.card, modifier, onClick) {
    Ring(q.left, q.mood.color(), 50.dp, 4.5.dp)
    Spacer(Modifier.height(12.dp).weight(1f, true))
    T(q.percent, 32.sp, weight = 600, line = 1.2f, maxLines = 1)
    T(q.title, 15.sp, weight = 500, line = 1.35f)
    T(q.fate, 13.sp, Modifier.padding(top = 1.dp), if (q.mood == Mood.OK) tones.text2 else q.mood.color(), line = 1.35f)
}

@Composable
private fun Badge(glyph: Int, mood: Mood, dim: Boolean, size: Dp = 50.dp) = Box(Modifier.size(size).clip(CircleShape).background(if (dim || mood != Mood.OK) tones.track else tones.tonal), Alignment.Center) {
    Glyph(glyph, if (dim) tones.text3 else if (mood == Mood.OK) tones.onTonal else tones.text, size * .42f)
}

@Composable
private fun Plus(modifier: Modifier, whole: Boolean, onAdd: () -> Unit) {
    val line = tones.text3.copy(alpha = .55f)
    val edge = Modifier.fillMaxWidth().clip(RoundedCornerShape(Big)).clickable(role = Role.Button, onClick = onAdd)
    Box(modifier.then(edge), Alignment.Center) {
        Canvas(Modifier.matchParentSize()) { val d = 1.dp.toPx(); drawRoundRect(line, Offset(d, d), Size(size.width - 2 * d, size.height - 2 * d), CornerRadius(Big.toPx() - d), style = Stroke(1.3f * d, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5 * d, 5 * d)))) }
        if (whole) Row(Modifier.heightIn(min = 60.dp).padding(16.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Glyph(R.drawable.g_plus, tones.accent, 20.dp); T(say(W.PAGE_ADD_ACCOUNT), 15.sp, color = tones.accent, weight = 600) }
        else Column(Modifier.heightIn(min = 140.dp).padding(16.dp), Arrangement.spacedBy(8.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) { Glyph(R.drawable.g_plus, tones.accent, 26.dp); T(say(W.PAGE_ADD_ACCOUNT), 15.sp, color = tones.accent, weight = 600, align = TextAlign.Center) }
    }
}

/** 余额这几天怎么降下来的，一条小曲线，不写数字。 */
@Composable
private fun Spark(points: List<Pair<Float, Float>>, color: Color, modifier: Modifier) = Canvas(modifier) {
    val d = 1.dp.toPx(); val w = size.width - 6 * d; val h = size.height - 6 * d
    fun at(p: Pair<Float, Float>) = Offset(w * p.first, 3 * d + h * (100 - p.second) / 100f)
    val line = Path().apply { points.forEachIndexed { i, p -> at(p).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } } }
    val fill = Path().apply { addPath(line); lineTo(at(points.last()).x, size.height); lineTo(at(points.first()).x, size.height); close() }
    drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = .22f), color.copy(alpha = 0f))))
    drawPath(line, color, style = Stroke(2 * d, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawCircle(color, 3 * d, at(points.last()))
}

// ---- 方案二：一家一张大卡片 ----

@Composable
fun StackFront(board: Board, onAccount: (String) -> Unit, onAdd: () -> Unit, onRefresh: () -> Unit, onOrder: () -> Unit, onDesk: () -> Unit) {
    Box(Modifier.fillMaxWidth()) {
        Hero(board.head.first, board.head.second, board.head.detail, aside = 48.dp)
        if (board.accounts.any { it.main != null || it.money != null }) Box(Modifier.align(Alignment.TopEnd)) { Dot(R.drawable.g_desk, say(A.DESK_OPEN), onDesk) }
    }
    if (board.read.isNotEmpty() && !board.sample) Row(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        T(board.read, 13.sp, Modifier.weight(1f), tones.text2)
        Dot(R.drawable.g_refresh, say(W.BUTTON_REFRESH), onRefresh)
        if (board.accounts.size > 1) Dot(R.drawable.g_sort, say(A.ORDER), onOrder)
    }
    if (board.notice != null) { Word(board.notice); Spacer(Modifier.height(Gap)) }
    BoxWithConstraints {
        val columns = (maxWidth / (340.dp * LocalDensity.current.fontScale.coerceAtLeast(1f))).toInt().coerceIn(1, 3)
        // 卡片有高有矮，一列一列往下排
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(Gap)) {
            repeat(columns) { c ->
                Column(Modifier.weight(1f), Arrangement.spacedBy(Gap)) {
                    board.accounts.filterIndexed { i, _ -> i % columns == c }.forEach { a -> Slab(a) { onAccount(a.id) } }
                    if (board.accounts.size % columns == c) Plus(Modifier.fillMaxWidth(), true, onAdd)
                }
            }
        }
    }
}

@Composable
private fun Slab(a: AccountView, onClick: () -> Unit) {
    val q = a.main
    val dim = a.faded || a.dead
    val ink = if (dim) tones.text2 else tones.text
    val m = a.mood()
    Plate(if (a.dead) tones.alarm else tones.card, Modifier.fillMaxWidth(), onClick, say(A.OPEN_ACCOUNT, "name" to a.title), 18.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Badge(a.glyph, Mood.OK, dim, 38.dp)
            T(a.title, 17.sp, Modifier.padding(start = 12.dp).weight(1f), ink, 600, line = 1.3f, maxLines = 2)
            if (a.plan != null) T(a.plan, 13.sp, Modifier.padding(start = 8.dp).clip(CircleShape).background(tones.control).padding(horizontal = 10.dp, vertical = 3.dp), tones.text2, 500, maxLines = 1)
        }
        val (foot, color) = a.foot()
        val number = a.money ?: q?.percent
        if (number != null) Sides(Modifier.padding(top = 12.dp), left = {
            Row { T(number, 38.sp, Modifier.covered(a.veiled).alignByBaseline(), ink, 600, line = 1.15f, maxLines = 1); T(q?.title ?: a.note.takeIf { !dim } ?: "", 14.sp, Modifier.padding(start = 8.dp).alignByBaseline(), tones.text2) }
        }) { if (foot != a.note || dim) T(foot, 14.sp, color = color, weight = if (m == Mood.OK) 400 else 600) }
        else T(foot, 14.sp, Modifier.padding(top = 12.dp), color)
        if (q != null) Thick(q.left ?: 0, if (dim) tones.text3 else m.color(), Modifier.padding(top = 8.dp))
        else if (a.spark.isNotEmpty() && !dim) Spark(a.spark, m.color(), Modifier.padding(top = 10.dp).fillMaxWidth().height(44.dp))
        a.quotas.drop(1).forEach { w -> Line(w, dim) }
        if (a.today?.brief != null && !dim) Sides(Modifier.padding(top = 14.dp), left = { T(a.today.title, 14.sp, color = tones.text2) }) { T(a.today.value, 14.sp, color = if (a.today.mood == Mood.OK) tones.text else a.today.mood.color(), weight = 600) }
    }
}

/** 大卡片里的另一个额度：名字、还剩多少、几点重置，下面一条细一点的。 */
@Composable
private fun Line(w: QuotaView, dim: Boolean) = Column(Modifier.padding(top = 16.dp)) {
    Sides(left = { Row { T(w.title, 14.sp, Modifier.alignByBaseline(), tones.text2); T(w.percent, 14.sp, Modifier.padding(start = 8.dp).alignByBaseline(), if (dim) tones.text2 else tones.text, 600) } }) { T(w.fate, 13.sp, color = if (w.mood == Mood.OK || dim) tones.text2 else w.mood.color()) }
    Thick(w.left ?: 0, if (dim) tones.text3 else w.mood.color(), Modifier.padding(top = 7.dp), 6.dp)
}

/** 粗的额度条：剩多少画多少，没剩的是浅色的底。 */
@Composable
private fun Thick(left: Int, color: Color, modifier: Modifier = Modifier, high: Dp = 12.dp) {
    val track = tones.track
    val share by animateFloatAsState(left / 100f, spring(dampingRatio = .9f, stiffness = 90f), label = "bar")
    Canvas(modifier.fillMaxWidth().height(high)) {
        val r = CornerRadius(size.height / 2); val gap = size.height * .4f
        val on = if (left <= 0) 0f else maxOf(size.height, size.width * share)
        val from = if (on == 0f) 0f else on + gap
        if (size.width - from > size.height * .5f) drawRoundRect(track, Offset(from, 0f), Size(size.width - from, size.height), r)
        if (on > 0) drawRoundRect(color, Offset.Zero, Size(on, size.height), r)
    }
}
