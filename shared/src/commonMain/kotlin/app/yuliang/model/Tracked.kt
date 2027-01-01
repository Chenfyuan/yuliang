package app.yuliang.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlin.random.Random
import kotlin.time.Instant

/** 现在为什么读不到。能读到时没有这一项。在别的设备上怎么说，见 [app.yuliang.words.Wording.troubleThere]。 */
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
    FAILED,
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

        /** 名字能不能用，返回 null 表示可以。[others] 是同一家的其他名字；[first] 是这家的第一个账户，可以不起名字。 */
        fun problemWith(name: String, others: List<String?>, first: Boolean = false): NameProblem? = clean(name).let {
            when {
                it == null -> if (first) null else NameProblem.NEEDED
                it.length > 12 -> NameProblem.TOO_LONG
                it in others -> NameProblem.TAKEN
                else -> null
            }
        }
    }
}

/** [NEEDED] 是再加的账户必须起名字。 */
enum class NameProblem { NEEDED, TOO_LONG, TAKEN }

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
