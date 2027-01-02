package app.yuanque.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.yuanque.R
import app.yuanque.view.AccountView
import app.yuanque.view.Mood
import app.yuanque.words.A
import app.yuanque.words.LocalWording
import app.yuanque.words.say
import kotlinx.coroutines.launch

/**
 * 排账户的先后。按住把手，或者长按整行，拖到想要的位置，松手就存。
 * 读屏的人不用拖，每一行有“往上移、往下移、移到最上面”。[custom] 是已经自己排过。
 */
@Composable
fun OrderPage(accounts: List<AccountView>, custom: Boolean, insets: PaddingValues, onOrder: (List<String>) -> Unit) {
    val saved = accounts.map { it.id }
    // 拖的时候先后只记在这里，松手才存
    var ids by remember { mutableStateOf(saved) }
    val list = rememberLazyListState()
    val drag = remember { Drag(list) { a, b -> ids = ids.moved(a, ids.indexOf(b)) } }
    LaunchedEffect(saved) { if (drag.id == null) ids = saved }
    val by = accounts.associateBy { it.id }
    val feel = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val way = LocalLayoutDirection.current
    val words = LocalWording.current
    // 手势只在第一次挂上，里面要用的一直拿最新的
    val kept by rememberUpdatedState(saved)
    val save by rememberUpdatedState(onOrder)
    fun put(next: List<String>) { ids = next; save(next) }
    fun begin(id: String) { drag.begin(id); feel.performHapticFeedback(HapticFeedbackType.LongPress) }
    fun move(dy: Float) { drag.by(dy).let { over -> if (over != 0f) scope.launch { list.scrollBy(over) } } }
    fun end() { drag.end(); if (ids != kept) save(ids) }

    Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
        LazyColumn(
            Modifier.fillMaxSize().widthIn(max = 640.dp), list,
            PaddingValues(insets.calculateStartPadding(way) + 14.dp, insets.calculateTopPadding(), insets.calculateEndPadding(way) + 14.dp, insets.calculateBottomPadding() + 24.dp),
        ) {
            item(HEAD) { T(say(A.ORDER_NOTE), 15.sp, Modifier.padding(start = 4.dp, end = 4.dp, bottom = 16.dp), tones.text2, line = 1.5f) }
            itemsIndexed(ids, { _, id -> id }) { i, id ->
                val a = by[id] ?: return@itemsIndexed
                val held = drag.id == id
                val top = if (held || i == 0) 24.dp else 5.dp
                val bottom = if (held || i == ids.lastIndex) 24.dp else 5.dp
                val shape = RoundedCornerShape(top, top, bottom, bottom)
                Box(
                    (if (held) Modifier.zIndex(1f).graphicsLayer { translationY = drag.offset }.shadow(6.dp, shape) else Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null))
                        .padding(bottom = if (held) 0.dp else 2.dp).fillMaxWidth().clip(shape).background(tones.card)
                        .pointerInput(id) { detectDragGesturesAfterLongPress({ begin(id) }, ::end, ::end) { change, by -> change.consume(); move(by.y) } }
                        .semantics {
                            customActions = listOfNotNull(
                                if (i > 1) CustomAccessibilityAction(words[A.ORDER_TOP]) { put(ids.moved(id, 0)); true } else null,
                                if (i > 0) CustomAccessibilityAction(words[A.ORDER_UP]) { put(ids.moved(id, i - 1)); true } else null,
                                if (i < ids.lastIndex) CustomAccessibilityAction(words[A.ORDER_DOWN]) { put(ids.moved(id, i + 1)); true } else null,
                            )
                        },
                ) {
                    Entry(a.title, a.note, a.faded, lead = { Gauge(a.main?.left, a.main?.mood ?: Mood.OK, a.glyph, faded = a.faded) }) {
                        val name = say(A.ORDER_MOVE, "name" to a.title)
                        Box(Modifier.size(48.dp).semantics { contentDescription = name }.pointerInput(id) { detectDragGestures({ begin(id) }, ::end, ::end) { change, by -> change.consume(); move(by.y) } }, Alignment.Center) { Glyph(R.drawable.g_grip, tones.text3, 20.dp) }
                    }
                }
            }
            if (custom) item(FOOT) { Box(Modifier.fillMaxWidth().padding(top = 10.dp), Alignment.Center) { TextAct(say(A.ORDER_RESET), { onOrder(emptyList()) }, size = 15.sp) } }
        }
    }
}

private const val HEAD = "\u0000head"
private const val FOOT = "\u0000foot"

internal fun List<String>.moved(id: String, to: Int): List<String> = if (to < 0 || id !in this) this else (this - id).toMutableList().apply { add(to.coerceAtMost(size), id) }

/** 正在拖的那一行：按下时在哪，手指走了多远。中线碰到谁，就和谁换位置。 */
private class Drag(private val list: LazyListState, private val onSwap: (String, String) -> Unit) {
    var id by mutableStateOf<String?>(null)
        private set
    private var start = 0
    private var moved by mutableFloatStateOf(0f)
    private val me get() = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }

    /** 换了位置以后，手底下那一行还留在手指底下。 */
    val offset: Float get() = me?.let { start + moved - it.offset } ?: 0f

    fun begin(key: String) {
        val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: return
        id = key
        start = item.offset
        moved = 0f
    }

    /** 返回要往哪边滚多少：拖到了屏幕边上。 */
    fun by(dy: Float): Float {
        moved += dy
        val item = me ?: return 0f
        val top = start + moved
        val middle = (top + item.size / 2).toInt()
        val other = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key != item.key && it.key != HEAD && it.key != FOOT && middle in it.offset..it.offset + it.size }
        if (other != null) {
            // 换的是最上面那一行时，列表会想跟着它走，按住不让动
            if (other.index == list.firstVisibleItemIndex || item.index == list.firstVisibleItemIndex) list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
            onSwap(item.key as String, other.key as String)
        }
        val over = if (dy < 0) minOf(0f, top - list.layoutInfo.viewportStartOffset) else maxOf(0f, top + item.size - list.layoutInfo.viewportEndOffset)
        return over.coerceIn(-60f, 60f)
    }

    fun end() { id = null; moved = 0f }
}
