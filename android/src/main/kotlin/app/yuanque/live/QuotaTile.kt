package app.yuanque.live

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.yuanque.App
import app.yuanque.MainActivity
import app.yuanque.R
import app.yuanque.words.A
import app.yuanque.words.wordingOf
import app.yuanque.view.Mood
import app.yuliang.words.W
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.time.Clock

/** 下拉就能看到还能用多久，点一下打开圆缺。 */
class QuotaTile : TileService() {
    private var scope: CoroutineScope? = null

    override fun onStartListening() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main).also { it.launch { show() } }
    }

    override fun onStopListening() { scope?.cancel(); scope = null }

    private suspend fun show() {
        val app = App.of(this)
        val s = app.hub.ready()
        val say = wordingOf(this)
        val board = app.maker().board(s, Clock.System.now())
        val about = board.accounts.firstOrNull { it.id == board.head.account }?.main
        // 示例的数字不放到面板上
        val empty = s.fresh || s.sample
        qsTile?.run {
            label = say[W.APP_NAME]
            state = if (empty) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
            // 地方只够写几个字：有时间写时间，没有就写剩多少
            val line = if (empty) say[A.TILE_NONE] else board.head.second ?: about?.left?.takeIf { about.mood != Mood.OUT }?.let(say::left) ?: board.head.brief
            if (Build.VERSION.SDK_INT >= 29) subtitle = line else label = line
            contentDescription = if (empty) "${say[W.APP_NAME]}, $line" else "${say[W.APP_NAME]}, ${board.head.first} ${board.head.second.orEmpty()}"
            icon = about?.left?.takeIf { !empty }?.let { Icon.createWithBitmap(ring(it)) } ?: Icon.createWithResource(this@QuotaTile, R.drawable.notification)
            updateTile()
        }
    }

    /** 圆环剩多少画多少，颜色由系统去染。 */
    private fun ring(left: Int): Bitmap {
        val size = 96
        return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { bitmap ->
            val canvas = Canvas(bitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; color = Color.argb(110, 255, 255, 255); strokeWidth = size * .07f }
            val edge = size * .14f
            canvas.drawArc(edge, edge, size - edge, size - edge, 0f, 360f, false, paint)
            paint.color = Color.WHITE
            paint.strokeWidth = size * .13f
            if (left > 0) canvas.drawArc(edge, edge, size - edge, size - edge, -90f, 3.6f * left, false, paint)
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        val intent = MainActivity.intent(this)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        else @Suppress("DEPRECATION") startActivityAndCollapse(intent)
    }

    companion object {
        /** 面板开着的时候数字变了，请系统再来问一次。 */
        fun refresh(context: Context) { runCatching { requestListeningState(context, ComponentName(context, QuotaTile::class.java)) } }
    }
}
