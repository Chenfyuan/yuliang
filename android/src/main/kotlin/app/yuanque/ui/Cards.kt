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

/** 一张能点的卡片。 */
@Composable
fun Plate(color: Color, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, label: String? = null, pad: Dp = 16.dp, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.clip(RoundedCornerShape(Round)).background(color).then(if (onClick == null) Modifier else Modifier.clickable(onClickLabel = label, role = Role.Button, onClick = onClick)).padding(pad), content = content)

@Composable
private fun Mood.ground(): Color = when (this) { Mood.OK -> tones.card; Mood.LOW -> tones.notice; Mood.OUT -> tones.alarm }

@Composable
private fun AccountView.ground(): Color = mood.ground()

/** 最上面那张大卡片的底色：都好好的时候是淡蓝的，快用完、用完了才变。首页和账户页一样。 */
@Composable
fun AccountView?.star(): Color = if (this == null || mood == Mood.OK) tones.calm else ground()

/** 圆底的小按钮：刷新、排序、桌边画面。 */
@Composable
private fun Dot(glyph: Int, name: String, onClick: () -> Unit) = Box(Modifier.size(44.dp).clickNamed(name, onClick), Alignment.Center) { Glyph(glyph, tones.text2, 21.dp) }

/** 首页的卡片网格：最急的那件事占一整行，其余一家一张小的，按住就能拖着换位置。 */
@Composable
fun CardFront(board: Board, onAccount: (String) -> Unit, onAdd: () -> Unit, onRefresh: () -> Unit, onSort: () -> Unit, onDesk: () -> Unit, onOrder: (List<String>) -> Unit) {
    val numbered = board.accounts.any { it.main != null || it.money != null }
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            T(say(W.PAGE_OVERVIEW), 28.sp, Modifier.semantics { heading() }, weight = 600, line = 1.2f)
            if (board.read.isNotEmpty() && !board.sample) T(board.read, 13.sp, color = tones.text2)
        }
        if (!board.sample) Dot(R.drawable.g_refresh, say(W.BUTTON_REFRESH), onRefresh)
        if (board.accounts.size > 1 && !board.sample) Dot(R.drawable.g_sort, say(A.ORDER), onSort)
        if (numbered) Dot(R.drawable.g_desk, say(A.DESK_OPEN), onDesk)
    }
    val big = LocalDensity.current.fontScale
    BoxWithConstraints {
        val columns = if (maxWidth < 500.dp) (if (big > LARGE) 1 else 2) else (maxWidth / (184.dp * big)).toInt().coerceIn(2, 5)
        val star = board.star
        val rest = board.accounts.filter { it !== star }
        val pieces = buildList {
            // 宽屏上最急的那张旁边还能放别的，提示就放到它上面去
            val word = board.notice?.let { n -> Piece(WORD, columns) { m -> Word(n, m) } }
            if (word != null && columns > 2) add(word)
            add(Piece(STAR, 2) { m -> Star(board, star, m, if (star == null) null else ({ onAccount(star.id) })) })
            if (word != null && columns <= 2) add(word)
            val tiles = rest.map { a -> Piece(a.id, moves = true) { m -> Tile(a, m) { onAccount(a.id) } } } +
                // 只有一家时，把它的另外几个额度也摆出来
                if (board.accounts.size > 1 || star == null) emptyList() else star.quotas.drop(1).mapIndexed { i, q -> Piece("$STAR$i") { m -> Facet(q, star, m) { onAccount(star.id) } } }
            addAll(tiles)
            // 最后一排空着半格，正好放“添加”；排满了就单独占一排矮的
            val whole = columns == 1 || (if (columns == 2) tiles.size else tiles.size + 2) % columns == 0
            add(Piece(PLUS, if (whole) columns else 1) { m -> Plus(m, whole, onAdd) })
        }
        // 最急的那张不在网格里，松手后把它放回原来的先后里
        Mosaic(pieces, columns, onOrder = if (board.sample) null else ({ ids -> ids.iterator().let { next -> onOrder(board.accounts.map { if (it === star) it.id else next.next() }) } }))
    }
}

private const val STAR = "\u0000star"
private const val WORD = "\u0000word"
private const val PLUS = "\u0000plus"
/** 字放到这么大，手机上一排就只放一张。 */
internal const val LARGE = 1.35f

/** 最上面那张大的：最急的那件事，连着它接下来 6 小时。 */
@Composable
private fun Star(board: Board, a: AccountView?, modifier: Modifier, onClick: (() -> Unit)?) {
    val h = board.head
    Plate(a.star(), modifier, onClick, a?.let { say(A.OPEN_ACCOUNT, "name" to it.title) }, 20.dp) {
        if (a != null) {
            Row(Modifier.padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    T(a.title, 17.sp, weight = 600, line = 1.3f, maxLines = 2)
                    T(if (a.money != null) "${a.note} ${a.money}" else a.quotas.joinToString(if (LocalWording.current.language == Language.ZH) "，" else ", ") { "${it.title} ${it.percent}" }, 14.sp, color = tones.text2)
                }
                Gauge(a.main?.left, a.mood, a.glyph, 58.dp, 5.dp)
            }
            T(h.second ?: h.first, 30.sp, Modifier.semantics { heading() }, weight = 600, line = 1.2f)
        } else {
            T(h.first, 30.sp, Modifier.semantics { heading() }, weight = 600, line = 1.2f)
            if (h.second != null) T(h.second, 30.sp, weight = 600, line = 1.2f)
        }
        T(h.detail, 15.sp, Modifier.padding(top = 6.dp), tones.text2, line = 1.45f)
        if (a?.due != null) T(a.due, 15.sp, Modifier.padding(top = 2.dp), tones.caution, 500)
        val lane = a?.let { board.lanes.firstOrNull { l -> l.id == it.id } }
        if (lane != null) Strip(lane, board.ticks, Modifier.padding(top = 16.dp))
        else if (a != null && a.spark.isNotEmpty()) Spark(a.spark, a.mood.color(), Modifier.padding(top = 14.dp).fillMaxWidth().height(48.dp))
    }
}

/** 要说一声的事：哪家的 Key 不能用了、电脑没动静了。底色和别的卡片一样，不和最急的那张抢。 */
@Composable
private fun Word(n: Notice, modifier: Modifier = Modifier) = Row(modifier.fillMaxWidth().clip(RoundedCornerShape(Round)).background(tones.card).padding(16.dp)) {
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
            if (a.money != null) Badge(a.glyph, a.mood, dim) else Gauge(q?.left, a.mood, a.glyph, 50.dp, 4.5.dp, dim)
            if (a.spark.isNotEmpty() && !dim) Spark(a.spark, a.mood.color(), Modifier.padding(start = 14.dp).weight(1f).height(38.dp))
            else Column(Modifier.padding(start = 8.dp).weight(1f), horizontalAlignment = Alignment.End) {
                T(if (a.money != null) a.note.takeIf { !dim && it != a.foot }.orEmpty() else q?.title.orEmpty(), 13.sp, color = tones.text2, align = TextAlign.End, line = 1.3f, maxLines = 2)
                val day = a.today?.takeIf { !dim && a.mood != Mood.OUT }
                if (day?.brief != null) T(day.brief.byClause(), 13.sp, color = if (day.mood == Mood.OK) tones.text2 else day.mood.color(), align = TextAlign.End, line = 1.3f, maxLines = 2)
            }
        }
        Spacer(Modifier.height(12.dp).weight(1f, true))
        val number = a.money ?: q?.percent
        if (number != null) T(number, if (number.length > 7) 26.sp else 32.sp, Modifier.covered(a.veiled), ink, 600, line = 1.2f, maxLines = 1)
        T(a.title, 15.sp, color = ink, weight = 500, line = 1.35f, maxLines = 2)
        if (a.foot.isNotEmpty()) T(a.foot, 13.sp, Modifier.padding(top = 1.dp), if (a.mood == Mood.OK) tones.text2 else a.mood.color(), line = 1.35f, maxLines = 2)
        if (a.due != null) T(a.due, 13.sp, Modifier.padding(top = 1.dp), tones.caution, 500, line = 1.35f)
    }
}

/** 一个额度占一张：首页只有一家时，和账户页里。 */
@Composable
fun Facet(q: QuotaView, a: AccountView, modifier: Modifier, onClick: (() -> Unit)? = null) =
    Facet(q.left, if (a.faded) Mood.OK else q.mood, a, q.percent, q.title, q.fate, modifier, onClick)

@Composable
fun Facet(left: Int?, mood: Mood, a: AccountView, number: String, title: String, foot: String, modifier: Modifier, onClick: (() -> Unit)? = null) = Plate(mood.ground(), modifier, onClick, onClick?.let { say(A.OPEN_ACCOUNT, "name" to a.title) }) {
    Gauge(left, mood, a.glyph, 50.dp, 4.5.dp, a.faded)
    Spacer(Modifier.height(12.dp).weight(1f, true))
    T(number, if (number.length > 5) 26.sp else 32.sp, color = if (a.faded) tones.text2 else tones.text, weight = 600, line = 1.2f, maxLines = 1)
    T(title, 15.sp, color = if (a.faded) tones.text2 else tones.text, weight = 500, line = 1.35f)
    T(foot.byClause(), 13.sp, Modifier.padding(top = 1.dp), if (mood == Mood.OK) tones.text2 else mood.color(), line = 1.4f)
}

@Composable
fun Badge(glyph: Int, mood: Mood, dim: Boolean, size: Dp = 50.dp) = Box(Modifier.size(size).clip(CircleShape).background(if (dim || mood != Mood.OK) tones.track else tones.tonal), Alignment.Center) {
    Glyph(glyph, if (dim) tones.text3 else if (mood == Mood.OK) tones.onTonal else tones.text, size * .42f)
}

@Composable
private fun Plus(modifier: Modifier, whole: Boolean, onAdd: () -> Unit) {
    val line = tones.text3.copy(alpha = .55f)
    val edge = Modifier.fillMaxWidth().clip(RoundedCornerShape(Round)).clickable(role = Role.Button, onClick = onAdd)
    Box(modifier.then(edge), Alignment.Center) {
        Canvas(Modifier.matchParentSize()) { val d = 1.dp.toPx(); drawRoundRect(line, Offset(d, d), Size(size.width - 2 * d, size.height - 2 * d), CornerRadius(Round.toPx() - d), style = Stroke(1.3f * d, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5 * d, 5 * d)))) }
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
