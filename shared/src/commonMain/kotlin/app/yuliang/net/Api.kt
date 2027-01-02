package app.yuliang.net

import app.yuliang.model.Provider
import app.yuliang.model.Reading
import app.yuliang.model.Trouble
import app.yuliang.parse.Balances
import app.yuliang.parse.Region
import app.yuliang.words.Wording
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.client.call.body
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.Url
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import kotlin.time.Instant

val wireJson = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true }

fun yuliangHttp(base: HttpClient): HttpClient = base.config {
    install(ContentNegotiation) { json(wireJson) }
    install(HttpTimeout) { requestTimeoutMillis = 20_000; connectTimeoutMillis = 10_000 }
    followRedirects = false
    expectSuccess = false
}

enum class AddressProblem { NOT_AN_ADDRESS, PUBLIC_HTTP }

/** 对方回了，但不是成功。要告诉用户时用 [Wording.serverStatus]。 */
class ApiException(val status: Int) : Exception("HTTP $status")

/** 自己的后端的地址能不能用。 */
object YuliangApi {
    /** 令牌不能明文走公网：公网地址必须是 https，局域网和 Tailscale 可以用 http。返回 null 表示可用。 */
    fun check(address: String): AddressProblem? {
        val url = runCatching { Url(address.trim()) }.getOrNull()
        if (url == null || url.host.isBlank() || !Regex("^https?://.+", RegexOption.IGNORE_CASE).matches(address.trim())) return AddressProblem.NOT_AN_ADDRESS
        if (url.protocol.name == "https") return null
        return if (isPrivate(url.host)) null else AddressProblem.PUBLIC_HTTP
    }

    private fun isPrivate(host: String): Boolean {
        if (host == "localhost" || host.endsWith(".ts.net") || host.endsWith(".local")) return true
        val p = host.split('.').map { it.toIntOrNull() ?: return false }
        if (p.size != 4 || p.any { it !in 0..255 }) return false
        return p[0] == 10 || p[0] == 127 || (p[0] == 192 && p[1] == 168) || (p[0] == 172 && p[1] in 16..31) || (p[0] == 100 && p[1] in 64..127)
    }
}

private fun HttpResponse.orFail(): HttpResponse = apply { if (!status.isSuccess()) throw ApiException(status.value) }

/** 同步格式 v2，见 docs/同步.md。端可能是自己搭的后端，也可能是开着“同步到手机”的电脑。没有 v2 的旧后端回 404。 */
class SyncApi(private val http: HttpClient, address: String, private val token: String) {
    private val base = address.trim().trimEnd('/')

    /** [after] 是上次的 cursor，不带就是全部。 */
    suspend fun state(after: String? = null): StateReply =
        http.get("$base/v2/state") { bearerAuth(token); after?.let { parameter("after", it) } }.orFail().body()

    suspend fun push(push: StatePush): Int =
        http.post("$base/v2/push") { bearerAuth(token); contentType(ContentType.Application.Json); setBody(push) }.orFail().body<PushResponse>().accepted

    /** 要一个给手机用的配对码，只有电脑能要。 */
    suspend fun pair(): PairCode = http.post("$base/v2/pair") { bearerAuth(token) }.orFail().body()

    companion object {
        /** 扫码后用配对码换令牌，不用先有令牌。 */
        suspend fun claim(http: HttpClient, address: String, request: ClaimRequest): ClaimReply =
            http.post("${address.trim().trimEnd('/')}/v2/pair/claim") { contentType(ContentType.Application.Json); setBody(request) }.orFail().body()
    }
}

/** 用 Key 问来的结果。[trouble] 不为空就是没问到；没问到的原因里不带对方返回的原文。 */
data class KeyAnswer(val readings: List<Reading>, val trouble: Trouble? = null)

/** 用 Key 查的几家接口。Key 只发给它自己的服务商。 */
class BalanceApi(private val http: HttpClient) {
    /** 问一次。网络不通时照样抛异常，由调用的人决定多久再试。[site] 只有 New API 中转站要，是它的网址。 */
    suspend fun ask(provider: Provider, key: String, now: Instant, region: Region = Region.CHINA, site: String? = null): KeyAnswer {
        val china = region == Region.CHINA
        val url = when (provider) {
            Provider.OPENROUTER -> "https://openrouter.ai/api/v1/key"
            Provider.DEEPSEEK -> "https://api.deepseek.com/user/balance"
            Provider.MOONSHOT -> "https://api.moonshot.${if (china) "cn" else "ai"}/v1/users/me/balance"
            Provider.SILICONFLOW -> "https://api.siliconflow.${if (china) "cn" else "com"}/v1/user/info"
            Provider.MINIMAX -> "https://api.minimax.${if (china) "cn" else "io"}/backend/account/token_plan/remains_percent"
            Provider.GLM -> "https://${if (china) "open.bigmodel.cn" else "api.z.ai"}/api/monitor/usage/quota/limit"
            Provider.KIMI_CODE -> "https://api.kimi.${if (china) "com" else "ai"}/coding/v1/usages"
            // 官方说明里只有这一个地址
            Provider.MIMO -> "https://token-plan-cn.xiaomimimo.com/v1/platform/token_plan"
            Provider.OLLAMA -> "https://ollama.com/api/balance"
            Provider.NANO_GPT -> "https://nano-gpt.com/api/management/v1/subscription/usage"
            Provider.NEW_API -> "${requireNotNull(site).trimEnd('/')}/api/usage/token"
            Provider.FIRECRAWL -> "https://api.firecrawl.dev/v2/team/credit-usage"
            Provider.PPIO -> "https://api.ppio.com/openapi/v1/billing/balance/detail"
            Provider.NOVITA -> "https://api.novita.ai/openapi/v1/billing/balance/detail"
            Provider.STEPFUN -> "https://api.stepfun.${if (china) "com" else "ai"}/v1/accounts"
            Provider.APIYI -> "https://api.apiyi.com/api/user/self"
            Provider.VERCEL -> "https://ai-gateway.vercel.sh/v1/credits"
            Provider.DEEPINFRA -> "https://api.deepinfra.com/payment/checklist"
            Provider.POE -> "https://api.poe.com/usage/current_balance"
            // 不是 Key，是网页登录拿到的只读令牌
            Provider.KILO -> "https://ai-gateway.kilo.ai/api/v1/profile"
            else -> error("$provider 不用 Key")
        }
        val text = try { fetch(url, key, bare = provider == Provider.GLM || provider == Provider.APIYI) } catch (e: ApiException) {
            // 这几家的只读令牌没勾对权限时回 403，也是要用户换一个
            val scope = e.status == 403 && (provider == Provider.NANO_GPT || provider == Provider.APIYI || provider == Provider.DEEPINFRA)
            return KeyAnswer(emptyList(), if (e.status == 401 || scope) Trouble.BAD_KEY else Trouble.FAILED)
        }
        if (provider == Provider.MINIMAX) Balances.troubleOfMiniMax(text)?.let { return KeyAnswer(emptyList(), it) }
        if (provider == Provider.GLM) Balances.troubleOfGlm(text)?.let { return KeyAnswer(emptyList(), it) }
        if (provider == Provider.NEW_API && Balances.isNewApiRefusal(text)) return KeyAnswer(emptyList(), Trouble.BAD_KEY)
        if (provider == Provider.NANO_GPT && Balances.isNanoGptIdle(text)) return KeyAnswer(emptyList(), Trouble.NO_PLAN)
        val readings = when (provider) {
            Provider.OPENROUTER -> Balances.parseOpenRouter(text, now)
            Provider.DEEPSEEK -> Balances.parseDeepSeek(text, now)
            Provider.MOONSHOT -> Balances.parseMoonshot(text, region, now)
            Provider.SILICONFLOW -> Balances.parseSiliconFlow(text, region, now)
            Provider.GLM -> Balances.parseGlm(text, now)
            Provider.KIMI_CODE -> Balances.parseKimiCode(text, now)
            Provider.MIMO -> Balances.parseMimo(text, now)
            Provider.OLLAMA -> Balances.parseOllama(text, now)
            Provider.NANO_GPT -> Balances.parseNanoGpt(text, now)
            Provider.NEW_API -> Balances.parseNewApi(text, now)
            Provider.FIRECRAWL -> Balances.parseFirecrawl(text, now)
            Provider.PPIO, Provider.NOVITA -> Balances.parsePpio(text, provider, now)
            Provider.STEPFUN -> Balances.parseStepFun(text, now)
            Provider.APIYI -> Balances.parseApiyi(text, now)
            Provider.VERCEL -> Balances.parseVercel(text, now)
            Provider.DEEPINFRA -> Balances.parseDeepInfra(text, now)
            Provider.POE -> Balances.parsePoe(text, now)
            Provider.KILO -> Balances.parseKilo(text, now)
            else -> Balances.parseMiniMax(text, now)
        }
        // OpenRouter 和 New API 的 Key 没设上限时本来就没有数可显示，MiniMax 两个窗口都不限量时也是，都不算出错
        val empty = readings.isEmpty() && provider != Provider.OPENROUTER && provider != Provider.MINIMAX && !(provider == Provider.NEW_API && Balances.isNewApiUnlimited(text))
        return KeyAnswer(readings, if (empty) Trouble.FAILED else null)
    }

    suspend fun openRouter(key: String, now: Instant): List<Reading> =
        Balances.parseOpenRouter(fetch("https://openrouter.ai/api/v1/key", key), now)

    suspend fun deepSeek(key: String, now: Instant): List<Reading> =
        Balances.parseDeepSeek(fetch("https://api.deepseek.com/user/balance", key), now)

    /** [bare] 是智谱的写法：Key 直接放在 Authorization 里，前面没有 Bearer。 */
    private suspend fun fetch(url: String, key: String, bare: Boolean = false): String {
        val response = http.get(url) { if (bare) header(HttpHeaders.Authorization, key) else bearerAuth(key) }
        return response.orFail().bodyAsText()
    }
}
