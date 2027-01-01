package app.yuliang.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlin.random.Random
import kotlin.time.Instant

/** 现在为什么读不到。能读到时没有这一项。 */
@Serializable(TroubleSerializer::class)
enum class Trouble {
    /** Claude Code 正在用别家的供应商，订阅额度问不到，额度没有丢。 */
    OTHER_PROVIDER,
    SIGNED_OUT,
    NOT_INSTALLED,
    TOO_OLD,
    BAD_KEY,
    /** 登录的账号没有订阅套餐，按量付费。 */
    NO_PLAN,
    FAILED;

    /** 在别的设备上看时该怎么说。[computer] 是出问题的那台电脑，不知道就说“电脑”。 */
    fun elsewhere(computer: String?): String {
        val there = computer?.let { "“$it”" } ?: "电脑"
        return when (this) {
            OTHER_PROVIDER -> "在${there}上切回官方登录就恢复"
            SIGNED_OUT -> "要在${there}上重新登录"
            NOT_INSTALLED -> "要在${there}上装好"
            TOO_OLD -> "要在${there}上更新"
            BAD_KEY -> "要在${there}上换一个 Key"
            NO_PLAN -> "这个账号没有订阅额度"
            FAILED -> "暂时读不到，会自动再试"
        }
    }
}

/** 更新的版本可能会多出几种原因，认不出的当成“其他原因”，不能因此丢掉整个账户。 */
internal object TroubleSerializer : KSerializer<Trouble> {
    override val descriptor = PrimitiveSerialDescriptor("Trouble", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: Trouble) = encoder.encodeString(value.name)
    override fun deserialize(decoder: Decoder): Trouble = decoder.decodeString().let { text -> Trouble.entries.firstOrNull { it.name == text } ?: Trouble.FAILED }
}

/**
 * 一台电脑上跟踪的一个账户，见 docs/同步.md 的 accounts。
 * [id] 是第一次跟踪时随机生成的，以后不变；改名只换 [name]，历史自然跟着走。
 * [from] 是哪台电脑，只在从别处拿来时有。
 */
@Serializable
data class Tracked(
    val id: String,
    val provider: Provider,
    val name: String? = null,
    val plan: String? = null,
    val trouble: Trouble? = null,
    val from: String? = null,
) {
    val account: Account get() = Account(provider, name)

    companion object {
        private const val LETTERS = "abcdefghijklmnopqrstuvwxyz0123456789"

        fun newId(random: Random = Random.Default): String = CharArray(10) { LETTERS[random.nextInt(LETTERS.length)] }.concatToString()

        /** 名字去掉两头的空格，空的当没起。 */
        fun clean(name: String): String? = name.trim().ifEmpty { null }

        /** 名字能不能用。返回 null 表示可以，[others] 是同一家的其他名字。 */
        fun problemWith(name: String, others: List<String?>): String? = clean(name).let {
            when {
                it != null && it.length > 12 -> "名字最多 12 个字"
                it != null && it in others -> "已经有一个叫“$it”的了"
                else -> null
            }
        }
    }
}

/** 存盘和同步用的读数：只写账户的编号，服务和名字在账户名单里。 */
@Serializable
data class TrackedReading(
    /** 账户的编号。 */
    val account: String,
    val window: WindowKind,
    val observedAt: Instant,
    val source: Source,
    val usedPercent: Double? = null,
    val used: Double? = null,
    val limit: Double? = null,
    val balance: Double? = null,
    val unit: String? = null,
    val resetsAt: Instant? = null,
) {
    constructor(id: String, r: Reading) : this(id, r.window, r.observedAt, r.source, r.usedPercent, r.used, r.limit, r.balance, r.unit, r.resetsAt)

    fun of(provider: Provider) = Reading(provider, window, observedAt, source, usedPercent, used, limit, balance, unit, resetsAt)
}

@Serializable
data class TrackedSpend(val account: String, val hour: Instant, val tokens: Long)

@Serializable
data class TrackedRanOut(val account: String, val window: WindowKind, val at: Instant, val resetsAt: Instant? = null)

object EachTracked : EachSerializer<Tracked>(Tracked.serializer())
object EachTrackedReading : EachSerializer<TrackedReading>(TrackedReading.serializer())
object EachTrackedSpend : EachSerializer<TrackedSpend>(TrackedSpend.serializer())
object EachTrackedRanOut : EachSerializer<TrackedRanOut>(TrackedRanOut.serializer())
