package app.yuliang.parse

import app.yuliang.model.Provider
import app.yuliang.model.Reading
import app.yuliang.model.Source
import app.yuliang.model.Trouble
import app.yuliang.model.WindowKind
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** 哪一边的账号。两边的账号和 Key 互相不通，让用户自己选，不拿同一个 Key 两边都试。 */
enum class Region(val label: String) { CHINA("国内版"), GLOBAL("国际版") }

/** 用 Key 查的几家接口。字段对不上就当没有，不猜。 */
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

    /**
     * GET /api/monitor/usage/quota/limit。官方没有公开说明，只有他们自己装在 Claude Code 里的查询插件在用（github.com/zai-org/zai-coding-plugins）。
     * 新套餐的类型叫 CREDIT_LIMIT，旧的叫 TOKENS_LIMIT。TIME_LIMIT 是每月的联网工具次数，不是模型额度，不读。
     */
    fun parseGlm(json: String, observedAt: Instant): List<Reading> {
        val rows = (parseObject(json).obj("data")?.get("limits") as? JsonArray)?.filterIsInstance<JsonObject>() ?: return emptyList()
        return rows.mapNotNull { row ->
            if (row.str("type") != "CREDIT_LIMIT" && row.str("type") != "TOKENS_LIMIT") return@mapNotNull null
            val kind = when (row.num("unit")?.toInt()) { 3 -> WindowKind.FIVE_HOUR; 6 -> WindowKind.WEEK; else -> return@mapNotNull null }
            val used = row.num("percentage") ?: return@mapNotNull null
            plan(Provider.GLM, kind, used, row.num("nextResetTime")?.takeIf { it > 0 }?.let { Instant.fromEpochMilliseconds(it.toLong()) }, observedAt)
        }.distinctBy { it.window }
    }

    /** 智谱出错时多半也回 200，要看里面的代码。没有订阅和团队版套餐回的都是空的名单。返回 null 表示没出错。 */
    fun troubleOfGlm(json: String): Trouble? {
        val root = parseObject(json)
        return when (root.num("code")?.toInt()) {
            200 -> if ((root.obj("data")?.get("limits") as? JsonArray)?.isEmpty() == true) Trouble.NO_PLAN else null
            401, 1000, 1001, 1002, 1003 -> Trouble.BAD_KEY
            else -> Trouble.FAILED
        }
    }

    /**
     * GET /coding/v1/usages。官方没有公开说明，只有他们自己的开源程序在用（github.com/MoonshotAI/kimi-code）。
     * 现在回的是 usages 里的已用比例，旧的次数还留在 usage（每周）和 limits（5 小时）里。
     * 两边说同一个窗口、数字却不一样时，信用得多的那个：见过比例是 0、其实已经用完的。
     */
    fun parseKimiCode(json: String, observedAt: Instant): List<Reading> {
        val root = parseObject(json) ?: return emptyList()
        fun JsonObject.reset(): Instant? = (str("resetTime") ?: str("reset_time"))?.let { runCatching { Instant.parse(it) }.getOrNull() }
        fun ratio(kind: WindowKind, vararg names: String): Reading? = names.firstNotNullOfOrNull { root.obj("usages").obj(it) }?.let { one ->
            plan(Provider.KIMI_CODE, kind, (one.num("used_ratio") ?: return null) * 100, one.reset(), observedAt)
        }
        fun counts(kind: WindowKind, one: JsonObject?): Reading? {
            val limit = one.num("limit")?.takeIf { it > 0 } ?: return null
            val used = one.num("used") ?: one.num("remaining")?.let { limit - it } ?: return null
            return plan(Provider.KIMI_CODE, kind, used / limit * 100, one?.reset(), observedAt)
        }
        val burst = (root["limits"] as? JsonArray)?.filterIsInstance<JsonObject>()?.firstOrNull { it.obj("window").num("duration") == 300.0 && it.obj("window").str("timeUnit") == "TIME_UNIT_MINUTE" }
        fun pick(now: Reading?, old: Reading?): Reading? {
            if (now == null || old == null) return now ?: old
            val same = now.resetsAt == null || old.resetsAt == null || (now.resetsAt - old.resetsAt).absoluteValue < 2.minutes
            return if (same && old.usedPercent!! > now.usedPercent!!) old else now
        }
        return listOfNotNull(
            pick(ratio(WindowKind.FIVE_HOUR, "limit_5h"), counts(WindowKind.FIVE_HOUR, burst.obj("detail"))),
            pick(ratio(WindowKind.WEEK, "limit_7d", "limit_week"), counts(WindowKind.WEEK, root.obj("usage"))),
            ratio(WindowKind.MONTH, "limit_month_total"),
        )
    }

    /**
     * GET /v1/platform/token_plan，官方说明：mimo.mi.com/docs/zh-CN/api/asset/credits-get。
     * 一期可能是一个月，也可能是一年，都记成 [WindowKind.MONTH]，显示时叫“套餐额度”。时间是 UTC，写成“2027-09-21 23:59:59”。
     */
    fun parseMimo(json: String, observedAt: Instant): List<Reading> {
        val root = parseObject(json)
        val limit = root.obj("quota").num("total_credits")?.takeIf { it > 0 } ?: return emptyList()
        val used = root.obj("quota").num("used_credits") ?: return emptyList()
        val end = root.obj("period").str("end_at")?.let { runCatching { Instant.parse(it.replace(' ', 'T') + "Z") }.getOrNull() }
        return listOf(Reading(Provider.MIMO, WindowKind.MONTH, observedAt, Source.OFFICIAL_API, used = used, limit = limit, unit = "credits", resetsAt = end))
    }

    /**
     * GET https://ollama.com/api/balance，官方说明：docs.ollama.com/api/balance。给的都是剩余。
     * 现在的套餐每月含一笔美元，老套餐是会话（几个小时）和每周的百分比，两种不会同时有。另外买的余额不算进来。
     */
    fun parseOllama(json: String, observedAt: Instant): List<Reading> {
        val included = parseObject(json).obj("included")
        fun old(kind: WindowKind, name: String): Reading? = included.obj(name).let { one -> one.num("remaining_percent")?.let { plan(Provider.OLLAMA, kind, 100 - it, one.time("resets_at"), observedAt) } }
        val total = included.num("allowance_usd")?.takeIf { it > 0 }
        val left = included.num("balance_usd")
        if (total != null && left != null) return listOf(Reading(Provider.OLLAMA, WindowKind.MONTH, observedAt, Source.OFFICIAL_API, used = (total - left).coerceAtLeast(0.0), limit = total, unit = "USD", resetsAt = included.obj("period").time("until")))
        return listOfNotNull(old(WindowKind.FIVE_HOUR, "session"), old(WindowKind.WEEK, "weekly"))
    }

    /**
     * GET /api/management/v1/subscription/usage，官方说明：docs.nano-gpt.com/api-reference/management-api。
     * 只读每周的输入 token，它才是套餐的额度；每天的和图片的是另外的限制。percentUsed 是 0 到 1，可能超过 1。degraded 是这会儿读不到，不能当成没用。
     */
    fun parseNanoGpt(json: String, observedAt: Instant): List<Reading> {
        val week = parseObject(json).obj("weeklyInputTokens") ?: return emptyList()
        if (week.str("degraded") == "true") return emptyList()
        val used = week.num("percentUsed") ?: return emptyList()
        return listOf(plan(Provider.NANO_GPT, WindowKind.WEEK, used * 100, week.num("resetAt")?.takeIf { it > 0 }?.let { Instant.fromEpochMilliseconds(it.toLong()) }, observedAt))
    }

    /** NanoGPT 的账号没有订阅，或者订阅停了。 */
    fun isNanoGptIdle(json: String): Boolean = parseObject(json).let { it.str("state") == "inactive" || it.str("active") == "false" }

    /**
     * GET {网站}/api/usage/token，官方说明：doc.newapi.pro/en/api/token-usage。
     * 各站自己定倍率，数字不能换算成钱，所以只算这个 Key 用掉了百分之几。没设上限的没有额度可显示。
     */
    fun parseNewApi(json: String, observedAt: Instant): List<Reading> {
        val data = parseObject(json).obj("data")
        if (data.str("unlimited_quota") == "true") return emptyList()
        val total = data.num("total_granted")?.takeIf { it > 0 } ?: return emptyList()
        val used = data.num("total_used") ?: return emptyList()
        return listOf(plan(Provider.NEW_API, WindowKind.MONTH, used / total * 100, null, observedAt))
    }

    /** 这个 Key 没设上限。 */
    fun isNewApiUnlimited(json: String): Boolean = parseObject(json).obj("data").str("unlimited_quota") == "true"

    /** New API 出错时也可能回 200，这时 success 是 false。 */
    fun isNewApiRefusal(json: String): Boolean = parseObject(json).let { it.str("success") == "false" && it.obj("data") == null }

    /** GET /v2/team/credit-usage，官方说明：docs.firecrawl.dev/api-reference/endpoint/credit-usage。给的是剩余，含赠送和加购的，可能比套餐的总数还多。 */
    fun parseFirecrawl(json: String, observedAt: Instant): List<Reading> {
        val data = parseObject(json).obj("data")
        val total = data.num("planCredits")?.takeIf { it > 0 } ?: return emptyList()
        val left = data.num("remainingCredits") ?: return emptyList()
        return listOf(Reading(Provider.FIRECRAWL, WindowKind.MONTH, observedAt, Source.OFFICIAL_API, used = (total - left).coerceIn(0.0, total), limit = total, unit = "credits", resetsAt = data.time("billingPeriodEnd")))
    }

    /** PPIO 和 Novita 是同一套接口，单位是万分之一元和万分之一美元。ppio.com/docs/management/reference-billing-get-balance-detail、docs.novita.ai/api-reference/basic-get-user-balance */
    fun parsePpio(json: String, provider: Provider, observedAt: Instant): List<Reading> =
        parseObject(json).num("availableBalance")?.let { listOf(reading(provider, it / 10_000, if (provider == Provider.PPIO) "CNY" else "USD", observedAt)) }.orEmpty()

    /** GET /v1/accounts，官方说明：platform.stepfun.com/docs/api-reference/accounts/get。说明里没写是什么钱，所以不写单位。 */
    fun parseStepFun(json: String, observedAt: Instant): List<Reading> =
        parseObject(json).num("balance")?.let { listOf(reading(Provider.STEPFUN, it, "", observedAt)) }.orEmpty()

    /** GET /api/user/self，官方说明：docs.apiyi.com/api-capabilities/balance-query。500000 是 1 美元，给的是剩余。回复里有用户名，不读。 */
    fun parseApiyi(json: String, observedAt: Instant): List<Reading> =
        parseObject(json).obj("data").num("quota")?.let { listOf(reading(Provider.APIYI, it / 500_000, "USD", observedAt)) }.orEmpty()

    /** GET /v1/credits，官方说明：vercel.com/docs/ai-gateway/sdks-and-apis/rest-api。balance 是剩余的美元，不含 Token Pass。 */
    fun parseVercel(json: String, observedAt: Instant): List<Reading> =
        parseObject(json).num("balance")?.let { listOf(reading(Provider.VERCEL, it, "USD", observedAt)) }.orEmpty()

    /**
     * GET /payment/checklist，官方说明：docs.deepinfra.com/api-reference/billing/get-checklist。
     * stripe_balance 是反的：负数是还能花的钱，正数是欠的。说明里没写单位。回复里有账单地址和卡的尾号，只取余额，别的不读不存。
     */
    fun parseDeepInfra(json: String, observedAt: Instant): List<Reading> =
        parseObject(json).num("stripe_balance")?.let { listOf(reading(Provider.DEEPINFRA, if (it == 0.0) 0.0 else -it, "", observedAt)) }.orEmpty()

    /** GET /usage/current_balance，官方说明：creator.poe.com/docs/resources/usage-api。是点数，不是钱。 */
    fun parsePoe(json: String, observedAt: Instant): List<Reading> =
        parseObject(json).num("current_point_balance")?.let { listOf(reading(Provider.POE, it, "points", observedAt)) }.orEmpty()

    /** GET /api/v1/profile，官方说明：kilo.ai/docs/gateway/oauth。1 credit 是 1 美元。回复里有名字和邮箱，不读。 */
    fun parseKilo(json: String, observedAt: Instant): List<Reading> =
        parseObject(json).obj("balance").num("credits")?.let { listOf(reading(Provider.KILO, it, "USD", observedAt)) }.orEmpty()

    private fun JsonObject?.time(key: String): Instant? = str(key)?.let { runCatching { Instant.parse(it) }.getOrNull() }

    private fun plan(provider: Provider, kind: WindowKind, used: Double, reset: Instant?, at: Instant) =
        Reading(provider, kind, at, Source.OFFICIAL_API, usedPercent = used.coerceIn(0.0, 100.0), resetsAt = reset)

    private val Region.currency get() = if (this == Region.CHINA) "CNY" else "USD"

    private fun reading(provider: Provider, amount: Double, unit: String, at: Instant) =
        Reading(provider, WindowKind.BALANCE, at, Source.OFFICIAL_API, balance = amount, unit = unit)
}
