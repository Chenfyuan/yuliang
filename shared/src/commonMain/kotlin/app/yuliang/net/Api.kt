package app.yuliang.net

import app.yuliang.model.Reading
import app.yuliang.parse.Balances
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

class ApiException(val status: Int, message: String) : Exception(message)

/** 自己的后端。 */
class YuliangApi(private val http: HttpClient, address: String, private val token: String) {
    private val base = address.trim().trimEnd('/')

    suspend fun push(readings: List<Reading>): Int =
        http.post("$base/v1/readings") { bearerAuth(token); contentType(ContentType.Application.Json); setBody(PushRequest(readings)) }
            .orFail().body<PushResponse>().accepted

    suspend fun readings(since: Instant? = null): List<Reading> =
        http.get("$base/v1/readings") { bearerAuth(token); since?.let { parameter("since", it.toString()) } }.orFail().body()

    private fun HttpResponse.orFail(): HttpResponse = apply {
        if (!status.isSuccess()) throw ApiException(
            status.value,
            when (status.value) {
                401, 403 -> "令牌不对，或者已经被吊销"
                404 -> "这个地址上没有余量后端"
                else -> "后端返回 ${status.value}"
            },
        )
    }

    companion object {
        /** 令牌不能明文走公网：公网地址必须是 https，局域网和 Tailscale 可以用 http。返回 null 表示可用。 */
        fun problemWith(address: String): String? {
            val url = runCatching { Url(address.trim()) }.getOrNull()
            if (url == null || url.host.isBlank() || !Regex("^https?://.+", RegexOption.IGNORE_CASE).matches(address.trim())) return "地址要以 https:// 开头"
            if (url.protocol.name == "https") return null
            return if (isPrivate(url.host)) null else "公网地址要用 https，不然令牌会明文传输"
        }

        private fun isPrivate(host: String): Boolean {
            if (host == "localhost" || host.endsWith(".ts.net") || host.endsWith(".local")) return true
            val p = host.split('.').map { it.toIntOrNull() ?: return false }
            if (p.size != 4 || p.any { it !in 0..255 }) return false
            return p[0] == 10 || p[0] == 127 || (p[0] == 192 && p[1] == 168) || (p[0] == 172 && p[1] in 16..31) || (p[0] == 100 && p[1] in 64..127)
        }
    }
}

/** 两家按量付费服务的官方余额接口。Key 只发给它自己的服务商。 */
class BalanceApi(private val http: HttpClient) {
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
