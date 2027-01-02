package app.yuanque.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalSize
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.PreviewSizeMode
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.action.clickable
import androidx.glance.LocalContext
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.unit.ColorProvider
import app.yuanque.App
import app.yuanque.MainActivity
import app.yuanque.R
import app.yuanque.data.Settings
import app.yuanque.data.Snapshot
import app.yuanque.live.SyncWorker
import app.yuanque.view.AccountView
import app.yuanque.view.Board
import app.yuanque.view.Maker
import app.yuanque.view.Mood
import app.yuanque.view.QuotaView
import app.yuanque.view.TodayView
import app.yuanque.view.WidgetFace
import app.yuanque.words.A
import app.yuanque.words.Tongue
import app.yuanque.words.down
import app.yuanque.words.wordingOf
import app.yuliang.words.Wording
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.time.Clock
import kotlin.time.Instant

/** 小组件要的东西都在这里。[empty] 是还没连过；正在看示例也算，编的数字不放到桌面上。 */
data class Glimpse(val board: Board, val face: WidgetFace, val wall: Boolean, val empty: Boolean, val say: Wording)

fun glimpse(s: Snapshot, now: Instant, maker: Maker, say: Wording) = Glimpse(maker.board(s, now), s.settings.face, s.settings.wallpaper, s.fresh || s.sample, say)

/** 一种小组件。万一画不出来，显示的是圆缺自己的一句话，不是系统那张英文的错误页。 */
abstract class Widget(preview: DpSize) : GlanceAppWidget(R.layout.widget_error) {
    override val sizeMode: SizeMode = SizeMode.Exact
    override val previewSizeMode: PreviewSizeMode = SizeMode.Responsive(setOf(preview))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = App.of(context)
        app.hub.ready()
        provideContent {
            // 数据一变就加一；数据没变、时间走了，“还能用约 1 小时”也要重算。不直接看着数据，不然一次要画两遍
            val at by turn.collectAsState()
            // 算出来和上次一样，就还用上次那份，不用重画：小组件是在主线程上画的
            val last = remember { arrayOfNulls<Glimpse>(1) }
            val g = remember(at) { glimpse(app.hub.state.value!!, Clock.System.now(), app.maker(), wordingOf(app)).let { new -> last[0].takeIf { it == new } ?: new.also { last[0] = it } } }
            Frame(g) { Body(g) }
        }
    }

    @Composable abstract fun Body(g: Glimpse)

    override fun onCompositionError(context: Context, glanceId: GlanceId, appWidgetId: Int, throwable: Throwable) {
        val open = PendingIntent.getActivity(context, 0, MainActivity.intent(context, null), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        AppWidgetManager.getInstance(context).updateAppWidget(appWidgetId, RemoteViews(context.packageName, R.layout.widget_error).apply { setOnClickPendingIntent(R.id.widget_error, open) })
    }

    /** 添加小组件的列表里看到的样子，用示例数据画。 */
    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val now = Clock.System.now()
        val g = glimpse(Snapshot.sample(Settings(), now), now, App.of(context).maker(), wordingOf(context)).let { Glimpse(it.board, it.face, it.wall, false, it.say) }
        provideContent { Frame(g) { Example(g) } }
    }

    @Composable open fun Example(g: Glimpse) = Body(g)

    companion object {
        val ACCOUNT = stringPreferencesKey("account")
        /** 每刷新一次加一。 */
        private val turn = MutableStateFlow(0)

        /** 把上面那张样子交给系统，每个版本、每种语言交一次。系统限制次数，没交成下次打开再来。 */
        suspend fun publish(context: Context) {
            if (Build.VERSION.SDK_INT < 35) return
            val saved = context.getSharedPreferences("previews", Context.MODE_PRIVATE)
            val mark = "${context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode} ${Tongue.tag(context)}"
            if (saved.getString("done", null) == mark) return
            val manager = GlanceAppWidgetManager(context)
            val done = listOf(OneReceiver::class, AheadReceiver::class, AllReceiver::class).all { manager.setWidgetPreviews(it) == GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS }
            if (done) saved.edit().putString("done", mark).apply()
        }

        suspend fun refresh(context: Context) { turn.value++; OneWidget().updateAll(context); AheadWidget().updateAll(context); AllWidget().updateAll(context) }
    }
}

/** 点小组件进圆缺，说的是哪个账户就直接到哪个账户。 */
@Composable
internal fun GlanceModifier.opens(account: String? = null): GlanceModifier {
    val context = LocalContext.current
    val intent: Intent = MainActivity.intent(context, account).setData(Uri.parse("yuanque://widget/${Uri.encode(account.orEmpty())}"))
    return clickable(actionStartActivity(intent))
}

@Composable
internal fun Frame(g: Glimpse, content: @Composable () -> Unit) = Box(
    GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(26.dp).background(paint(g.wall).card).opens(),
) {
    if (g.empty) Box(GlanceModifier.fillMaxSize().padding(16.dp), Alignment.Center) { Say(g.say[A.WIDGET_WAIT], 14, paint(g.wall).text2, lines = 3, center = true) } else content()
}

/** 小：一个账户。没指定就是最近在用、最要紧的那个。 */
class OneWidget : Widget(DpSize(165.dp, 165.dp)) {
    override val stateDefinition = PreferencesGlanceStateDefinition

    @Composable
    override fun Body(g: Glimpse) {
        val chosen = currentState<Preferences>()[ACCOUNT]
        One(g, chosen?.let(g.board::account) ?: g.board.account(g.board.head.account.orEmpty()) ?: telling(g.board))
    }

    /** 预览里没有“选了哪个账户”可读。 */
    @Composable override fun Example(g: Glimpse) = One(g, telling(g.board))
}

/** 选了先显示今天的份额，又分得出来的。眼下已经用完、要等重置的，还是说要等多久。 */
private fun Glimpse.day(a: AccountView): TodayView? = a.today?.takeIf { face == WidgetFace.TODAY && a.main?.mood != Mood.OUT }

/** 有数字的里面排最前的那个。 */
private fun telling(board: Board): AccountView? = board.accounts.firstOrNull { it.main != null || it.money != null } ?: board.accounts.firstOrNull()

@Composable
internal fun One(g: Glimpse, a: AccountView?) {
    val p = paint(g.wall)
    val q = a?.main
    if (a == null) { Box(GlanceModifier.fillMaxSize().padding(16.dp), Alignment.Center) { Say(g.board.head.first, 14, p.text2, lines = 3, center = true) }; return }
    val size = LocalSize.current
    val low = size.height < 140.dp
    val room = size.width.value - 32
    val box = GlanceModifier.fillMaxSize().opens(a.id).padding(horizontal = 16.dp, vertical = if (low) 11.dp else 15.dp)
    // 放得下才写几点读的；读不到时一定写
    val tall = size.height >= 150.dp
    if (q == null) Column(box) {
        Header(a, p, room)
        Spacer(GlanceModifier.defaultWeight())
        Say(a.note, 13, p.text2)
        a.money?.let { Say(it, fit(it, 25, room, 15), p.text, FontWeight.Medium) }
        a.moneyFate?.let { Say(it, 13, p.worth(a)) }
        if (a.why != null) Say(a.why, 13, p.caution)
        if (a.why != null) Read(a.read, p) else if (tall) Late(a.read, p)
    } else if (a.why != null) Column(box) {
        // 读不到：先说原因，再写最后一次的数和它是几点的
        Header(a, p, room)
        Spacer(GlanceModifier.defaultWeight())
        Say(a.why, 13, p.caution, lines = if (tall) 2 else 1)
        Say(q.percent, if (low) 22 else 25, p.text2, FontWeight.Medium)
        Say(a.read, 13, p.text2)
    } else if (g.face == WidgetFace.LEFT) Column(box, Alignment.Vertical.CenterVertically, Alignment.Horizontal.CenterHorizontally) {
        val read = size.height >= 160.dp
        val ring = minOf(size.width.value - 48, size.height.value - if (read) 84 else 68).coerceIn(48f, 120f).toInt()
        Ring(q.left, ring, ring / 13f, p, p.of(q.mood, a.faded)) { Say(q.percent, ring / 4, p.text, FontWeight.Medium, center = true) }
        Spacer(GlanceModifier.height(9.dp))
        Say(a.title, 14, p.text, FontWeight.Medium, center = true)
        if (read) Read(a.read, p, center = true)
    } else if (g.day(a) != null) Column(box) {
        val t = g.day(a)!!
        Header(a, p, room)
        Spacer(GlanceModifier.defaultWeight())
        Say(t.title, 13, p.text2)
        Say(t.value, fit(t.value, if (low) 22 else 27, room, 15), p.text, FontWeight.Medium)
        Say(t.tail, 13, if (t.mood == Mood.OK) p.text2 else p.of(t.mood, false))
        if (tall) Late(a.read, p)
    } else Column(box) {
        Header(a, p, room)
        Spacer(GlanceModifier.defaultWeight())
        Say(q.lead, 13, p.text2)
        Say(q.hero, fit(q.hero, if (low) 22 else 25, room, 15), p.text, FontWeight.Medium)
        // 只有一行又写不下，就只写前半句，几点用完比换谁要紧
        val one = size.height <= 150.dp
        val late = tall && (size.height >= 164.dp || wide(q.tail, 13) <= room)
        val tail = if (one && wide(q.tail, 13) > room) q.tail.substringBefore('，').substringBefore(", ") else q.tail
        Say(tail, 13, if (q.mood == Mood.OK || a.faded) p.text2 else p.of(q.mood, false), lines = if (one) 1 else 2)
        if (late) Late(a.read, p)
    }
}

/** 几点读的，最小的一行字。 */
@Composable
private fun Read(text: String, p: Paint, center: Boolean = false) = Say(text, 11, p.text3, center = center)

/** 最小号里几点读的，和上面那句隔开一点，免得两个时刻连着看。 */
@Composable
private fun Late(text: String, p: Paint) { Spacer(GlanceModifier.height(5.dp)); Read(text, p) }

@Composable
private fun Header(a: AccountView, p: Paint, room: Float) = Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    val q = a.main
    // 名字比圆环要紧：挤不下时先写短名，再不行就不画圆环
    val name = if (a.label != null && wide(a.title, 14) > room - 30) a.label else a.title
    if (q != null && wide(name, 14) <= room - 30) { Ring(q.left, 22, 2.4f, p, p.of(q.mood, a.faded)); Spacer(GlanceModifier.width(8.dp)) }
    Say(name, 14, p.text, FontWeight.Medium, GlanceModifier.defaultWeight())
}

/** 中：一句结论，下面是接下来 6 小时。 */
class AheadWidget : Widget(DpSize(350.dp, 165.dp)) {
    @Composable override fun Body(g: Glimpse) = Ahead(g)
}

@Composable
internal fun Ahead(g: Glimpse) {
    val p = paint(g.wall)
    val size = LocalSize.current
    val about = g.board.accounts.firstOrNull { it.id == g.board.head.account } ?: g.board.quotas.firstOrNull()
    if (g.board.lanes.isEmpty() || about?.main == null) { Short(g); return }
    if (g.face == WidgetFace.LEFT) { Rings(g); return }
    val day = (listOf(about) + g.board.quotas).firstOrNull { g.day(it) != null }
    val q = about.main!!
    val lead = if (day != null) g.say[A.WIDGET_LEAD, "name" to day.title, "lead" to (if (size.width < 300.dp) g.say[A.TODAY_SHORT] else day.today!!.title).down()] else g.say[A.WIDGET_LEAD, "name" to about.title, "lead" to q.lead.down()]
    val hero = day?.today?.value ?: q.hero
    Column(GlanceModifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 15.dp)) {
        Top(lead, 13, p.text2, size.width.value - 36, g.board.read, p)
        Say(hero, fit(hero, 26, size.width.value - 36, 18), p.text, FontWeight.Medium)
        Spacer(GlanceModifier.defaultWeight())
        // 一行 21，标题占去 52；放不下的不画半截
        val spare = size.height.value - 30 - 54
        val rows = (spare / 21).toInt().coerceIn(1, g.board.lanes.size)
        Axis(g, rows, hours = spare - rows * 21 > 30)
    }
}

/** 左边一句话，右边是几点读的。挤不下就只留左边的。 */
@Composable
private fun Top(text: String, size: Int, color: ColorProvider, across: Float, read: String, p: Paint, weight: FontWeight = FontWeight.Normal) = Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Say(text, size, color, weight, GlanceModifier.defaultWeight())
    if (read.isNotEmpty() && wide(text, size) + 12 + wide(read, 11) <= across) Read(read, p)
}

/** 接下来 6 小时，一个账户一条线。放不下时先写中间会断的。 */
@Composable
private fun Axis(g: Glimpse, rows: Int, hours: Boolean) {
    val p = paint(g.wall)
    val across = LocalSize.current.width.value.toInt() - 36
    val label = if (across < 224) 76 else 92
    val busy = g.board.lanes.filter { it.stretches.size > 1 }
    val lanes = g.board.lanes.filter { it in busy.take(rows) || it in (g.board.lanes - busy.toSet()).take((rows - busy.size).coerceAtLeast(0)) }
    Column {
        if (hours) Row(GlanceModifier.height(18.dp)) { Spacer(GlanceModifier.width(label.dp)); Hours(g.say[A.NOW], g.board.ticks, across - label, p) }
        Row(GlanceModifier.fillMaxWidth().semantics { contentDescription = g.board.lanes.joinToString { it.spoken } }, verticalAlignment = Alignment.CenterVertically) {
            Column(GlanceModifier.width(label.dp)) { lanes.forEach { Box(GlanceModifier.height(21.dp), Alignment.CenterStart) { Say(it.name, 12, p.text) } } }
            Lanes(lanes, g.board.ticks, across - label, 21, p)
        }
    }
}

/** 没有时间线可画时：两行标题加一句说明。 */
@Composable
private fun Short(g: Glimpse) = paint(g.wall).let { p ->
    Column(GlanceModifier.fillMaxSize().padding(18.dp), Alignment.Vertical.CenterVertically) {
        Say(g.board.head.first, 20, p.text, FontWeight.Medium)
        g.board.head.second?.let { Say(it, 20, p.text, FontWeight.Medium) }
        Spacer(GlanceModifier.height(4.dp))
        Say(g.board.head.detail, 13, p.text2, lines = 2)
        if (LocalSize.current.height >= 140.dp) { Spacer(GlanceModifier.height(4.dp)); Read(g.board.read, p) }
    }
}

/** 中，“还剩多少”：几个圆环排一排。 */
@Composable
private fun Rings(g: Glimpse) {
    val p = paint(g.wall)
    val size = LocalSize.current
    val n = ((size.width.value - 20) / 92).toInt().coerceIn(1, 4)
    val ring = (size.height.value - if (size.height >= 160.dp) 92 else 78).coerceIn(44f, 76f).toInt()
    Row(GlanceModifier.fillMaxSize().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        g.board.quotas.take(n).forEach { a ->
            val q = a.main!!
            Column(GlanceModifier.defaultWeight().opens(a.id), horizontalAlignment = Alignment.CenterHorizontally) {
                Ring(q.left, ring, ring / 14f, p, p.of(q.mood, a.faded)) { Say(q.percent, ring / 4, p.text, FontWeight.Medium, center = true) }
                Spacer(GlanceModifier.height(8.dp))
                Say(a.label ?: a.name, 13, p.text, FontWeight.Medium, center = true)
                if (a.why != null) Say(a.why, 12, p.caution, center = true)
                else Say(if (q.mood == Mood.OK || a.faded) q.title else q.fate, 12, if (q.mood == Mood.OK || a.faded) p.text2 else p.of(q.mood, false), center = true)
                if (size.height >= 160.dp) Read(a.read, p, center = true)
            }
        }
    }
}

/** 大：结论、每个账户一行、余额。 */
class AllWidget : Widget(DpSize(350.dp, 290.dp)) {
    @Composable override fun Body(g: Glimpse) = All(g)
}

@Composable
internal fun All(g: Glimpse) {
    val p = paint(g.wall)
    val size: DpSize = LocalSize.current
    val across = size.width.value - 36
    // 余额一行放得下几个就写几个，不写半个
    var left = across
    val money = if (g.board.quotas.isEmpty()) emptyList() else g.board.money.take(3).filter { a -> left -= wide(a.label ?: a.name, 13) + wide(a.why ?: a.money!!, 13) + 24; left > -18 }
    val two = wide(g.board.head.detail, 13) > across
    val room = size.height.value - 32 - (if (two) 68 else 50) - (if (money.isEmpty()) 0 else 24)
    // Glance 一个格子里最多放 10 样，多了会被悄悄丢掉
    val rows = (room / 50).toInt().coerceIn(0, 10)
    // 窄的时候右边只留百分比，什么时候用完写到名字下面
    val narrow = size.width < 300.dp
    Column(GlanceModifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 16.dp)) {
        val title = fit(g.board.head.rough, 17, across, 13)
        Top(g.board.head.rough, title, p.text, across, g.board.read, p, FontWeight.Medium)
        Say(g.board.head.detail, 13, p.text2, lines = if (two) 2 else 1)
        // 拉得够高就把时间线也画上，不留一大块空白
        val lanes = g.board.lanes.size
        if (lanes > 0 && room - minOf(rows, g.board.quotas.size) * 50 > lanes * 21 + 18 + 24) { Spacer(GlanceModifier.height(14.dp)); Axis(g, lanes, hours = true) }
        Spacer(GlanceModifier.defaultWeight())
        Column {
            g.board.quotas.take(rows).forEach { a ->
                val q = a.main!!
                val day = g.day(a)
                val under = g.say[A.TODAY_SHORT]
                val big = day?.value ?: q.percent
                val right = maxOf(wide(big, 19), if (narrow) 0f else if (day != null) wide(under, 13) else wide(if (a.faded) a.read else q.fate, 13))
                Row(GlanceModifier.fillMaxWidth().height(50.dp).opens(a.id), verticalAlignment = Alignment.CenterVertically) {
                    Ring(if (day != null) day.left else q.left, 32, 2.6f, p, p.of(day?.mood ?: q.mood, a.faded)) { Glyph(a.glyph, 14, if (a.faded) p.text3 else p.text) }
                    Spacer(GlanceModifier.width(13.dp))
                    Column(GlanceModifier.defaultWeight()) {
                        Say(if (wide(a.title, 15) > across - 32 - 13 - 8 - right) a.short ?: a.title else a.title, 15, if (a.faded) p.text2 else p.text, FontWeight.Medium)
                        if (a.why != null) Say(a.why, 13, p.caution)
                        else if (day != null) Say(if (narrow) under else day.tail, 13, p.text2)
                        else if (narrow) Fate(a, q, p) else Say(if (wide(a.note, 13) > across - 32 - 13 - 8 - right) a.note.substringBefore('，').substringBefore(", ") else a.note, 13, p.text2)
                    }
                    Spacer(GlanceModifier.width(8.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        Say(big, 19, if (a.faded) p.text2 else p.text, FontWeight.Medium)
                        if (!narrow) { if (day != null) Say(under, 13, p.text2) else Fate(a, q, p) }
                    }
                }
            }
        }
        // 只查余额的，余额自己占一行
        if (g.board.quotas.isEmpty()) Column {
            g.board.money.take(rows).forEach { a ->
                Row(GlanceModifier.fillMaxWidth().height(50.dp).opens(a.id), verticalAlignment = Alignment.CenterVertically) {
                    Ring(null, 32, 2.6f, p, p.accent) { Glyph(a.glyph, 14, if (a.faded) p.text3 else p.text) }
                    Spacer(GlanceModifier.width(13.dp))
                    Column(GlanceModifier.defaultWeight()) {
                        Say(a.title, 15, if (a.faded) p.text2 else p.text, FontWeight.Medium)
                        a.why?.let { Say(it, 13, p.caution) }
                    }
                    Spacer(GlanceModifier.width(8.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        Say(a.money!!, 19, if (a.faded) p.text2 else p.text, FontWeight.Medium)
                        a.moneyFate?.let { Say(it, 13, p.worth(a)) }
                    }
                }
            }
        }
        if (money.isNotEmpty()) {
            Spacer(GlanceModifier.defaultWeight())
            Row(GlanceModifier.fillMaxWidth().height(20.dp), verticalAlignment = Alignment.CenterVertically) {
                money.forEachIndexed { i, a ->
                    if (i > 0) Spacer(GlanceModifier.width(18.dp))
                    Say(a.label ?: a.name, 13, p.text2)
                    Spacer(GlanceModifier.width(6.dp))
                    if (a.why != null) Say(a.why, 13, p.caution)
                    else Say(a.money!!, 13, if (a.moneyMood == Mood.OK) p.text else p.worth(a), FontWeight.Medium)
                }
            }
        }
    }
}

/** 余额下面那句的颜色：快花完了才变。 */
private fun Paint.worth(a: AccountView) = if (a.moneyMood == Mood.OK || a.faded) text2 else of(a.moneyMood, false)

@Composable
private fun Fate(a: AccountView, q: QuotaView, p: Paint) = Say(if (a.faded) a.read else q.fate, 13, if (q.mood == Mood.OK || a.faded) p.text2 else p.of(q.mood, false))

/** 系统每半小时、重启以后、刚放上去时都会来一次。有的手机会关掉后台任务，所以顺便看看该不该去查新的。 */
abstract class Receiver(override val glanceAppWidget: Widget) : GlanceAppWidgetReceiver() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        SyncWorker.schedule(context)
        SyncWorker.soon(context)
    }
}

class OneReceiver : Receiver(OneWidget())
class AheadReceiver : Receiver(AheadWidget())
class AllReceiver : Receiver(AllWidget())
