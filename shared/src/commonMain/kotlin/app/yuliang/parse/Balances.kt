package app.yuliang.parse

import app.yuliang.model.Provider
import app.yuliang.model.Reading
import app.yuliang.model.Source
import app.yuliang.model.Trouble
import app.yuliang.model.WindowKind
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlin.time.Instant

/** 哪一边的账号。两边的账号和 Key 互相不通，让用户自己选，不拿同一个 Key 两边都试。 */
enum class Region(val label: String) { CHINA("国内版"), GLOBAL("国际版") }

/** 用 Key 查的几家官方接口。字段对不上就当没有，不猜。 */
object Balances {
    /** GET https://openrouter.ai/api/v1/key。Key 没设上限时 limit_remaining 是 null，这时没有余额可显示。 */
    fun parseOpenRouter(json: String, observedAt: Instant): List<Reading> {
        val left = parseObject(json).obj("data").num("limit_remaining") ?: return emptyList()
        return listOf(reading(Provider.OPENROUTER, left, "USD", observedAt))
    }

    /** GET https://api.deepseek.com/user/balance，可能同时有人民币和美元两个钱包。 */
    fun parseDeepSeek(json: String, observedAt: Instant): List<Reading> {
        val wallets = parseObject(json)?.get("balance_infos") as? JsonArray ?: return emptyList()
        val all = wallets.filterIsInstance<JsonObject>().mapNotNull { w ->
            val total = w.num("total_balance") ?: return@mapNotNull null
            reading(Provider.DEEPSEEK, total, w.str("currency") ?: "CNY", observedAt)
        }
        return all.filter { it.balance != 0.0 }.ifEmpty { all.take(1) }
    }

    /** GET /v1/users/me/balance。余额可能是 0 或负数，照实给。 */
    fun parseMoonshot(json: String, region: Region, observedAt: Instant): List<Reading> {
        val root = parseObject(json)
        if (root.num("code") != 0.0) return emptyList()
        val left = root.obj("data").num("available_balance") ?: return emptyList()
        return listOf(reading(Provider.MOONSHOT, left, region.currency, observedAt))
    }

    /** GET /v1/user/info。返回里可能有名字和邮箱，只取余额。说明里没写单位，照两边的标价推的。 */
    fun parseSiliconFlow(json: String, region: Region, observedAt: Instant): List<Reading> {
        val root = parseObject(json)
        if (root.num("code") != 20000.0) return emptyList()
        val left = root.obj("data").num("totalBalance") ?: return emptyList()
        return listOf(reading(Provider.SILICONFLOW, left, region.currency, observedAt))
    }

    /** GET /backend/account/token_plan/remains_percent。百分比是已用的，总数不一定是 100。 */
    fun parseMiniMax(json: String, observedAt: Instant): List<Reading> {
        val plans = (parseObject(json)?.get("model_remains") as? JsonArray)?.filterIsInstance<JsonObject>() ?: return emptyList()
        val plan = plans.firstOrNull { it.str("model_name") == "general" } ?: plans.singleOrNull() ?: return emptyList()
        fun window(kind: WindowKind, name: String, end: String): Reading? {
            val used = when (plan.num("current_${name}_status")?.toInt()) {
                1 -> {
                    val total = plan.num("current_${name}_total_percent")?.takeIf { it > 0 } ?: return null
                    (plan.num("current_${name}_used_percent") ?: return null) / total * 100
                }
                2 -> 100.0
                else -> return null // 3 是不限量，没有额度可显示
            }
            val reset = plan.num(end)?.takeIf { it > 0 }?.let { Instant.fromEpochMilliseconds(it.toLong()) }
            return Reading(Provider.MINIMAX, kind, observedAt, Source.OFFICIAL_API, usedPercent = used.coerceIn(0.0, 100.0), resetsAt = reset)
        }
        return listOfNotNull(window(WindowKind.FIVE_HOUR, "interval", "end_time"), window(WindowKind.WEEK, "weekly", "weekly_end_time"))
    }

    /** MiniMax 出错时也回 200，要看里面的代码。返回 null 表示没出错。 */
    fun troubleOfMiniMax(json: String): Trouble? = when (parseObject(json).obj("base_resp").num("status_code")?.toInt()) {
        0 -> null
        1003, 1016 -> Trouble.BAD_KEY
        else -> Trouble.FAILED
    }

    private val Region.currency get() = if (this == Region.CHINA) "CNY" else "USD"

    private fun reading(provider: Provider, amount: Double, unit: String, at: Instant) =
        Reading(provider, WindowKind.BALANCE, at, Source.OFFICIAL_API, balance = amount, unit = unit)
}
