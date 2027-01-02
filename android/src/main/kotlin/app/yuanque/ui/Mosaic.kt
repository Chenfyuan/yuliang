package app.yuanque.ui

import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import app.yuanque.words.A
import app.yuanque.words.LocalWording
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** 页面滚到哪了，和看得见的那一段从哪到哪。拖着卡片到了边上，要跟着滚。 */
class Roll(val scroll: ScrollState) { var top = 0f; var bottom = 0f }

val LocalRoll = staticCompositionLocalOf<Roll?> { null }

/** 卡片网格里的一张。[span] 是占几格，[moves] 是能按住拖着换位置。 */
class Piece(val id: String, val span: Int = 1, val moves: Boolean = false, val body: @Composable (Modifier) -> Unit)

/** 卡片的间距。 */
internal val Gap = 10.dp

/**
 * 卡片网格：从左到右、从上到下排，同一排的一样高。给了 [onOrder] 的，按住 [Piece.moves] 的卡片就能拖着换位置，
 * 松手时交出新的先后。读屏软件用“往上移”“往下移”。
 */
@Composable
fun Mosaic(pieces: List<Piece>, columns: Int, modifier: Modifier = Modifier, onOrder: ((List<String>) -> Unit)? = null) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val hand = remember(scope, density) { Hand(scope, density) }
    val live = pieces.filter { it.moves }.map { it.id }
    // 拖着的时候刚好来了新数据，先后等松手再说
    if (hand.held == null) hand.saved = live
    val saved = hand.saved
    var ids by remember(saved) { mutableStateOf(saved) }
    val by = pieces.associateBy { it.id }
    val turn = (ids.filter { by[it]?.moves == true } + live.filter { it !in ids }).iterator()
    val shown = pieces.map { if (it.moves) by.getValue(turn.next()) else it }

    val save by rememberUpdatedState(onOrder)
    val feel = LocalHapticFeedback.current
    val say = LocalWording.current
    fun put(next: List<String>) { hand.stirred = true; ids = next }
    hand.movable = { id -> id in ids }
    hand.onSwap = { a, b -> put(ids.moved(a, ids.indexOf(b))); feel.performHapticFeedback(HapticFeedbackType.SegmentTick) }
    hand.roll = LocalRoll.current

    fun actions(id: String): Modifier {
        if (onOrder == null || id !in ids || ids.size < 2) return Modifier
        val i = ids.indexOf(id)
        fun act(word: A, to: Int) = CustomAccessibilityAction(say[word]) { put(ids.moved(id, to)); save?.invoke(ids); true }
        return Modifier.semantics { customActions = listOfNotNull(if (i > 1) act(A.ORDER_TOP, 0) else null, if (i > 0) act(A.ORDER_UP, i - 1) else null, if (i < ids.lastIndex) act(A.ORDER_DOWN, i + 1) else null) }
    }

    // 手势挂在整个网格上，不挂在卡片上：卡片换了行，手势也不断
    val drag = if (onOrder == null || live.size < 2) Modifier else Modifier.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val long = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
            if (!hand.begin(long.position)) return@awaitEachGesture
            feel.performHapticFeedback(HapticFeedbackType.LongPress)
            try {
                while (true) {
                    // 抢在卡片前面拿走，松手时才不会又当成点了一下
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == long.id }
                    event.changes.forEach { it.consume() }
                    if (change == null || !change.pressed) break
                    hand.move(change.position)
                }
            } finally { hand.end(); if (ids != saved) save?.invoke(ids) }
        }
    }

    Layout({ shown.forEach { p -> key(p.id) { p.body(actions(p.id)) } } }, modifier.fillMaxWidth().onGloballyPositioned { hand.top = it.positionInRoot().y }.then(drag)) { items, c ->
        val gap = Gap.roundToPx()
        val cell = (c.maxWidth - gap * (columns - 1)) / columns.toFloat()
        fun span(i: Int) = minOf(shown[i].span, columns)
        fun wide(n: Int) = (cell * n + gap * (n - 1)).toInt()
        val rows = mutableListOf<MutableList<Int>>()
        var used = columns
        items.indices.forEach { i ->
            if (used + span(i) > columns) { rows += mutableListOf<Int>(); used = 0 }
            rows.last() += i; used += span(i)
        }
        val spots = arrayOfNulls<IntRect>(items.size)
        var y = 0
        rows.forEach { row ->
            val high = row.maxOf { items[it].maxIntrinsicHeight(wide(span(it))) }
            var at = 0
            row.forEach { i -> spots[i] = IntRect(IntOffset(((cell + gap) * at).toInt(), y), IntSize(wide(span(i)), high)); at += span(i) }
            y += high + gap
        }
        val placed = items.mapIndexed { i, m -> spots[i]!!.let { m.measure(Constraints.fixed(it.width, it.height)) } }
        val rehearsal = isLookingAhead
        layout(c.maxWidth, (y - gap).coerceAtLeast(0)) {
            placed.forEachIndexed { i, p ->
                val id = shown[i].id
                val spot = spots[i]!!
                if (!rehearsal) hand.settle(id, spot)
                p.placeWithLayer(spot.topLeft, if (id == hand.held || id == hand.landing) 1f else 0f) { hand.run { shape(id) } }
            }
            if (!rehearsal) hand.stirred = false
        }
    }
}

/** 正在拖的那张：按下时抓在哪，手指现在在哪，别的卡片怎么让开。位置都从网格的左上角算。 */
private class Hand(private val scope: CoroutineScope, private val density: Density) {
    var held by mutableStateOf<String?>(null)
        private set
    /** 刚松手、正在落回去的那张，还画在别的上面。 */
    var landing by mutableStateOf<String?>(null)
        private set
    var saved: List<String> = emptyList()
    var movable: (String) -> Boolean = { false }
    var onSwap: (String, String) -> Unit = { _, _ -> }
    var roll: Roll? = null
    var top = 0f
    /** 刚换了先后，下一次排版时让卡片滑过去，不跳过去。 */
    var stirred = false

    private val spots = HashMap<String, IntRect>()
    private val shifts = HashMap<String, MutableState<Offset>>()
    private val glides = HashMap<String, Job>()
    private var finger by mutableStateOf(Offset.Zero)
    private var grip = Offset.Zero
    private var swapped = Offset.Infinite
    private var rolling: Job? = null

    private fun offset(id: String): Offset = if (id == held) finger - grip - (spots[id]?.topLeft ?: IntOffset.Zero).let { Offset(it.x.toFloat(), it.y.toFloat()) } else shifts[id]?.value ?: Offset.Zero

    fun GraphicsLayerScope.shape(id: String) {
        val o = offset(id)
        translationX = o.x; translationY = o.y
        if (id == held) { scaleX = 1.03f; scaleY = 1.03f; shadowElevation = 10.dp.toPx(); shape = RoundedCornerShape(Round); clip = true }
    }

    /** 排版时告诉这里每张卡片排在哪。 */
    fun settle(id: String, spot: IntRect) {
        val old = spots.put(id, spot) ?: return
        if (stirred && old.topLeft != spot.topLeft && id != held) glide(id, offset(id) + (old.topLeft - spot.topLeft).let { Offset(it.x.toFloat(), it.y.toFloat()) })
    }

    private fun glide(id: String, from: Offset, done: () -> Unit = {}) {
        val shift = shifts.getOrPut(id) { mutableStateOf(Offset.Zero) }
        shift.value = from
        glides[id]?.cancel()
        glides[id] = scope.launch { animate(Offset.VectorConverter, from, Offset.Zero, animationSpec = spring(.85f, 500f)) { at, _ -> shift.value = at }; done() }
    }

    fun begin(at: Offset): Boolean {
        val (id, spot) = spots.entries.firstOrNull { (id, r) -> r.contains(at.round()) && movable(id) } ?: return false
        glides.remove(id)?.cancel()
        finger = at
        grip = at - Offset(spot.left.toFloat(), spot.top.toFloat())
        swapped = Offset.Infinite
        held = id
        rolling = scope.launch { while (true) { withFrameNanos { }; follow() } }
        return true
    }

    fun move(at: Offset) { finger = at; swap() }

    /** 拖着的那张，中心到了谁的地方，就排到谁的位置去。 */
    private fun swap() {
        val id = held ?: return
        val spot = spots[id] ?: return
        val middle = (finger - grip + Offset(spot.width / 2f, spot.height / 2f)).round()
        if (stirred || spot.contains(middle) || (finger - swapped).getDistance() < with(density) { 14.dp.toPx() }) return
        val other = spots.entries.firstOrNull { (other, r) -> other != id && r.contains(middle) && movable(other) } ?: return
        swapped = finger
        onSwap(id, other.key)
    }

    /** 手指停在看得见的那一段的上下边上，页面就跟着滚。 */
    private fun follow() {
        val r = roll ?: return
        val edge = with(density) { 72.dp.toPx() }
        val y = top + finger.y
        val pull = if (y < r.top + edge) (y - r.top - edge) / edge else if (y > r.bottom - edge) (y - r.bottom + edge) / edge else return
        val used = r.scroll.dispatchRawDelta(pull.coerceIn(-1f, 1f) * with(density) { 12.dp.toPx() })
        if (used != 0f) { finger += Offset(0f, used); swap() }
    }

    fun end() {
        val id = held ?: return
        rolling?.cancel()
        val from = offset(id)
        landing = id
        held = null
        glide(id, from) { if (landing == id) landing = null }
    }
}
