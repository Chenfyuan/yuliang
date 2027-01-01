package app.yuliang.parse

import app.yuliang.model.WindowKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlin.time.Instant

/** 各家格式随时会加字段、改类型，解析一律宽容：认不出就当没有，不抛异常。 */
internal val lenient = Json { ignoreUnknownKeys = true; isLenient = true }

internal fun parseObject(text: String): JsonObject? =
    runCatching { lenient.parseToJsonElement(text) as? JsonObject }.getOrNull()

internal fun JsonObject?.obj(key: String): JsonObject? = this?.get(key) as? JsonObject
internal fun JsonObject?.str(key: String): String? = (this?.get(key) as? JsonPrimitive)?.contentOrNull
internal fun JsonObject?.num(key: String): Double? = (this?.get(key) as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() }
internal fun JsonObject?.seconds(key: String): Instant? =
    num(key)?.takeIf { it > 0 }?.let { Instant.fromEpochSeconds(it.toLong()) }

/** 窗口长度是各家自己报的，套餐会变，所以按分钟数归类，不按字段名猜。 */
internal fun windowOf(minutes: Long?): WindowKind? = when (minutes) {
    null -> null
    in 1L..360L -> WindowKind.FIVE_HOUR
    in 9_000L..11_000L -> WindowKind.WEEK
    in 39_000L..46_000L -> WindowKind.MONTH
    else -> null
}
