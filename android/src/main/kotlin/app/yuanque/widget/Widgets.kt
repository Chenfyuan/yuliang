package app.yuanque.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.glance.appwidget.LocalAppWidgetOptions
import androidx.glance.appwidget.PreviewSizeMode
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.action.clickable
import androidx.glance.LocalContext
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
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
        val usual = usual(context, id)
        provideContent {
            // 有的桌面刚放上去时不说放了多大。Glance 会按能缩到的最小来画，大块地方里只有几行小字，所以按刚添加时的大小画
            val told = LocalAppWidgetOptions.current.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH) > 0
            val size = if (told || usual == null) LocalSize.current else usual
            // 数据一变就加一；数据没变、时间走了，“还能用约 1 小时”也要重算。不直接看着数据，不然一次要画两遍
            val at by turn.collectAsState()
            // 算出来和上次一样，就还用上次那份，不用重画：小组件是在主线程上画的
            val last = remember { arrayOfNulls<Glimpse>(1) }
            val g = remember(at) { glimpse(app.hub.state.value!!, Clock.System.now(), app.maker(), wordingOf(app)).let { new -> last[0].takeIf { it == new } ?: new.also { last[0] = it } } }
            CompositionLocalProvider(LocalSize provides size) { if (g.empty) Wait(g) else Body(g) }
        }
    }

    /** 刚添加时该有多大，写在 res/xml 里的那个。 */
    private fun usual(context: Context, id: GlanceId): DpSize? =
        AppWidgetManager.getInstance(context).getAppWidgetInfo(GlanceAppWidgetManager(context).getAppWidgetId(id))?.let { info ->
            with(context.resources.displayMetrics) { DpSize((info.minWidth / density).dp, (info.minHeight / density).dp) }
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
        provideContent { Example(g) }
    }

    @Composable open fun Example(g: Glimpse) = Body(g)

    companion object {
        val ACCOUNT = stringPreferencesKey("account")
        /** 小组件的样子改过几回。改了就加一，系统手里的那张才会换。 */
        private const val LOOK = 2
        /** 每刷新一次加一。 */
        private val turn = MutableStateFlow(0)

        /** 把上面那张样子交给系统，每个版本、每种语言交一次。系统限制次数，没交成下次打开再来。 */
        suspend fun publish(context: Context) {
            if (Build.VERSION.SDK_INT < 35) return
            val saved = context.getSharedPreferences("previews", Context.MODE_PRIVATE)
            val mark = "${context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode} $LOOK ${Tongue.tag(context)}"
            if (saved.getString("done", null) == mark) return
            val manager = GlanceAppWidgetManager(context)
            val done = listOf(CardsReceiver::class, OneReceiver::class, AheadReceiver::class, AllReceiver::class).all { manager.setWidgetPreviews(it) == GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS }
            if (done) saved.edit().putString("done", mark).apply()
        }

        suspend fun refresh(context: Context) { turn.value++; CardsWidget().updateAll(context); OneWidget().updateAll(context); AheadWidget().updateAll(context); AllWidget().updateAll(context) }
    }
}

/** 点小组件进圆缺，说的是哪个账户就直接到哪个账户。 */
@Composable
internal fun GlanceModifier.opens(account: String? = null): GlanceModifier {
    val context = LocalContext.current
    val intent: Intent = MainActivity.intent(context, account).setData(Uri.parse("yuanque://widget/${Uri.encode(account.orEmpty())}"))
    return clickable(actionStartActivity(intent))
}

/** 整个小组件的底。点没写别的去处的地方，就打开圆缺。 */
@Composable
internal fun Frame(color: ColorProvider, content: @Composable () -> Unit) = Box(GlanceModifier.fillMaxSize().appWidgetBackground().plate(color).opens()) { content() }

/** 还没加账户。 */
@Composable
internal fun Wait(g: Glimpse) = paint(g.wall).let { p -> Frame(p.card) { Box(GlanceModifier.fillMaxSize().padding(16.dp), Alignment.Center) { Say(g.say[A.WIDGET_WAIT], 14, p.text2, lines = 3, center = true) } } }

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

/** 和首页的小卡片一个样子：左上角圆环，下面大字、名字、几点用完。大字写什么，看设置里“小组件先显示”。 */
@Composable
internal fun One(g: Glimpse, a: AccountView?) {
    val p = paint(g.wall)
    if (a == null) { Frame(p.card) { Box(GlanceModifier.fillMaxSize().padding(16.dp), Alignment.Center) { Say(g.board.head.first, 14, p.text2, lines = 3, center = true) } }; return }
    val size = LocalSize.current
    val low = size.height < 140.dp
    val room = size.width.value - 32
    val f = g.face(a)
    val ink = if (a.faded || a.dead) p.text2 else p.text
    Frame(p.ground(a.mood)) {
        Column(GlanceModifier.fillMaxSize().opens(a.id).padding(horizontal = 16.dp, vertical = if (low) 11.dp else 14.dp)) {
            // 矮的那种写不下四行，名字放到圆环旁边
            if (low) Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val name = if (a.label != null && wide(a.title, 14) > room - 38) a.label else a.title
                if (wide(name, 14) <= room - 38) { Round(a, 30, 2.8f, p); Spacer(GlanceModifier.width(8.dp)) }
                Say(name, 14, ink, FontWeight.Medium, GlanceModifier.defaultWeight())
            } else Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Round(a, 42, 3.8f, p)
                Spacer(GlanceModifier.width(8.dp))
                Column(GlanceModifier.defaultWeight(), horizontalAlignment = Alignment.End) {
                    if (wide(f.lead, 12) <= room - 50) Say(f.lead, 12, p.text2)
                    if (wide(a.read, 11) <= room - 50) Read(a.read, p)
                }
            }
            Spacer(GlanceModifier.defaultWeight())
            Say(f.big, fit(f.big, if (low) 22 else 28, room, 15), ink, FontWeight.Medium)
            if (!low) Say(if (wide(a.title, 14) > room) a.short ?: a.title else a.title, 14, ink, FontWeight.Medium)
            val two = size.height >= 172.dp
            val foot = if (!two && wide(f.foot, 12) > room) f.foot.substringBefore('，').substringBefore(", ") else f.foot
            if (foot.isNotEmpty()) Say(foot, 12, if (a.mood == Mood.OK) p.text2 else p.of(a.mood, false), lines = if (two) 2 else 1)
        }
    }
}

/** 一张卡片上的几句话：[lead] 是说的哪个额度，[big] 是大字，[foot] 是最下面那行。 */
private class Face(val lead: String, val big: String, val foot: String)

/** 照设置里“小组件先显示”挑大字。读不到的、只有余额的没得挑。 */
private fun Glimpse.face(a: AccountView): Face {
    val q = a.main
    val day = day(a)
    return when {
        q == null -> Face(if (a.money == null) "" else a.note.takeIf { !a.faded && a.why == null && it != a.foot }.orEmpty(), a.money ?: a.note, if (a.money == null) a.why.orEmpty() else a.foot)
        a.faded || a.why != null -> Face(q.title, q.percent, a.foot)
        day != null -> Face(say[A.TODAY_SHORT], day.value, day.tail)
        face == WidgetFace.TIME -> Face(q.lead, q.hero, q.tail)
        else -> Face(q.title, q.percent, q.fate)
    }
}

/** 圆环，中间是服务的图标。只有余额的没有圆环，是一块圆的底色。 */
@Composable
private fun Round(a: AccountView, size: Int, stroke: Float, p: Paint) {
    val dim = a.faded || a.dead
    val inside: @Composable () -> Unit = { Glyph(a.glyph, (size * .42f).toInt(), if (dim) p.text3 else p.text) }
    if (a.money != null && a.main == null) Disc(size, if (dim || a.mood != Mood.OK) p.track else p.calm, inside) else Ring(a.main?.left, size, stroke, p, p.of(a.mood, a.faded), inside)
}

/** 几点读的，最小的一行字。 */
@Composable
private fun Read(text: String, p: Paint, center: Boolean = false) = Say(text, 11, p.text3, center = center)

/** 中：一句结论，下面是接下来 6 小时。 */
class AheadWidget : Widget(DpSize(350.dp, 165.dp)) {
    @Composable override fun Body(g: Glimpse) = Ahead(g)
}

/** 和首页最急的那张大卡片一个样子，下面的时间线多几条，写得下几个写几个。 */
@Composable
internal fun Ahead(g: Glimpse) {
    val p = paint(g.wall)
    val size = LocalSize.current
    val about = g.board.accounts.firstOrNull { it.id == g.board.head.account } ?: g.board.quotas.firstOrNull()
    if (g.board.lanes.isEmpty() || about?.main == null) { Frame(p.star(about?.takeIf { g.board.accounts.size == 1 })) { Short(g) }; return }
    if (g.face == WidgetFace.LEFT) { Frame(p.page) { Cells(g, g.board.quotas, size.width.value, size.height.value) }; return }
    val day = (listOf(about) + g.board.quotas).firstOrNull { g.day(it) != null }
    val q = about.main!!
    val who = day ?: about
    val lead = if (day != null) g.say[A.WIDGET_LEAD, "name" to day.title, "lead" to (if (size.width < 300.dp) g.say[A.TODAY_SHORT] else day.today!!.title).down()] else g.say[A.WIDGET_LEAD, "name" to about.title, "lead" to q.lead.down()]
    val hero = day?.today?.value ?: q.hero
    val across = size.width.value - 36
    Frame(p.star(who)) {
        Column(GlanceModifier.fillMaxSize().opens(who.id).padding(horizontal = 18.dp, vertical = 14.dp)) {
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(GlanceModifier.defaultWeight()) {
                    Top(lead, 13, p.text, across - 52, g.board.read, p, FontWeight.Medium)
                    Say(hero, fit(hero, 26, across - 52, 18), p.text, FontWeight.Medium)
                }
                Spacer(GlanceModifier.width(8.dp))
                Round(who, 44, 4f, p)
            }
            Spacer(GlanceModifier.defaultWeight())
            // 一行 21，标题占去 54；放不下的不画半截
            val spare = size.height.value - 28 - 56
            val rows = (spare / 21).toInt().coerceIn(1, g.board.lanes.size)
            Axis(g, rows, across, hours = spare - rows * 21 >= 18)
        }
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
private fun Axis(g: Glimpse, rows: Int, wide: Float, hours: Boolean) {
    val p = paint(g.wall)
    val across = wide.toInt()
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

/** 几张小卡片排一排，外面留一圈底。 */
@Composable
private fun Cells(g: Glimpse, some: List<AccountView>, width: Float, height: Float) {
    val n = ((width - 2 * EDGE + CRACK) / 100).toInt().coerceIn(1, 4).coerceAtMost(some.size)
    Row(GlanceModifier.fillMaxSize().padding(EDGE.dp)) {
        pressing(some, n).forEachIndexed { i, a ->
            if (i > 0) Spacer(GlanceModifier.width(CRACK.dp))
            Cell(g, a, (width - 2 * EDGE + CRACK) / n - CRACK, height - 2 * EDGE, GlanceModifier.defaultWeight().fillMaxHeight())
        }
    }
}

/** 卡片离边多远，卡片之间隔多远。 */
private const val EDGE = 8
private const val CRACK = 7

/** 放不下时先放快用完的，先后还是用户排的那个先后。 */
private fun pressing(some: List<AccountView>, n: Int): List<AccountView> {
    if (some.size <= n) return some
    val first = some.filter { it.mood != Mood.OK }.take(n)
    return some.filter { it in first || it in (some - first.toSet()).take(n - first.size) }
}

/** 一张小卡片。够高的照首页竖着排，矮的圆环在左、字在右。 */
@Composable
private fun Cell(g: Glimpse, a: AccountView, width: Float, height: Float, modifier: GlanceModifier) {
    val p = paint(g.wall)
    val day = g.day(a)
    val big = day?.value ?: a.money ?: a.main?.percent
    val ink = if (a.faded || a.dead) p.text2 else p.text
    val foot = if (day != null) g.say[A.TODAY_SHORT] else a.foot
    val color = if (a.mood == Mood.OK || day != null) p.text2 else p.of(a.mood, false)
    // 竖着放要 118：圆环、大数字、名字、小字。有富余时圆环和数字再大一圈
    val tall = height >= 120
    val ample = height >= 140
    val room = width - 24 - if (tall) 0 else 42
    val name = if (wide(a.title, 13) > room) a.label ?: a.short ?: a.title else a.title
    if (tall) Column(modifier.plate(p.ground(a.mood), 18).opens(a.id).padding(horizontal = 12.dp, vertical = if (ample) 12.dp else 10.dp)) {
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (ample) Round(a, 40, 3.6f, p) else Round(a, 32, 3f, p)
            val title = if (day == null) a.main?.title.orEmpty() else ""
            Spacer(GlanceModifier.width(6.dp))
            if (title.isNotEmpty() && wide(title, 11) <= width - 24 - 46) Box(GlanceModifier.defaultWeight(), Alignment.CenterEnd) { Say(title, 11, p.text2) }
        }
        Spacer(GlanceModifier.defaultWeight())
        if (big != null) Say(big, fit(big, if (ample) 25 else 21, room, 14), ink, FontWeight.Medium)
        Say(name, 13, ink, FontWeight.Medium)
        if (foot.isNotEmpty()) Say(foot, 12, color, lines = if (height >= 160 && wide(foot, 12) > room) 2 else 1)
    } else Row(modifier.plate(p.ground(a.mood), 18).opens(a.id).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Round(a, 34, 3f, p)
        Spacer(GlanceModifier.width(8.dp))
        Column(GlanceModifier.defaultWeight()) {
            if (big != null) Say(big, fit(big, 19, room, 13), ink, FontWeight.Medium)
            Say(name, 12, ink, FontWeight.Medium)
            if (foot.isNotEmpty() && height >= 66) Say(foot, 11, color)
        }
    }
}

/** 最上面那张大卡片：首页那句话，说的是谁就带上谁的圆环。[lane] 是下面再画它接下来 6 小时，[roomy] 是多放得下一行小字。 */
@Composable
private fun Star(g: Glimpse, width: Float, lane: Boolean, roomy: Boolean, modifier: GlanceModifier) {
    val p = paint(g.wall)
    val about = g.board.star
    val q = about?.main
    val across = width - 28
    Column(modifier.plate(p.star(about), 18).opens(about?.id).padding(horizontal = 14.dp), Alignment.Vertical.CenterVertically) {
        if (about != null && (q != null || about.money != null)) {
            val f = g.face(about)
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(GlanceModifier.defaultWeight()) {
                    val lead = g.say[A.WIDGET_LEAD, "name" to about.title, "lead" to f.lead.down()]
                    Say(if (f.lead.isEmpty() || wide(lead, 13) > across - 50) about.title else lead, 13, p.text, FontWeight.Medium)
                    Say(f.big, fit(f.big, 23, across - 50, 15), p.text, FontWeight.Medium)
                }
                Spacer(GlanceModifier.width(8.dp))
                Round(about, 42, 3.8f, p)
            }
            Top(f.foot, 12, if (about.mood == Mood.OK) p.text2 else p.of(about.mood, false), across, g.board.read, p)
            val at = g.board.lanes.filter { it.id == about.id }
            if (lane && at.isNotEmpty()) {
                Spacer(GlanceModifier.height(4.dp))
                Lanes(at, g.board.ticks, across.toInt(), 14, p)
                Hours(g.say[A.NOW], g.board.ticks, across.toInt(), p)
            }
        } else {
            val title = g.board.head.rough
            Say(title, fit(title, 20, across, 15), p.text, FontWeight.Medium)
            val two = wide(g.board.head.detail, 12) > across
            if (two) { Say(g.board.head.detail, 12, p.text2, lines = 2); if (roomy) Read(g.board.read, p) } else Top(g.board.head.detail, 12, p.text2, across, g.board.read, p)
        }
    }
}

/** 卡片：和首页一样，最急的占一整行，其余一家一张小的。 */
class CardsWidget : Widget(DpSize(350.dp, 330.dp)) {
    @Composable override fun Body(g: Glimpse) = Cards(g)
}

@Composable
internal fun Cards(g: Glimpse) {
    val size = LocalSize.current
    val width = size.width.value - 2 * EDGE
    val height = size.height.value - 2 * EDGE
    val rest = g.board.accounts.filter { it !== g.board.star }
    val columns = ((width + CRACK) / 142).toInt().coerceIn(1, 4)
    val need = (rest.size + columns - 1) / columns
    // 一张小卡片至少 62 高，大卡片 84；Glance 一列最多放 10 样，所以小卡片最多 4 排
    val rows = ((height - 84) / (62 + CRACK)).toInt().coerceIn(0, 4).coerceAtMost(need)
    val spare = height - 84 - rows * (62 + CRACK)
    // 下面没有别的卡片时，大卡片有多高占多高
    val lane = g.board.star?.main != null && (if (rows == 0) height >= 100 else spare >= 34)
    val head = if (lane) 118 else if (spare >= 16) 92 else 84
    Frame(paint(g.wall).page) {
        Column(GlanceModifier.fillMaxSize().padding(EDGE.dp)) {
            Star(g, width, lane, lane || spare >= 16, if (rows == 0) GlanceModifier.fillMaxWidth().defaultWeight() else GlanceModifier.fillMaxWidth().height(head.dp))
            val each = if (rows == 0) 0f else (height - head) / rows - CRACK
            val shown = pressing(rest, rows * columns)
            repeat(rows) { r ->
                Spacer(GlanceModifier.height(CRACK.dp))
                Row(GlanceModifier.fillMaxWidth().defaultWeight()) {
                    repeat(columns) { c ->
                        if (c > 0) Spacer(GlanceModifier.width(CRACK.dp))
                        val a = shown.getOrNull(r * columns + c)
                        // 最后一排不满的空着，不把剩下的那张拉宽
                        if (a == null) Spacer(GlanceModifier.defaultWeight()) else Cell(g, a, (width + CRACK) / columns - CRACK, each, GlanceModifier.defaultWeight().fillMaxHeight())
                    }
                }
            }
        }
    }
}

/** 大：结论一张，每个账户一行。 */
class AllWidget : Widget(DpSize(350.dp, 290.dp)) {
    @Composable override fun Body(g: Glimpse) = All(g)
}

@Composable
internal fun All(g: Glimpse) {
    val p = paint(g.wall)
    val size: DpSize = LocalSize.current
    val width = size.width.value - 2 * EDGE
    val across = width - 24
    // 矮的时候结论只留一行小字，地方让给账户
    val short = size.height < 210.dp
    val head = if (short) 52 else 70
    val room = size.height.value - 2 * EDGE - head - CRACK
    val some = g.board.quotas + g.board.money
    // 一行 50。写不下时余额挤到最下面一行；那样会少写一行账户的，就不挤，先写快用完的
    val all = (room / 50).toInt().coerceAtLeast(0)
    val less = ((room - 20) / 50).toInt().coerceAtLeast(0)
    val squeeze = some.size > all && g.board.money.isNotEmpty() && g.board.quotas.isNotEmpty() && (less == all || less >= g.board.quotas.size)
    // Glance 一个格子里最多放 10 样，多了会被悄悄丢掉
    val rows = (if (squeeze) less else all).coerceAtMost(10)
    val lines = pressing(if (squeeze) g.board.quotas else some, rows)
    // 余额一行放得下几个就写几个，不写半个
    var left = across
    val money = if (!squeeze) emptyList() else g.board.money.take(3).filter { a -> left -= wide(a.label ?: a.name, 12) + wide(a.why ?: a.money!!, 12) + 22; left > -16 }
    // 窄的时候右边只留百分比，什么时候用完写到名字下面
    val narrow = size.width < 300.dp
    Frame(p.page) {
        Column(GlanceModifier.fillMaxSize().padding(EDGE.dp)) {
            val spare = room - lines.size * 50 - if (money.isEmpty()) 0 else 20
            // 一行最少 50，有空就松一点
            val each = (50 + spare / lines.size.coerceAtLeast(1)).coerceIn(50f, 60f).toInt()
            // 拉得够高就把时间线也画上，不留一大块空白
            val lanes = minOf(g.board.lanes.size, MANY)
            val axis = lanes > 0 && spare > lanes * 21 + 18 + 12
            val high = if (axis) 50 else each
            Column(GlanceModifier.fillMaxWidth().height((head + if (axis) lanes * 21 + 18 + 12 else 0).dp).plate(p.star(g.board.star), 18).opens(g.board.star?.id).padding(horizontal = 14.dp), Alignment.Vertical.CenterVertically) {
                val title = fit(g.board.head.rough, 17, across - 4, 13)
                Top(g.board.head.rough, title, p.text, across - 4, g.board.read, p, FontWeight.Medium)
                Say(g.board.head.detail, 12, p.text2, lines = if (short) 1 else 2)
                if (axis) { Spacer(GlanceModifier.height(8.dp)); Axis(g, lanes, across - 4, hours = true) }
            }
            Spacer(GlanceModifier.height(CRACK.dp))
            Column(GlanceModifier.fillMaxWidth()) { lines.forEach { a -> Strip(g, a, across, high, narrow) } }
            if (money.isNotEmpty()) {
                Spacer(GlanceModifier.defaultWeight())
                Row(GlanceModifier.fillMaxWidth().height(20.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    money.forEachIndexed { i, a ->
                        if (i > 0) Spacer(GlanceModifier.width(16.dp))
                        Say(a.label ?: a.name, 12, p.text2)
                        Spacer(GlanceModifier.width(6.dp))
                        Say(a.why ?: a.money!!, 12, if (a.why != null) p.caution else if (a.moneyMood == Mood.OK) p.text else p.worth(a), FontWeight.Medium)
                    }
                }
            }
        }
    }
}

/** 大号里时间线最多画几条。 */
private const val MANY = 5

/** 大号里的一行，也是一张矮的卡片。 */
@Composable
private fun Strip(g: Glimpse, a: AccountView, across: Float, high: Int, narrow: Boolean) {
    val p = paint(g.wall)
    val q = a.main
    val day = g.day(a)
    val under = g.say[A.TODAY_SHORT]
    val big = day?.value ?: a.money ?: q?.percent.orEmpty()
    // 左边写过的，右边不再写一遍
    val fate = if (day != null) under else if (!narrow && a.foot == a.note && q == null) "" else a.foot
    val color = if (a.mood == Mood.OK || day != null) p.text2 else p.of(a.mood, false)
    val right = maxOf(wide(big, 18), if (narrow) 0f else wide(fate, 12))
    val room = across - 30 - 11 - 8 - right
    val ink = if (a.faded || a.dead) p.text2 else p.text
    // 右边写了几点用完、读不到的原因，左边就写说的是哪个额度
    val note = if (narrow) fate else if (day != null) day.tail else if (a.why != null || a.faded) q?.title.orEmpty() else a.note
    Box(GlanceModifier.fillMaxWidth().height(high.dp).padding(bottom = 5.dp)) {
        Row(GlanceModifier.fillMaxSize().plate(p.ground(a.mood), 18).opens(a.id).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Round(a, 30, 2.7f, p)
            Spacer(GlanceModifier.width(11.dp))
            Column(GlanceModifier.defaultWeight()) {
                Say(if (wide(a.title, 14) > room) a.short ?: a.title else a.title, 14, ink, FontWeight.Medium)
                if (note.isNotEmpty()) Say(if (wide(note, 12) > room) note.substringBefore('，').substringBefore(", ") else note, 12, if (narrow) color else p.text2)
            }
            Spacer(GlanceModifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Say(big, 18, ink, FontWeight.Medium)
                if (!narrow && fate.isNotEmpty()) Say(fate, 12, color)
            }
        }
    }
}

/** 余额下面那句的颜色：快花完了才变。 */
private fun Paint.worth(a: AccountView) = if (a.moneyMood == Mood.OK || a.faded) text2 else of(a.moneyMood, false)

/** 系统每半小时、重启以后、刚放上去时都会来一次。有的手机会关掉后台任务，所以顺便看看该不该去查新的。 */
abstract class Receiver(override val glanceAppWidget: Widget) : GlanceAppWidgetReceiver() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        SyncWorker.schedule(context)
        SyncWorker.soon(context)
    }
}

class CardsReceiver : Receiver(CardsWidget())
class OneReceiver : Receiver(OneWidget())
class AheadReceiver : Receiver(AheadWidget())
class AllReceiver : Receiver(AllWidget())
