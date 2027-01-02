package app.yuanque.view

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Immutable

/** 界面要显示的东西，都已经算好、写成了字。App、小组件、通知和快捷设置看的是同一份。 */
@Immutable
data class Board(
    val head: Head,
    val lanes: List<Lane> = emptyList(),
    val ticks: List<Mark> = emptyList(),
    /** 概览里列的账户，已经排好先后。 */
    val accounts: List<AccountView> = emptyList(),
    /** 概览里藏起来的账户，在“添加账户”里还能找到。 */
    val hidden: List<AccountView> = emptyList(),
    val notice: Notice? = null,
    val sample: Boolean = false,
    /** 这些数字是几点读的，小组件用。几个账户不是同一刻读的，写最早的那个。 */
    val read: String = "",
) {
    val all: List<AccountView> get() = accounts + hidden
    val quotas: List<AccountView> get() = accounts.filter { it.quotas.isNotEmpty() }
    val money: List<AccountView> get() = accounts.filter { it.money != null }

    /** 单独占一张大卡片的那家：快用完、用完了的，或者只有这一家。都够用时是空的，大卡片上写一句总的。 */
    val star: AccountView? get() = head.account?.let { id -> accounts.firstOrNull { it.id == id } }?.takeIf { it.mood != Mood.OK && !it.faded || accounts.size == 1 }

    fun account(id: String): AccountView? = all.firstOrNull { it.id == id }
}

/** 一句话结论。[first] 和 [second] 是标题的两行，[detail] 是下面的小字。 */
@Immutable
data class Head(
    val first: String,
    val second: String? = null,
    val detail: String,
    /** 说的是哪个账户。 */
    val account: String? = null,
    /** 给快捷设置和通知用的短句，比如“还能用 1 小时 2 分”。 */
    val brief: String = second ?: first,
    /** 小组件用的整句。后台一刻钟才更新一次，所以时间写约数。 */
    val rough: String = if (second == null) first else "$first $second",
)

enum class Mood { OK, LOW, OUT }

@Immutable
data class AccountView(
    /** 服务和账户名拼成的身份，通知、小组件和导航都靠它找人。 */
    val id: String,
    /** Claude Code。 */
    val name: String,
    /** 用户给这个账户起的名字，比如“公司”。没起就是空的。 */
    val label: String? = null,
    /** 地方窄时写的短名：Claude · 公司。 */
    val short: String? = null,
    @DrawableRes val glyph: Int,
    val plan: String? = null,
    /** 最先卡住你的排在最前面。 */
    val quotas: List<QuotaView> = emptyList(),
    val money: String? = null,
    /** [money] 是遮住的。 */
    val veiled: Boolean = false,
    /** 余额下面的短句：约 12 天。记得不够久、没怎么花的是空的。 */
    val moneyFate: String? = null,
    /** 账户页和概览里的全句：照最近 7 天的花法，还能用约 12 天。 */
    val moneyStory: String = "",
    val moneyMood: Mood = Mood.OK,
    /** 名字下面那行：每周剩 61%、余额、13:36 读到的。 */
    val note: String = "",
    /** 数字旧了或者问不到，整行变淡。 */
    val faded: Boolean = false,
    /** 数据从哪来：书房电脑，1 分钟前更新。 */
    val from: String = "",
    /** 只写是哪台电脑。 */
    val origin: String = "",
    val trouble: Notice? = null,
    /** 手机自己拿 Key 查的余额。 */
    val keyed: Boolean = false,
    /** Key 不能用了，要换一个。 */
    val dead: Boolean = false,
    /** 填的是只读令牌，不是 Key。 */
    val token: Boolean = false,
    /** 用网页登录的，不填 Key。 */
    val login: Boolean = false,
    /** 登录快到期了，要提醒一声。 */
    val ending: Notice? = null,
    /** 每周、每月的额度分到今天的那一份。 */
    val today: TodayView? = null,
    /** 几点读的：16:36 读到。 */
    val read: String = "",
    /** 读不到的原因，只写几个字：Key 不能用了。好好的是空的。 */
    val why: String? = null,
    /** 余额最近 7 天怎么变的，画在卡片里。记得还不够的是空的。 */
    val spark: List<Pair<Float, Float>> = emptyList(),
    /** 套餐快到期了：3 天后续费。还早的、没填的是空的。 */
    val due: String? = null,
) {
    val title: String get() = if (label == null) name else "$name · $label"
    val main: QuotaView? get() = quotas.firstOrNull()

    /** 整张卡片的颜色：快用完、用完了、Key 不能用了才变。 */
    val mood: Mood get() = if (dead) Mood.OUT else if (faded) Mood.OK else if (money != null) moneyMood else main?.mood ?: Mood.OK

    /** 卡片最下面那行：几点用完、几点重置；读不到的写原因，或者上次是几点读的。 */
    val foot: String get() = why ?: if (faded) note else if (money != null) moneyFate ?: note else main?.fate ?: note
}

@Immutable
data class QuotaView(
    /** 5 小时额度。 */
    val title: String,
    /** 还剩百分之几，不知道是 null。 */
    val left: Int?,
    /** 22%，不知道就写“未知”。 */
    val percent: String,
    val mood: Mood = Mood.OK,
    /** 数字下面的短句：17:40 用完、周一 21:17 重置。 */
    val fate: String = "",
    /** 账户页里的全句：17:40 用完，18:03 重置。 */
    val story: String = fate,
    val resets: String = "",
    /** 小组件的大字：约 1 小时、周一 21:17。 */
    val hero: String = "",
    /** 小组件大字上面的话：还能用、撑得到重置。 */
    val lead: String = "",
    /** 小组件大字下面的话：17:40 用完、每周额度剩 64%。 */
    val tail: String = "",
) {
}

/** 今天的份额。 */
@Immutable
data class TodayView(
    /** 今天还能放开用、今天的份额。 */
    val title: String,
    /** 8%、用完了、周末不分。 */
    val value: String,
    /** 每周额度分到今天是 14%，已经用了 6%。 */
    val story: String,
    /** 今天这一份还剩百分之几，画横条用。不分的日子是空的。 */
    val left: Int?,
    val mood: Mood,
    /** 概览里名字下面那行用的短句：今天可用 8%。不分的日子是空的。 */
    val brief: String?,
    /** 小组件里大字下面的话：每周剩 61%。 */
    val tail: String,
)

@Immutable
data class Notice(val title: String, val body: String)

/** 时间线里的一条，位置是 0 到 1。 */
@Immutable
data class Lane(val name: String, val stretches: List<Stretch>, val spoken: String, /** 是哪个账户。 */ val id: String = "")

@Immutable
data class Stretch(val from: Float, val to: Float, val kind: Kind) {
    enum class Kind { FREE, TIGHT, GONE }
}

@Immutable
data class Mark(val at: Float, val text: String)
