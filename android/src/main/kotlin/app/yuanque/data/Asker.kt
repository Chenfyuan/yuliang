package app.yuanque.data

import app.yuliang.model.Provider
import app.yuliang.model.Reading
import app.yuliang.model.Source
import app.yuliang.model.Trouble
import app.yuliang.model.WindowKind
import app.yuliang.net.BalanceApi
import app.yuliang.net.KeyAnswer
import app.yuliang.net.wireJson
import app.yuliang.net.yuliangHttp
import app.yuliang.parse.Region
import io.ktor.client.HttpClient
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.encodeURLPathPart
import io.ktor.http.isSuccess
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.LocalDate
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlin.time.Instant

/**
 * GitHub Copilot 自己付钱的几档套餐。接口只说用了多少，不说总共有多少，所以要用户选是哪一档。
 * 每月的点数：docs.github.com/en/copilot/concepts/billing-and-usage/individuals/billing
 * 还在按次数计费的旧年付套餐，每月的次数：docs.github.com/en/copilot/reference/copilot-billing/request-based-billing-legacy
 */
@Serializable
enum class Tier(val label: String, val credits: Double, val requests: Double?) { PRO("Pro", 1500.0, 300.0), PRO_PLUS("Pro+", 7000.0, 1500.0), MAX("Max", 20000.0, null) }

/** 手机自己去问各家。填 Key 的几家用 shared 里各平台共用的办法，GitHub Copilot 在电脑上是问官方程序的，手机只能问官方接口，写在这里。 */
class Asker(http: HttpClient) {
    private val http = yuliangHttp(http)
    private val keys = BalanceApi(this.http)

    /** 问一次。网络不通时照样抛异常，由调用的人决定多久再试。 */
    suspend fun ask(provider: Provider, secret: String, now: Instant, region: Region, tier: Tier?): KeyAnswer =
        if (provider == Provider.COPILOT) copilot(secret, now, tier ?: Tier.PRO) else keys.ask(provider, secret, now, region)

    /**
     * 官方说明：docs.github.com/en/rest/billing/usage，令牌只要 Plan 只读权限。
     * 只包括自己付钱的用量，公司发的席位查不到。月份和重置都按 UTC。
     */
    private suspend fun copilot(token: String, now: Instant, tier: Tier): KeyAnswer {
        suspend fun fetch(path: String, block: io.ktor.client.request.HttpRequestBuilder.() -> Unit = {}): Pair<Int, String> =
            http.get("https://api.github.com/$path") { bearerAuth(token); header("Accept", "application/vnd.github+json"); header("X-GitHub-Api-Version", "2022-11-28"); block() }
                .let { it.status.value to if (it.status.isSuccess()) it.bodyAsText() else "" }

        val (known, user) = fetch("user")
        if (known != 200) return KeyAnswer(emptyList(), if (known == 401) Trouble.BAD_KEY else Trouble.FAILED)
        // 只取登录名，拼网址要用；不存
        val login = runCatching { wireJson.decodeFromString(Login.serializer(), user).login }.getOrNull() ?: return KeyAnswer(emptyList(), Trouble.FAILED)
        val today = now.toLocalDateTime(TimeZone.UTC).date
        val month = LocalDate(today.year, today.month, 1)
        val reset = month.plus(1, DateTimeUnit.MONTH).atStartOfDayIn(TimeZone.UTC)

        /** 返回用掉多少；没有记录是 null，问不到是原因。 */
        suspend fun used(kind: String, unit: String): Result<Double?> {
            val (code, text) = fetch("users/${login.encodeURLPathPart()}/settings/billing/$kind/usage") { parameter("year", month.year); parameter("month", month.month.number) }
            // 没有 Plan 权限时回 403，看不到的时候回 404
            if (code != 200) return Result.failure(Refusal(if (code in setOf(401, 403, 404)) Trouble.BAD_KEY else Trouble.FAILED))
            val items = runCatching { wireJson.decodeFromString(Bill.serializer(), text).usageItems }.getOrNull() ?: return Result.failure(Refusal(Trouble.FAILED))
            return Result.success(items.filter { it.unitType.equals(unit, true) && it.product.contains("copilot", true) }.takeIf { it.isNotEmpty() }?.sumOf { it.grossQuantity })
        }

        fun answer(used: Double, limit: Double, unit: String) = KeyAnswer(listOf(Reading(Provider.COPILOT, WindowKind.MONTH, now, Source.OFFICIAL_API, used = used, limit = limit, unit = unit, resetsAt = reset)))
        val credits = used("ai_credit", "ai-credits").getOrElse { return KeyAnswer(emptyList(), (it as Refusal).why) }
        if (credits == null && tier.requests != null) {
            val requests = used("premium_request", "requests").getOrNull()
            if (requests != null) return answer(requests, tier.requests, "requests")
        }
        return answer(credits ?: 0.0, tier.credits, "credits")
    }

    private class Refusal(val why: Trouble) : Exception()
    @Serializable private data class Login(val login: String)
    @Serializable private data class Bill(val usageItems: List<Item>)
    @Serializable private data class Item(val product: String = "", val unitType: String = "", val grossQuantity: Double = 0.0)
}

/** 各家新建 Key 的网页，都是官方文档里给的地址。 */
object Portal {
    /** Key 发给谁。和真正去问的地址对不对得上，测试里会查。 */
    fun host(provider: Provider, region: Region): String {
        val china = region == Region.CHINA
        return when (provider) {
            Provider.COPILOT -> "api.github.com"
            Provider.MINIMAX -> if (china) "api.minimax.cn" else "api.minimax.io"
            Provider.GLM -> if (china) "open.bigmodel.cn" else "api.z.ai"
            Provider.KIMI_CODE -> if (china) "api.kimi.com" else "api.kimi.ai"
            Provider.MIMO -> "token-plan-cn.xiaomimimo.com"
            Provider.MOONSHOT -> if (china) "api.moonshot.cn" else "api.moonshot.ai"
            Provider.SILICONFLOW -> if (china) "api.siliconflow.cn" else "api.siliconflow.com"
            Provider.OPENROUTER -> "openrouter.ai"
            Provider.DEEPSEEK -> "api.deepseek.com"
            else -> error("$provider 不用 Key")
        }
    }

    fun page(provider: Provider, region: Region): String? {
        val china = region == Region.CHINA
        return when (provider) {
            // 官方说的预先填好的写法：docs.github.com/en/authentication/keeping-your-account-and-data-secure/managing-your-personal-access-tokens
            Provider.COPILOT -> "https://github.com/settings/personal-access-tokens/new?name=Yuanque&description=Read-only%20Copilot%20usage&expires_in=366&plan=read"
            Provider.MINIMAX -> "https://platform.minimax.${if (china) "cn" else "io"}/console/plan"
            Provider.GLM -> if (china) "https://bigmodel.cn/apikey/coding-plan-per" else "https://z.ai/manage-apikey/apikey-list"
            Provider.KIMI_CODE -> "https://www.kimi.${if (china) "com" else "ai"}/code/console"
            Provider.MIMO -> "https://mimo.mi.com/platform/console/plan-manage"
            Provider.MOONSHOT -> if (china) "https://platform.kimi.com/console/api-keys" else "https://platform.kimi.ai/console/api-keys"
            Provider.SILICONFLOW -> if (china) "https://cloud.siliconflow.cn/account/ak" else "https://cloud.siliconflow.com/account/ak"
            Provider.OPENROUTER -> "https://openrouter.ai/keys"
            Provider.DEEPSEEK -> "https://platform.deepseek.com/api_keys"
            else -> null
        }
    }
}
