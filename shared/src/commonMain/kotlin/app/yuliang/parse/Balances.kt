package app.yuliang.parse

import app.yuliang.model.Provider
import app.yuliang.model.Reading
import app.yuliang.model.Source
import app.yuliang.model.WindowKind
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlin.time.Instant

/** 两家按量付费服务的官方余额接口。 */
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

    private fun reading(provider: Provider, amount: Double, unit: String, at: Instant) =
        Reading(provider, WindowKind.BALANCE, at, Source.OFFICIAL_API, balance = amount, unit = unit)
}
