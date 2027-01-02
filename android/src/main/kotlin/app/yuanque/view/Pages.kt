package app.yuanque.view

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Immutable
import app.yuanque.words.A
import app.yuanque.data.Renewal
import app.yuanque.ui.Bar
import app.yuanque.ui.TrendLine
import app.yuanque.words.Tongue
import app.yuliang.words.W
import app.yuliang.words.Word
import kotlinx.datetime.LocalDate

/** 账户页多出来的东西。 */
@Immutable
data class AccountDetail(
    val trendTitle: String = "",
    /** 走势能看的几段：12 小时、7 天、30 天，和现在看的是第几段。 */
    val spans: List<String> = emptyList(), val span: Int = 0,
    val trend: TrendLine? = null,
    val marks: List<Mark> = emptyList(),
    val spoken: String = "",
    val alerts: Boolean = true,
    val shown: Boolean = true,
    /** 提醒总开关关了，单个账户的开关就不能动。 */
    val alertsAllowed: Boolean = true,
    /** 能不能盯到重置：快用完或者已经用完，而且知道几点重置。 */
    val watch: Watch? = null,
    /** 查余额的账户最近 7 天花了多少。 */
    val spent: String? = null,
    /** 手机自己查的账户，Key 只发给哪个网址。 */
    val host: String? = null,
    /** 网页登录的能用到哪天。 */
    val until: String? = null,
    /** 余额低于多少提醒：能选的几档，第一个是不设，和现在选的第几个。 */
    val floors: List<String> = emptyList(), val floor: Int = 0,
    val renewal: RenewalView = RenewalView(),
)

/** 套餐到期。[line] 写在账户页，[date] 和 [note] 写在填的那一页；没填的都是空的。 */
@Immutable
data class RenewalView(val set: Renewal? = null, val line: String = "", /** 已经过了，或者快到了。 */ val pressing: Boolean = false, /** 下一次是哪天。 */ val next: LocalDate? = null, val date: String = "", val note: String = "")

/** “盯到重置”按钮。 */
@Immutable
data class Watch(val on: Boolean, val note: String)

/** 桌边画面：远远看一眼就知道几点用完。 */
@Immutable
data class DeskView(
    /** 大字上面的话：MiniMax 能用到。没有要紧事时是空的。 */
    val lead: String = "",
    /** 大字：18:14、约 17 小时、都够用。 */
    val hero: String,
    /** 大字下面：还有 1 小时 36 分。 */
    val tail: String = "",
    /** 再往下的小字：18:48 重置，中间先换谁。 */
    val detail: String = "",
    val mood: Mood = Mood.OK,
    /** 说的那个额度还剩百分之几，画横条用。 */
    val left: Int? = null,
    /** 下面排一排的几个账户。 */
    val rest: List<AccountView> = emptyList(),
    val read: String = "",
    /** 夜里调暗。 */
    val night: Boolean = false,
)

enum class Range(val title: Word) { TODAY(W.USAGE_TODAY), WEEK(W.USAGE_WEEK), MONTH(W.USAGE_MONTH) }

@Immutable
data class UsageView(
    val range: Range,
    /** 电脑没报过 token 数时是空的，只显示额度的走势。 */
    val total: String? = null,
    val totalTitle: String = "",
    val totalNote: String = "",
    val bars: List<Bar> = emptyList(),
    val top: Long = 1,
    val topText: String = "",
    val names: List<String> = emptyList(),
    val barsSpoken: String = "",
    val trendTitle: String = "",
    val trends: List<TrendLine> = emptyList(),
    val marks: List<Mark> = emptyList(),
    val trendSpoken: String = "",
    val ranOut: String = "",
    val ranOutNote: String? = null,
    val busiest: String? = null,
    val busiestNote: String? = null,
    /** 这段时间每个查余额的账户花了多少。 */
    val spent: List<Pair<String, String>> = emptyList(),
    val spentNote: String? = null,
    /** 没有额度窗口的账户不说用完过几次。 */
    val metered: Boolean = true,
    /** 有走势可以导出。 */
    val exports: Boolean = false,
)

/** “添加账户”里手机能直接查的服务。 */
@Immutable
data class Service(
    val id: String, val name: String, val note: String?, @DrawableRes val glyph: Int, val added: Int,
    /** 分在哪一组，和搜索时也认的别的叫法。 */
    val group: String, val also: String,
    /** 第一步：去哪里新建 Key，和要注意什么。 */
    val step: String, val stepNote: String,
    /** 填错了最常见的原因写在下面。 */
    val help: String? = null,
    /** 要用户自己选的：国内版还是国际版，或者是哪一档套餐。空的就是不用选。 */
    val choices: List<String> = emptyList(), val choiceTitle: String = "",
    /** 新建 Key 的网页，和 [choices] 一一对应；不用选的只有一个。 */
    val pages: List<String> = emptyList(),
    /** “打开 GitHub”里的名字，多数就是服务的名字。 */
    val site: String = name,
    /** 要填的东西叫什么，和空着时写什么。 */
    val secret: String = "Key", val paste: String,
    /** Key 只发给谁，写出域名，和 [choices] 一一对应。 */
    val hosts: List<String>,
    /** 接口不是官方公开的，要先说清楚。 */
    val caution: String? = null,
    /** 网址要用户自己填的中转站。 */
    val own: Boolean = false,
    /** 这个 Key 也能花余额，不是只读的。 */
    val spends: Boolean = false,
    /** 用官方网页登录的，不填 Key。 */
    val login: LoginView? = null,
) {
    fun matches(text: String): Boolean = text.trim().lowercase().split(' ').filter { it.isNotEmpty() }.let { words -> words.all { it in "$name $also".lowercase() } || words.joinToString("") in "$name $also".lowercase().replace(" ", "") }
}

/** 登录页在哪个域名，一次登录用多少天。 */
@Immutable
data class LoginView(val host: String, val days: Long)

/** 手机没有官方办法查的服务：说清为什么，给官方用量页的网址。 */
@Immutable
data class Official(val id: String, val name: String, @DrawableRes val glyph: Int, val why: String, val page: String, val also: String = "") {
    fun matches(text: String): Boolean = text.trim().lowercase() in "$name $also".lowercase()
}

/** 连着的一台电脑或者后端。 */
@Immutable
data class EndpointView(
    val id: String,
    val name: String,
    /** Windows，1 分钟前更新。 */
    val note: String,
    val server: Boolean,
    val address: String,
    val problem: String? = null,
    /** 后端后面的几台电脑，和各自上次有动静的时间。 */
    val devices: List<Pair<String, String>> = emptyList(),
    val fix: Fix = Fix.RETRY,
) {
    /** 出了问题能做什么：再试一次、重新扫码，或者给局域网权限。 */
    enum class Fix { RETRY, RESCAN, ALLOW }
}

enum class Look(val title: Word) { SYSTEM(W.SETTINGS_THEME_SYSTEM), LIGHT(W.SETTINGS_THEME_LIGHT), DARK(W.SETTINGS_THEME_DARK) }

enum class WidgetFace(val title: Word) { TIME(A.FACE_TIME), LEFT(A.FACE_LEFT), TODAY(A.FACE_TODAY) }

@Immutable
data class SettingsView(
    val alerts: Boolean = true,
    val back: Boolean = true,
    val look: Look = Look.SYSTEM,
    val wallpaper: Boolean = true,
    val face: WidgetFace = WidgetFace.TIME,
    val endpoints: List<EndpointView> = emptyList(),
    val language: Tongue = Tongue.SYSTEM,
    val version: String = "",
    /** 系统里把圆缺的通知关了。 */
    val blocked: Boolean = false,
    /** 系统会为了省电推迟后台刷新。 */
    val napping: Boolean = false,
    val rules: AlertRules = AlertRules(),
    /** 每周、每月的额度只分给周一到周五。 */
    val workdays: Boolean = false,
    /** 打开要验指纹；[secure] 是手机自己设了锁屏密码，没设就没法验。 */
    val lock: Boolean = false,
    val secure: Boolean = true,
    val veil: Boolean = false,
    val news: Boolean = true,
    /** 能放进备份的账户有几个，和有没有带不走的。 */
    val packable: Int = 0,
    val leaves: Boolean = false,
)

/** 提醒那一页。 */
@Immutable
data class AlertRules(
    /** 剩多少时先提醒一次，和能选的几档。第一个是不用。 */
    val line: Int = 0, val lines: List<String> = emptyList(),
    val spare: Boolean = true, val today: Boolean = false, val money: Boolean = true,
    val quiet: Boolean = false,
    /** 夜里从几点到几点，和能选的。 */
    val from: Int = 0, val froms: List<String> = emptyList(),
    val to: Int = 0, val tos: List<String> = emptyList(),
    /** 设置页上的一句：开着 4 种，夜里不打扰。 */
    val brief: String = "",
)

/** 联网记录那一页。 */
@Immutable
data class LogView(
    /** 今天连了 96 次，2 次没成。 */
    val title: String = "",
    val hosts: List<Host> = emptyList(),
    /** 最近的几十次，新的在前。 */
    val recent: List<Row> = emptyList(),
) {
    @Immutable data class Host(val host: String, /** 是哪家服务，或者哪台电脑。 */ val name: String, val note: String)
    @Immutable data class Row(val time: String, val host: String, val result: String, val fine: Boolean)
}
