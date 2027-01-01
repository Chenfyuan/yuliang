package app.yuanque.desktop.host

import app.yuliang.model.BookData
import app.yuliang.net.ClaimReply
import app.yuliang.net.ClaimRequest
import app.yuliang.net.DeviceInfo
import app.yuliang.net.PairCode
import app.yuliang.net.StateReply
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.BindException
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** 配对过的一部手机。只存令牌的 SHA-256，令牌本身只在配对时给手机一次。 */
@Serializable
data class Phone(val id: String, val name: String, val os: String, val hash: String, val seenAt: Instant? = null)

/** [port] 为空是没在监听。 */
data class Serving(val port: Int? = null, val phones: List<Phone> = emptyList())

/**
 * 让局域网里配对过的手机来读这台电脑的额度，接口见 docs/同步.md。只有打开了“同步到手机”才监听，关掉马上停。
 * [what] 是现在要给手机看的，[name] 是这台电脑的名字。
 */
class Phones(private val home: Home, private val clock: Clock = Clock.System, private val name: () -> String, private val what: () -> BookData) {
    @Serializable
    private data class Kept(val port: Int = 8787, val phones: List<Phone> = emptyList())

    /** 手机和后端一样，空的名单也写出来。 */
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }
    private val random = SecureRandom()
    private var kept = home.read(FILE)?.let { runCatching { json.decodeFromString(Kept.serializer(), it) }.getOrNull() } ?: Kept()
    private val _state = MutableStateFlow(Serving(null, kept.phones))
    val state: StateFlow<Serving> = _state

    private var server: HttpServer? = null
    private var workers: ExecutorService? = null
    private var code: PairCode? = null
    private var misses = 0

    /** 端口记下来以后一直用，被占了就换一个空着的。返回 false 是怎么都开不了。 */
    @Synchronized
    fun start(): Boolean {
        if (server != null) return true
        val made = listOf(kept.port, 0).firstNotNullOfOrNull { port -> try { HttpServer.create(InetSocketAddress(port), 0) } catch (_: BindException) { null } catch (_: IOException) { null } } ?: return false
        workers = Executors.newFixedThreadPool(4) { Thread(it, "phones").apply { isDaemon = true } }
        made.executor = workers
        made.createContext("/") { x -> x.use { runCatching { answer(it) }.onFailure { e -> if (e !is IOException) runCatching { x.sendResponseHeaders(500, -1) } } } }
        made.start()
        server = made
        keep(kept.copy(port = made.address.port))
        return true
    }

    @Synchronized
    fun stop() {
        server?.stop(0)
        workers?.shutdownNow()
        server = null; workers = null; code = null
        _state.update { it.copy(port = null) }
    }

    /** 新的配对码，以前的马上作废。十分钟内有效，用一次就没了。 */
    @Synchronized
    fun invite(): PairCode = PairCode(letters(ALPHABET, 10), clock.now() + 10.minutes).also { code = it; misses = 0 }

    @Synchronized
    fun remove(id: String) = keep(kept.copy(phones = kept.phones.filter { it.id != id }))

    private fun keep(next: Kept) {
        kept = next
        home.write(FILE, json.encodeToString(Kept.serializer(), next))
        _state.value = Serving(server?.address?.port, next.phones)
    }

    // ---- 接口 ----

    private fun answer(x: HttpExchange) {
        if (!Lan.isNear(x.remoteAddress.address)) return say(x, 403)
        val path = x.requestURI.path
        val post = x.requestMethod == "POST"
        if (path == "/healthz") return say(x, 200, "ok", "text/plain")
        if (path == "/v2/pair/claim" && post) return claim(x)
        if (!known(x.requestHeaders.getFirst("Authorization"))) return say(x, 401)
        when (path) {
            "/v2/state" -> if (post) say(x, 405) else say(x, 200, StateReply.serializer(), state(after(x.requestURI.rawQuery)))
            // 手机只能读
            "/v2/push", "/v2/pair" -> say(x, 403)
            else -> say(x, 404)
        }
    }

    private fun claim(x: HttpExchange) {
        val body = x.requestBody.readNBytes(MAX_CLAIM + 1)
        if (body.size > MAX_CLAIM) return say(x, 413)
        val ask = runCatching { json.decodeFromString(ClaimRequest.serializer(), body.decodeToString()) }.getOrNull()
        val (phone, os) = ask?.name?.trim()?.take(60) to ask?.os?.trim()?.take(20)
        if (ask == null || phone.isNullOrEmpty() || os.isNullOrEmpty()) return say(x, 400)
        val token = enroll(ask.code, phone, os) ?: return say(x, 410)
        say(x, 200, ClaimReply.serializer(), ClaimReply(token))
    }

    /** 码不对、过期或者用过了返回 null；猜错 5 次，这个码也作废。 */
    @Synchronized
    private fun enroll(typed: String, phone: String, os: String): String? {
        val now = clock.now()
        val good = code?.takeIf { it.expiresAt > now } ?: return null
        if (typed.filter { it.isLetterOrDigit() }.uppercase() != good.code) {
            if (++misses >= 5) code = null
            return null
        }
        code = null
        val token = "yq_" + Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32).also(random::nextBytes))
        keep(kept.copy(phones = kept.phones + Phone(letters(PLAIN, 10), phone, os, hash(token), now)))
        return token
    }

    /** 认得这个令牌的话，顺便记下手机刚来过。一分钟内又来的不重复存盘。 */
    @Synchronized
    private fun known(header: String?): Boolean {
        val token = header?.takeIf { it.startsWith("Bearer ", true) }?.drop(7)?.trim() ?: return false
        val phone = hash(token).let { h -> kept.phones.firstOrNull { it.hash == h } } ?: return false
        val now = clock.now()
        if (phone.seenAt == null || now - phone.seenAt >= 1.minutes) keep(kept.copy(phones = kept.phones.map { if (it.id == phone.id) it.copy(seenAt = now) else it }))
        return true
    }

    // ---- 只给变过的 ----

    // 每条数据第一次出现时记下是第几批，手机带着上次的批号来，就只给它后面的。圆缺重开以后从头来，手机会拿到全部
    private val base = letters(PLAIN, 6)
    private var batch = 0L
    private val stamps = HashMap<Any, Long>()

    @Synchronized
    private fun state(after: String?): StateReply {
        val data = what()
        val all: List<Any> = data.readings + data.usage + data.ranOut
        stamps.keys.retainAll(all.toSet())
        if (all.any { it !in stamps }) { batch++; all.forEach { stamps.putIfAbsent(it, batch) } }
        val since = after?.split(':')?.takeIf { it.size == 2 && it[0] == base }?.get(1)?.toLongOrNull() ?: 0
        fun <T : Any> List<T>.fresh() = filter { stamps.getValue(it) > since }
        val me = name()
        return StateReply(
            me, "linux", "$base:$batch", listOf(DeviceInfo(me, "linux", clock.now())),
            data.accounts.map { it.copy(from = me) }, data.readings.fresh(), data.usage.fresh(), data.ranOut.fresh(),
        )
    }

    private fun after(query: String?) = query?.split('&')?.firstOrNull { it.startsWith("after=") }?.drop(6)?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }

    // ----

    private fun <T> say(x: HttpExchange, status: Int, shape: KSerializer<T>, body: T) = say(x, status, json.encodeToString(shape, body), "application/json")

    private fun say(x: HttpExchange, status: Int, text: String? = null, type: String = "text/plain") {
        val bytes = text?.toByteArray()
        x.responseHeaders.add("Cache-Control", "no-store")
        if (bytes != null) x.responseHeaders.add("Content-Type", "$type; charset=utf-8")
        x.sendResponseHeaders(status, bytes?.size?.toLong() ?: -1)
        if (bytes != null) x.responseBody.write(bytes)
    }

    private fun letters(from: String, n: Int) = String(CharArray(n) { from[random.nextInt(from.length)] })
    private fun hash(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    companion object {
        private const val FILE = "phones.json"
        private const val MAX_CLAIM = 4096
        private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        private const val PLAIN = "abcdefghijklmnopqrstuvwxyz0123456789"

        // 连上来半天不说话的不一直等。要在第一次用到之前设好
        init { System.setProperty("sun.net.httpserver.maxReqTime", "15"); System.setProperty("sun.net.httpserver.maxRspTime", "60") }

        /** 二维码里的内容，格式见 docs/同步.md。 */
        fun link(code: String, name: String, at: List<String>): String {
            fun safe(text: String) = URLEncoder.encode(text, "UTF-8").replace("+", "%20")
            return "yuanque://pair?v=2&code=$code&name=${safe(name)}" + at.joinToString("") { "&at=" + safe(it).replace("%3A", ":").replace("%2F", "/") }
        }
    }
}
