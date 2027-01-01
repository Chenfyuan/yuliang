package app.yuliang.net

import app.yuliang.model.BookData
import app.yuliang.model.EachSerializer
import app.yuliang.model.EachTracked
import app.yuliang.model.EachTrackedRanOut
import app.yuliang.model.EachTrackedReading
import app.yuliang.model.EachTrackedSpend
import app.yuliang.model.Reading
import app.yuliang.model.Tracked
import app.yuliang.model.TrackedRanOut
import app.yuliang.model.TrackedReading
import app.yuliang.model.TrackedSpend
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Instant

object EachReading : EachSerializer<Reading>(Reading.serializer())

// ---- v1：只有默认账户的读数 ----

/** 电脑推给后端的内容：只有数字，没有登录令牌、会话内容或文件路径。 */
@Serializable
data class PushRequest(@Serializable(EachReading::class) val readings: List<Reading>)

@Serializable
data class PushResponse(val accepted: Int)

// ---- v2：见 docs/同步.md。账户有编号，读数、用量和用完过只写编号 ----

/** [os] 是 windows、mac、linux、android、ios、server 之一。 */
@Serializable
data class DeviceInfo(val name: String, val os: String, val seenAt: Instant? = null)

/** GET /v2/state 的回答。[cursor] 下次原样带上，只拿之后变过的。 */
@Serializable
data class StateReply(
    val name: String,
    val os: String,
    val cursor: String? = null,
    val devices: List<DeviceInfo> = emptyList(),
    @Serializable(EachTracked::class) val accounts: List<Tracked> = emptyList(),
    @Serializable(EachTrackedReading::class) val readings: List<TrackedReading> = emptyList(),
    @Serializable(EachTrackedSpend::class) val usage: List<TrackedSpend> = emptyList(),
    @Serializable(EachTrackedRanOut::class) val ranOut: List<TrackedRanOut> = emptyList(),
) {
    val data: BookData get() = BookData(accounts, readings, usage, ranOut)
}

/** POST /v2/push。[accounts] 是这台电脑现在跟踪的全部账户，其余三项只发新的或变过的。 */
@Serializable
data class StatePush(
    val device: DeviceInfo,
    @Serializable(EachTracked::class) val accounts: List<Tracked>,
    @Serializable(EachTrackedReading::class) val readings: List<TrackedReading> = emptyList(),
    @Serializable(EachTrackedSpend::class) val usage: List<TrackedSpend> = emptyList(),
    @Serializable(EachTrackedRanOut::class) val ranOut: List<TrackedRanOut> = emptyList(),
)

/** POST /v2/pair 的回答。 */
@Serializable
data class PairCode(val code: String, val expiresAt: Instant)

@Serializable
data class ClaimRequest(val code: String, val name: String, val os: String)

/** 令牌只在这里出现一次。 */
@Serializable
data class ClaimReply(
    val token: String,
    /** phone 只能拿数据，computer 还能推。 */
    @SerialName("for") val role: String = "phone",
)
