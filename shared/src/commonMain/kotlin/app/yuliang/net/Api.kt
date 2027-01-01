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
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.client.call.body
import io.ktor.http.ContentType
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

/** [message] 只有中文，要按语言写用 [status] 和 [Wording.serverStatus]。 */
class ApiException(val status: Int, message: String) : Exception(message)

/** 自己的后端。 */
class YuliangApi(private val http: HttpClient, address: String, private val token: String) {
    private val base = address.trim().trimEnd('/')

    suspend fun push(readings: List<Reading>): Int =
        http.post("$base/v1/readings") { bearerAuth(token); contentType(ContentType.Application.Json); setBody(PushRequest(readings)) }
            .orFail().body<PushResponse>().accepted

    suspend fun readings(since: Instant? = null): List<Reading> =
        http.get("$base/v1/readings") { bearerAuth(token); since?.let { parameter("since", it.toString()) } }.orFail().bodyAsText().let { wireJson.decodeFromString(EachReading, it) }

    companion object {
        /** 只有中文，安卓换成 [check] 以后删掉。在那之前说法不变，它的测试要用。 */
        fun problemWith(address: String): String? = check(address)?.let { if (it == AddressProblem.PUBLIC_HTTP) "公网地址要用 https，不然令牌会明文传输" else "地址要以 https:// 开头" }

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
}

private fun HttpResponse.orFail(): HttpResponse = apply { if (!status.isSuccess()) throw ApiException(status.value, when (status.value) { 401, 403 -> "令牌不对，或者已经被吊销"; 404 -> "这个地址上没有圆缺后端"; else -> "后端返回 ${status.value}" }) }

/** 同步格式 v2，见 docs/同步.md。端可能是自己搭的后端，也可能是开着“同步到手机”的电脑。没有 v2 的旧后端回 404。 */
class SyncApi(private val http: HttpClient, address: String, private val token: String) {
    private val base = address.trim().trimEnd('/')

    /** [after] 是上次的 cursor，不带就是全部。 */
    suspend fun state(after: String? = null): StateReply =
        http.get("$base/v2/state") { bearerAuth(token); after?.let { parameter("after", it) } }.orFail().body()

    suspend fun push(push: StatePush): Int =
        http.post("$base/v2/push") { bearerAuth(token); contentType(ContentType.Application.Json); setBody(push) }.orFail().body<PushResponse>().accepted

    companion object {
        /** 扫码后用配对码换令牌，不用先有令牌。 */
        suspend fun claim(http: HttpClient, address: String, request: ClaimRequest): ClaimReply =
            http.post("${address.trim().trimEnd('/')}/v2/pair/claim") { contentType(ContentType.Application.Json); setBody(request) }.orFail().body()
    }
}

/** 用 Key 问来的结果。[trouble] 不为空就是没问到；没问到的原因里不带对方返回的原文。 */
data class KeyAnswer(val readings: List<Reading>, val trouble: Trouble? = null)

/** 用 Key 查的几家官方接口。Key 只发给它自己的服务商。 */
class BalanceApi(private val http: HttpClient) {
    /** 问一次。网络不通时照样抛异常，由调用的人决定多久再试。 */
    suspend fun ask(provider: Provider, key: String, now: Instant, region: Region = Region.CHINA): KeyAnswer {
        val china = region == Region.CHINA
        val url = when (provider) {
            Provider.OPENROUTER -> "https://openrouter.ai/api/v1/key"
            Provider.DEEPSEEK -> "https://api.deepseek.com/user/balance"
            Provider.MOONSHOT -> "https://api.moonshot.${if (china) "cn" else "ai"}/v1/users/me/balance"
            Provider.SILICONFLOW -> "https://api.siliconflow.${if (china) "cn" else "com"}/v1/user/info"
            Provider.MINIMAX -> "https://api.minimax.${if (china) "cn" else "io"}/backend/account/token_plan/remains_percent"
            else -> error("$provider 不用 Key")
        }
        val text = try { fetch(url, key) } catch (e: ApiException) { return KeyAnswer(emptyList(), if (e.status == 401) Trouble.BAD_KEY else Trouble.FAILED) }
        if (provider == Provider.MINIMAX) Balances.troubleOfMiniMax(text)?.let { return KeyAnswer(emptyList(), it) }
        val readings = when (provider) {
            Provider.OPENROUTER -> Balances.parseOpenRouter(text, now)
            Provider.DEEPSEEK -> Balances.parseDeepSeek(text, now)
            Provider.MOONSHOT -> Balances.parseMoonshot(text, region, now)
            Provider.SILICONFLOW -> Balances.parseSiliconFlow(text, region, now)
            else -> Balances.parseMiniMax(text, now)
        }
        // OpenRouter 的 Key 没设上限时本来就没有余额可显示，MiniMax 两个窗口都不限量时也是，都不算出错
        val empty = readings.isEmpty() && provider != Provider.OPENROUTER && provider != Provider.MINIMAX
        return KeyAnswer(readings, if (empty) Trouble.FAILED else null)
    }

    suspend fun openRouter(key: String, now: Instant): List<Reading> =
        Balances.parseOpenRouter(fetch("https://openrouter.ai/api/v1/key", key), now)

    suspend fun deepSeek(key: String, now: Instant): List<Reading> =
        Balances.parseDeepSeek(fetch("https://api.deepseek.com/user/balance", key), now)

    private suspend fun fetch(url: String, key: String): String {
        val response = http.get(url) { bearerAuth(key) }
        if (!response.status.isSuccess()) {
            throw ApiException(response.status.value, if (response.status.value == 401) "Key 不对" else "返回 ${response.status.value}")
        }
        return response.bodyAsText()
    }
}
