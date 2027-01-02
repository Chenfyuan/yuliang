package app.yuanque.data

import app.yuliang.model.Provider
import app.yuliang.net.wireJson
import app.yuliang.net.yuliangHttp
import io.ktor.client.HttpClient
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.plugins.timeout
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.encodeURLParameter
import io.ktor.http.parameters
import io.ktor.http.parseQueryString
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.net.ConnectException
import java.net.InetAddress
import java.net.NoRouteToHostException
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.net.ssl.SSLHandshakeException
import kotlin.coroutines.coroutineContext
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/**
 * 官方让别的 App 用网页登录、又能只要“看余额”权限的一家。网址都照官方说明写死，不从回复里取。
 * 以后有官方设备码登录的（在网页上填几位数字的那种），也是先拿到 [Ticket]，后面换新、到期、移除都一样。
 */
class Door(
    val provider: Provider,
    val register: String, val authorize: String, val token: String, val revoke: String,
    /** 只要这一项权限。 */
    val scope: String, val resource: String,
    /** 登录页的域名，写在页面上让用户核对。 */
    val host: String,
    /** 一次登录最多用多久，到期前要提醒重新登录。 */
    val life: Duration,
) {
    companion object {
        /** 官方说明：kilo.ai/docs/gateway/oauth。kilo-gateway:profile.read 只能看余额，跑不了模型。 */
        private val kilo = Door(
            Provider.KILO, "https://uts.kiloapps.io/register", "https://uts.kiloapps.io/authorize", "https://uts.kiloapps.io/token", "https://uts.kiloapps.io/revoke",
            "kilo-gateway:profile.read", "https://ai-gateway.kilo.ai", "uts.kiloapps.io", 90.days,
        )

        fun of(provider: Provider): Door? = kilo.takeIf { it.provider == provider }
    }
}

/**
 * 登录以后拿到的一套令牌，和 Key 一样用系统密钥库加密了才存。[access] 十分钟就过期，用 [refresh] 换新的。
 * [turning] 是正在换：换到一半断了，旧的 [refresh] 多半已经作废，再用一次会让整个登录失效，只能重新登录。
 */
@Serializable
data class Ticket(val client: String, val refresh: String, val access: String, val turning: Boolean = false)

/** 登录走到哪一步了。[code] 是设备码登录时要用户在网页上填的那几位，网页登录没有。 */
sealed interface Stage {
    data object Idle : Stage
    /** 正在和对方打招呼，还没有网页可开。 */
    data object Starting : Stage
    data class Waiting(val page: String, val code: String? = null) : Stage
    /** 网页上点了同意，在换令牌、查第一次余额。 */
    data object Checking : Stage
    data object Done : Stage
    data class Failed(val why: Slip) : Stage
}

/** 登录没成的原因。 */
enum class Slip { /** 网络不通。 */ OFFLINE, /** 用户在网页上点了拒绝。 */ DENIED, /** 等太久了。 */ LATE, /** 对方的回复对不上，或者出错了。 */ REFUSED, /** 手机的安全存储坏了。 */ VAULT }

class SlipException(val slip: Slip) : Exception(slip.name)

/** 换新令牌的结果。 */
sealed interface Turn {
    data class Fresh(val ticket: Ticket) : Turn
    /** 没换成，但旧的还能用，下次再来。 */
    data object Later : Turn
    /** 这次登录到头了，要重新登录。 */
    data object Over : Turn
}

/** 照 OAuth 的规矩登录：PKCE、state，回调只听本机。[http] 不能自己重发请求，重发一次就会让整个登录作废。 */
class Porter(http: HttpClient, private val clock: () -> Instant = { Clock.System.now() }) {
    private val http = yuliangHttp(http)

    /** 一直等到用户在网页上点完。[show] 交出要打开的网址。 */
    suspend fun login(door: Door, show: (String) -> Unit, back: () -> Unit, page: (Boolean) -> String): Ticket = withContext(Dispatchers.IO) {
        // 只听 127.0.0.1，端口由系统随机给；收到一次或者到了时间就关
        ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).use { server ->
            val redirect = "http://127.0.0.1:${server.localPort}/callback"
            val client = register(door, redirect)
            val verifier = random()
            val state = random()
            val query = listOf(
                "response_type" to "code", "client_id" to client, "redirect_uri" to redirect, "scope" to door.scope, "resource" to door.resource,
                "code_challenge" to challenge(verifier), "code_challenge_method" to "S256", "state" to state,
            ).joinToString("&") { (k, v) -> "$k=${v.encodeURLParameter()}" }
            show("${door.authorize}?$query")
            val code = wait(server, state, page)
            back()
            exchange(door, client, code, redirect, verifier)
        }
    }

    private suspend fun register(door: Door, redirect: String): String {
        val response = try {
            http.post(door.register) {
                contentType(ContentType.Application.Json)
                setBody(Register(listOf(redirect), "Yuanque", "none", listOf("authorization_code", "refresh_token"), listOf("code")))
            }
        } catch (e: CancellationException) { throw e } catch (_: Exception) { throw SlipException(Slip.OFFLINE) }
        if (response.status.value !in 200..201) throw SlipException(Slip.REFUSED)
        return runCatching { wireJson.decodeFromString(Registered.serializer(), response.bodyAsText()).id }.getOrNull()?.takeIf { it.isNotBlank() } ?: throw SlipException(Slip.REFUSED)
    }

    private suspend fun wait(server: ServerSocket, state: String, page: (Boolean) -> String): String {
        val end = clock() + PATIENCE
        server.soTimeout = 500
        while (clock() < end) {
            coroutineContext.ensureActive()
            val socket = try { server.accept() } catch (_: SocketTimeoutException) { continue }
            socket.use { s ->
                s.soTimeout = 5000
                val path = runCatching { firstLine(s) }.getOrNull() ?: return@use
                // 浏览器还会来要网站图标什么的，不算
                if (path.substringBefore('?') != "/callback") { answer(s, 404, ""); return@use }
                val got = parseQueryString(path.substringAfter('?', ""))
                val mine = MessageDigest.isEqual(got["state"].orEmpty().toByteArray(), state.toByteArray())
                val code = got["code"]?.takeIf { mine && it.isNotBlank() }
                answer(s, 200, page(code != null))
                return code ?: throw SlipException(if (mine && got["error"] == "access_denied") Slip.DENIED else Slip.REFUSED)
            }
        }
        throw SlipException(Slip.LATE)
    }

    /** 请求的第一行里的路径。别的行不看。 */
    private fun firstLine(s: Socket): String? {
        val line = StringBuilder()
        val input = s.getInputStream()
        while (line.length < 8000) { val c = input.read(); if (c < 0 || c == '\n'.code) break; line.append(c.toChar()) }
        return line.toString().trim().split(' ').takeIf { it.size == 3 && it[0] == "GET" }?.get(1)
    }

    private fun answer(s: Socket, code: Int, html: String) {
        val body = html.toByteArray()
        runCatching {
            s.getOutputStream().run {
                write("HTTP/1.1 $code ${if (code == 200) "OK" else "Not Found"}\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${body.size}\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\n\r\n".toByteArray())
                write(body)
                flush()
            }
        }
    }

    /** 码 60 秒内只能用一次，没等到回信也不能再用，只能重新登录。 */
    private suspend fun exchange(door: Door, client: String, code: String, redirect: String, verifier: String): Ticket = withContext(NonCancellable) {
        val response = try {
            form(door.token, "grant_type" to "authorization_code", "client_id" to client, "code" to code, "redirect_uri" to redirect, "code_verifier" to verifier)
        } catch (_: Exception) { throw SlipException(Slip.OFFLINE) }
        if (response.status.value != 200) throw SlipException(Slip.REFUSED)
        ticket(door, client, response.bodyAsText()) ?: throw SlipException(Slip.REFUSED)
    }

    /** 换一套新的。先把 [Ticket.turning] 存好再调它，拿到新的先存再用。 */
    suspend fun turn(door: Door, old: Ticket): Turn = withContext(NonCancellable) {
        val response = try {
            form(door.token, "grant_type" to "refresh_token", "client_id" to old.client, "refresh_token" to old.refresh)
        } catch (e: Exception) {
            // 根本没连上，旧的没用掉；发出去了却没等到回信，官方说不能再用旧的
            return@withContext if (e is UnknownHostException || e is ConnectException || e is NoRouteToHostException || e is ConnectTimeoutException || e is SSLHandshakeException) Turn.Later else Turn.Over
        }
        when (response.status.value) {
            200 -> ticket(door, old.client, response.bodyAsText())?.let { Turn.Fresh(it) } ?: Turn.Over
            // 两次离得太近，旧的没动
            429 -> Turn.Later
            else -> Turn.Over
        }
    }

    /** 请对方把这次登录作废。返回成没成。 */
    suspend fun revoke(door: Door, ticket: Ticket): Boolean = withContext(Dispatchers.IO) {
        try { form(door.revoke, "client_id" to ticket.client, "token" to ticket.refresh).status.value == 200 } catch (e: CancellationException) { throw e } catch (_: Exception) { false }
    }

    private suspend fun form(url: String, vararg fields: Pair<String, String>): HttpResponse =
        http.submitForm(url, parameters { fields.forEach { (k, v) -> append(k, v) } }) { timeout { requestTimeoutMillis = 60_000; socketTimeoutMillis = 60_000 } }

    /** 每种权限一个令牌，只取“看余额”的那个。 */
    private fun ticket(door: Door, client: String, text: String): Ticket? {
        val t = runCatching { wireJson.decodeFromString(Tokens.serializer(), text) }.getOrNull() ?: return null
        val access = t.issued.firstOrNull { it.scope == door.scope }?.access ?: t.access.takeIf { t.issued.isEmpty() && t.scope == door.scope }
        return if (access == null || t.refresh == null) null else Ticket(client, t.refresh, access)
    }

    /** 名字照实写圆缺，用户在网页上看得到是谁来要权限。 */
    @Serializable private class Register(
        @SerialName("redirect_uris") val redirects: List<String>,
        @SerialName("client_name") val name: String,
        @SerialName("token_endpoint_auth_method") val auth: String,
        @SerialName("grant_types") val grants: List<String>,
        @SerialName("response_types") val responses: List<String>,
    )
    @Serializable private class Registered(@SerialName("client_id") val id: String)
    @Serializable private class Issued(@SerialName("access_token") val access: String, val scope: String = "")
    @Serializable private class Tokens(@SerialName("access_token") val access: String? = null, val scope: String = "", @SerialName("refresh_token") val refresh: String? = null, @SerialName("issued_tokens") val issued: List<Issued> = emptyList())

    companion object {
        /** 在网页上登录最多等这么久。 */
        private val PATIENCE = 10.minutes

        private fun random(): String = ByteArray(32).also { SecureRandom().nextBytes(it) }.let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }
        internal fun challenge(verifier: String): String = Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
    }
}
