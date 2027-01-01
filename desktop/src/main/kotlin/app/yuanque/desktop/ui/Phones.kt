package app.yuanque.desktop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.yuanque.desktop.D
import app.yuanque.desktop.host.AppState
import app.yuanque.desktop.host.Invite
import app.yuanque.desktop.host.Lan
import app.yuanque.desktop.host.Offline
import app.yuliang.words.W
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** 同步到手机。有自己的后端时手机去连后端，没有开关；没有后端就连这台电脑，要先打开。 */
@Composable
internal fun PhonesSheet(ui: Ui, state: AppState, now: Instant) = Box(ui, words[W.SYNC_PHONE], 560) {
    val w = words
    val scope = rememberCoroutineScope()
    val on = state.config.phones
    var failed by remember { mutableStateOf(false) }
    if (state.config.server.isNotEmpty()) {
        T(w[D.PHONE_OWN], 13.sp, look.text2)
        return@Box Scan(ui, state)
    }
    Group(listOf {
        Line(Glyph.PHONE, w[W.SYNC_PHONE], w[if (failed) D.PHONE_FAILED else if (on) W.SYNC_PHONE_ON else W.SYNC_PHONE_NOTE]) { Toggle(on, w[W.SYNC_PHONE]) { to -> scope.launch { failed = !ui.engine.servePhones(to) } } }
    })
    if (state.serving.port != null) Scan(ui, state)
    if (!on) return@Box
    Head(w[W.SYNC_PHONES])
    val phones = state.serving.phones
    if (phones.isEmpty()) T(w[W.SYNC_PHONES_NONE], 13.sp, look.text2)
    else Group(phones.map { phone ->
        {
            Line(Glyph.PHONE, phone.name, phone.seenAt?.let { w[W.SYNC_PHONES_LAST, "past" to w.past(it, now)] }) { Push(w[W.BUTTON_DISCONNECT], says = "${w[W.BUTTON_DISCONNECT]} ${phone.name}") { ui.sheet = Sheet.Unpair(phone) } }
        }
    })
    val port = state.serving.port ?: return@Box
    Head(w[D.PHONE_STUCK])
    T(w[D.PHONE_STUCK_DETAIL], 13.sp, look.text2)
    val command by produceState<String?>(null, port) { value = withContext(Dispatchers.IO) { Lan.openPort(port) } }
    command?.let { run ->
        var copied by remember { mutableStateOf(false) }
        T(w[D.PHONE_STUCK_WALL], 13.sp, look.text2, m = Modifier.padding(top = 10.dp, bottom = 6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            SelectionContainer(Modifier.weight(1f)) { T(run, 13.sp, m = Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(look.control).padding(12.dp, 9.dp)) }
            Spacer(Modifier.width(10.dp))
            Push(w[if (copied) W.BUTTON_COPIED else W.BUTTON_COPY_COMMAND]) { ui.desk.copy(run); copied = true }
        }
    }
}

/** 二维码和手填的两样。码过期了、被用掉了、换了网络，都自己换新的。 */
@Composable
private fun Scan(ui: Ui, state: AppState) {
    val w = words
    val own = state.config.server.isNotEmpty()
    var asked by remember { mutableStateOf(0) }
    var invite by remember { mutableStateOf<Invite?>(null) }
    var problem by remember { mutableStateOf<Offline?>(null) }
    LaunchedEffect(asked, own, state.serving.port, state.serving.phones.size) {
        while (true) {
            val (got, why) = ui.engine.invite()
            invite = got; problem = why
            while (got != null && Clock.System.now() < got.code.expiresAt) {
                delay(3.seconds)
                if (!own) withContext(Dispatchers.IO) { ui.engine.nearby() }.let { if (it != invite?.at) invite = invite?.copy(at = it) }
            }
            if (got == null) delay(30.seconds)
        }
    }
    val it = invite
    if (it == null || it.at.isEmpty()) {
        val why = problem?.let(w::say) ?: if (it != null) w[D.PHONE_NO_NETWORK] else return
        T(why, 13.sp, look.critical, m = Modifier.padding(top = 16.dp))
        return
    }
    val says: @Composable () -> Unit = {
        T(w[W.SYNC_SCAN], 15.sp, weight = 600)
        T(w[W.SYNC_CODE_NOTE], 13.sp, look.text2, m = Modifier.padding(top = 2.dp, bottom = 14.dp))
        T(w[D.PHONE_HAND], 12.sp, look.text2)
        SelectionContainer {
            Column(Modifier.padding(top = 4.dp, bottom = 14.dp)) {
                T(it.at.first(), 14.sp, m = Modifier.semantics { contentDescription = "${w[W.SYNC_ADDRESS]} ${it.at.first()}" })
                T(it.code.code.chunked(5).joinToString(" "), 14.sp, weight = 600, m = Modifier.semantics { contentDescription = "${w[W.SYNC_CODE]} ${it.code.code}" })
            }
        }
        Push(w[W.SYNC_CODE_NEW]) { asked++ }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 18.dp)) {
        if (maxWidth < 400.dp) Column { Square(it.link, 220.dp, w[W.SYNC_SCAN]); Spacer(Modifier.height(14.dp)); says() }
        else Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(22.dp), Alignment.CenterVertically) { Square(it.link, 220.dp, w[W.SYNC_SCAN]); Column(Modifier.weight(1f)) { says() } }
    }
}

/** 二维码，边长最多 [most]。深色界面里也是白底黑字，不然有的手机扫不出来。 */
@Composable
private fun Square(text: String, most: Dp, says: String) {
    val dots = remember(text) { Encoder.encode(text, ErrorCorrectionLevel.M).matrix }
    // 四周留四格白边；每格取整数个像素，不然格子之间会有细缝
    val cells = dots.width + 8
    val one = with(LocalDensity.current) { (most.toPx() / cells).toInt().coerceAtLeast(1) }
    val side = with(LocalDensity.current) { (one * cells).toDp() }
    val shape = RoundedCornerShape(12.dp)
    Canvas(Modifier.size(side).clip(shape).background(Color.White).border(1.dp, look.cardLine, shape).semantics { contentDescription = says }) {
        for (y in 0 until dots.height) for (x in 0 until dots.width) if (dots.get(x, y).toInt() == 1) drawRect(Color.Black, Offset((x + 4f) * one, (y + 4f) * one), Size(one.toFloat(), one.toFloat()))
    }
}

@Composable
internal fun Unpair(ui: Ui, s: Sheet.Unpair) {
    val w = words
    Dialog(w[W.SYNC_REMOVE_TITLE, "phone" to s.phone.name], { ui.sheet = Sheet.Phones }, 440.dp, w[D.APP_CLOSE], {
        Push(w[W.BUTTON_CANCEL]) { ui.sheet = Sheet.Phones }
        Push(w[W.BUTTON_DISCONNECT], danger = true) { ui.engine.forgetPhone(s.phone.id); ui.sheet = Sheet.Phones }
    }) { T(w[W.SYNC_REMOVE_NOTE], 14.sp) }
}
