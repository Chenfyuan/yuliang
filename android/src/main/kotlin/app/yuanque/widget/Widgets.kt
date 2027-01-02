package app.yuanque.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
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
import app.yuanque.App
import app.yuanque.MainActivity
import app.yuanque.data.Settings
import app.yuanque.data.Snapshot
import app.yuanque.view.AccountView
import app.yuanque.view.Board
import app.yuanque.view.Maker
import app.yuanque.view.Mood
import app.yuanque.view.QuotaView
import app.yuanque.view.WidgetFace
import app.yuanque.words.A
import app.yuanque.words.Tongue
import app.yuanque.words.down
import app.yuanque.words.wordingOf
import app.yuliang.words.Wording
import kotlin.time.Clock
import kotlin.time.Instant

/** 小组件要的东西都在这里。[empty] 是还没连过；正在看示例也算，编的数字不放到桌面上。 */
class Glimpse(val board: Board, val face: WidgetFace, val wall: Boolean, val empty: Boolean, val say: Wording)

fun glimpse(s: Snapshot, now: Instant, maker: Maker, say: Wording) = Glimpse(maker.board(s, now), s.settings.face, s.settings.wallpaper, s.fresh || s.sample, say)

abstract class Widget(preview: DpSize) : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact
    override val previewSizeMode: PreviewSizeMode = SizeMode.Responsive(setOf(preview))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = App.of(context)
        app.hub.ready()
        provideContent {
            val s by app.hub.state.collectAsState()
            val g = remember(s) { glimpse(s!!, Clock.System.now(), app.maker(), wordingOf(app)) }
            Frame(g) { Body(g) }
        }
    }

    @Composable abstract fun Body(g: Glimpse)

    /** 添加小组件的列表里看到的样子，用示例数据画。 */
    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val now = Clock.System.now()
        val g = glimpse(Snapshot.sample(Settings(), now), now, App.of(context).maker(), wordingOf(context)).let { Glimpse(it.board, it.face, it.wall, false, it.say) }
        provideContent { Frame(g) { Example(g) } }
    }

    @Composable open fun Example(g: Glimpse) = Body(g)

    companion object {
        val ACCOUNT = stringPreferencesKey("account")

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

        suspend fun refresh(context: Context) { OneWidget().updateAll(context); AheadWidget().updateAll(context); AllWidget().updateAll(context) }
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
    if (q == null) Column(box) {
        Header(a, p, room)
        Spacer(GlanceModifier.defaultWeight())
        Say(a.note, 13, p.text2)
        a.money?.let { Say(it, fit(it, 25, room, 15), p.text, FontWeight.Medium) }
        a.moneyFate?.let { Say(it, 13, p.worth(a)) }
    } else if (g.face == WidgetFace.LEFT) Column(box, Alignment.Vertical.CenterVertically, Alignment.Horizontal.CenterHorizontally) {
        val ring = minOf(size.width.value - 48, size.height.value - 68).coerceIn(48f, 120f).toInt()
        Ring(q.left, ring, ring / 13f, p, p.of(q.mood, a.faded)) { Say(q.percent, ring / 4, p.text, FontWeight.Medium, center = true) }
        Spacer(GlanceModifier.height(9.dp))
        Say(a.title, 14, p.text, FontWeight.Medium, center = true)
    } else Column(box) {
        Header(a, p, room)
        Spacer(GlanceModifier.defaultWeight())
        Say(q.lead, 13, p.text2)
        Say(q.hero, fit(q.hero, if (low) 22 else 25, room, 15), p.text, FontWeight.Medium)
        // 只有一行又写不下，就只写前半句，几点用完比换谁要紧
        val one = size.height <= 150.dp
        val tail = if (one && wide(q.tail, 13) > room) q.tail.substringBefore('，').substringBefore(", ") else q.tail
        Say(tail, 13, if (q.mood == Mood.OK || a.faded) p.text2 else p.of(q.mood, false), lines = if (one) 1 else 2)
    }
}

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
    val q = about.main!!
    Column(GlanceModifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 15.dp)) {
        Say(g.say[A.WIDGET_LEAD, "name" to about.title, "lead" to q.lead.down()], 13, p.text2)
        Say(q.hero, fit(q.hero, 26, size.width.value - 36, 18), p.text, FontWeight.Medium)
        Spacer(GlanceModifier.defaultWeight())
        // 一行 21，标题占去 52；放不下的不画半截
        val spare = size.height.value - 30 - 54
        val rows = (spare / 21).toInt().coerceIn(1, g.board.lanes.size)
        Axis(g, rows, hours = spare - rows * 21 > 30)
    }
}

/** 接下来 6 小时，一个账户一条线。放不下时先写中间会断的。 */
@Composable
private fun Axis(g: Glimpse, rows: Int, hours: Boolean) {
    val p = paint(g.wall)
    val across = LocalSize.current.width.value.toInt() - 36
    val label = if (across < 224) 76 else 92
    val busy = g.board.lanes.filter { it.stretches.size > 1 }
    val lanes = g.board.lanes.filter { it in busy.take(rows) || it in (g.board.lanes - busy.toSet()).take((rows - busy.size).coerceAtLeast(0)) }
    if (hours) Row(GlanceModifier.height(18.dp)) { Spacer(GlanceModifier.width(label.dp)); Hours(g.say[A.NOW], g.board.ticks, across - label, p) }
    Row(GlanceModifier.fillMaxWidth().semantics { contentDescription = g.board.lanes.joinToString { it.spoken } }, verticalAlignment = Alignment.CenterVertically) {
        Column(GlanceModifier.width(label.dp)) { lanes.forEach { Box(GlanceModifier.height(21.dp), Alignment.CenterStart) { Say(it.name, 12, p.text) } } }
        Lanes(lanes, g.board.ticks, across - label, 21, p)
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
    }
}

/** 中，“还剩多少”：几个圆环排一排。 */
@Composable
private fun Rings(g: Glimpse) {
    val p = paint(g.wall)
    val size = LocalSize.current
    val n = ((size.width.value - 20) / 92).toInt().coerceIn(1, 4)
    val ring = (size.height.value - 78).coerceIn(44f, 76f).toInt()
    Row(GlanceModifier.fillMaxSize().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        g.board.quotas.take(n).forEach { a ->
            val q = a.main!!
            Column(GlanceModifier.defaultWeight().opens(a.id), horizontalAlignment = Alignment.CenterHorizontally) {
                Ring(q.left, ring, ring / 14f, p, p.of(q.mood, a.faded)) { Say(q.percent, ring / 4, p.text, FontWeight.Medium, center = true) }
                Spacer(GlanceModifier.height(8.dp))
                Say(a.label ?: a.name, 13, p.text, FontWeight.Medium, center = true)
                Say(if (q.mood == Mood.OK || a.faded) q.title else q.fate, 12, if (q.mood == Mood.OK || a.faded) p.text2 else p.of(q.mood, false), center = true)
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
    val money = if (g.board.quotas.isEmpty()) emptyList() else g.board.money.take(3).filter { a -> left -= wide(a.label ?: a.name, 13) + wide(a.money!!, 13) + 24; left > -18 }
    val two = wide(g.board.head.detail, 13) > across
    val room = size.height.value - 32 - (if (two) 68 else 50) - (if (money.isEmpty()) 0 else 24)
    val rows = (room / 50).toInt().coerceAtLeast(0)
    // 窄的时候右边只留百分比，什么时候用完写到名字下面
    val narrow = size.width < 300.dp
    Column(GlanceModifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 16.dp)) {
        Say(g.board.head.rough, fit(g.board.head.rough, 17, across, 13), p.text, FontWeight.Medium)
        Say(g.board.head.detail, 13, p.text2, lines = if (two) 2 else 1)
        // 拉得够高就把时间线也画上，不留一大块空白
        val lanes = g.board.lanes.size
        if (lanes > 0 && room - minOf(rows, g.board.quotas.size) * 50 > lanes * 21 + 18 + 24) { Spacer(GlanceModifier.height(14.dp)); Axis(g, lanes, hours = true) }
        Spacer(GlanceModifier.defaultWeight())
        g.board.quotas.take(rows).forEach { a ->
            val q = a.main!!
            val right = maxOf(wide(q.percent, 19), if (narrow) 0f else wide(if (a.faded) q.resets else q.fate, 13))
            Row(GlanceModifier.fillMaxWidth().height(50.dp).opens(a.id), verticalAlignment = Alignment.CenterVertically) {
                Ring(q.left, 32, 2.6f, p, p.of(q.mood, a.faded)) { Glyph(a.glyph, 14, if (a.faded) p.text3 else p.text) }
                Spacer(GlanceModifier.width(13.dp))
                Column(GlanceModifier.defaultWeight()) {
                    Say(if (wide(a.title, 15) > across - 32 - 13 - 8 - right) a.short ?: a.title else a.title, 15, if (a.faded) p.text2 else p.text, FontWeight.Medium)
                    if (narrow) Fate(a, q, p) else Say(a.note, 13, p.text2)
                }
                Spacer(GlanceModifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Say(q.percent, 19, if (a.faded) p.text2 else p.text, FontWeight.Medium)
                    if (!narrow) Fate(a, q, p)
                }
            }
        }
        // 只查余额的，余额自己占一行
        if (g.board.quotas.isEmpty()) g.board.money.take(rows).forEach { a ->
            Row(GlanceModifier.fillMaxWidth().height(50.dp).opens(a.id), verticalAlignment = Alignment.CenterVertically) {
                Ring(null, 32, 2.6f, p, p.accent) { Glyph(a.glyph, 14, if (a.faded) p.text3 else p.text) }
                Spacer(GlanceModifier.width(13.dp))
                Say(a.title, 15, if (a.faded) p.text2 else p.text, FontWeight.Medium, GlanceModifier.defaultWeight())
                Spacer(GlanceModifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Say(a.money!!, 19, if (a.faded) p.text2 else p.text, FontWeight.Medium)
                    a.moneyFate?.let { Say(it, 13, p.worth(a)) }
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
                    Say(a.money!!, 13, if (a.moneyMood == Mood.OK) p.text else p.worth(a), FontWeight.Medium)
                }
            }
        }
    }
}

/** 余额下面那句的颜色：快花完了才变。 */
private fun Paint.worth(a: AccountView) = if (a.moneyMood == Mood.OK || a.faded) text2 else of(a.moneyMood, false)

@Composable
private fun Fate(a: AccountView, q: QuotaView, p: Paint) = Say(if (a.faded) q.resets else q.fate, 13, if (q.mood == Mood.OK || a.faded) p.text2 else p.of(q.mood, false))

class OneReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = OneWidget() }
class AheadReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = AheadWidget() }
class AllReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = AllWidget() }
