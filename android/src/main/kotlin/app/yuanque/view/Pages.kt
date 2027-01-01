package app.yuanque.view

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Immutable
import app.yuanque.words.A
import app.yuanque.ui.Bar
import app.yuanque.ui.TrendLine
import app.yuanque.words.Tongue
import app.yuliang.words.W
import app.yuliang.words.Word

/** 账户页多出来的东西。 */
@Immutable
data class AccountDetail(
    val trendTitle: String = "",
    val trend: TrendLine? = null,
    val marks: List<Mark> = emptyList(),
    val spoken: String = "",
    val alerts: Boolean = true,
    val shown: Boolean = true,
    /** 提醒总开关关了，单个账户的开关就不能动。 */
    val alertsAllowed: Boolean = true,
    /** 能不能盯到重置：快用完或者已经用完，而且知道几点重置。 */
    val watch: Watch? = null,
)

/** “盯到重置”按钮。 */
@Immutable
data class Watch(val on: Boolean, val note: String)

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
)

/** “添加账户”里能填 Key 直接查的服务。 */
@Immutable
data class Service(
    val id: String, val name: String, val note: String, @DrawableRes val glyph: Int, val added: Int, val help: String,
    /** 分国内版和国际版，要让用户自己选。空的就是不分。 */
    val regions: List<String> = emptyList(),
)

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

enum class WidgetFace(val title: Word) { TIME(A.FACE_TIME), LEFT(A.FACE_LEFT) }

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
)
