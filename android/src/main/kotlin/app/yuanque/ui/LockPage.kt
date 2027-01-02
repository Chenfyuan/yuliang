package app.yuanque.ui

import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.yuanque.R
import app.yuanque.words.A
import app.yuanque.words.say

/** 开了“打开要验指纹”，还没验过时看到的。一出来就请系统验一次，取消了再点按钮。这一页上没有任何账户的东西。 */
@Composable
fun LockPage(bars: WindowInsets, onOpen: () -> Unit) = Column(Modifier.fillMaxSize().background(tones.page).windowInsetsPadding(bars), Arrangement.Center, Alignment.CenterHorizontally) {
    LaunchedEffect(Unit) { onOpen() }
    Logo(72.dp, dark = !tones.dark)
    Spacer(Modifier.height(24.dp))
    T(say(A.LOCK_TITLE), 24.sp, Modifier.semantics { heading() }, weight = 500)
    Spacer(Modifier.height(24.dp))
    Act(say(A.LOCK_ACT), onOpen, glyph = R.drawable.g_lock)
}

/** 这一页上有密码，不让截屏，最近任务里也不留画面。 */
@Composable
fun Shy() {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val already = window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { if (!already) window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}
