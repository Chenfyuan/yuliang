package app.yuanque.desktop.host

import app.yuliang.model.Book
import app.yuliang.model.BookData
import app.yuliang.model.Provider
import app.yuliang.model.Reading
import app.yuliang.net.ApiException
import app.yuliang.net.ClaimRequest
import app.yuliang.net.DeviceInfo
import app.yuliang.net.PairCode
import app.yuliang.net.StatePush
import app.yuliang.net.SyncApi
import app.yuliang.net.YuliangApi
import app.yuliang.net.wireJson
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import java.io.IOException
import java.nio.channels.UnresolvedAddressException
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** 连不上后端的原因。有状态码的写在 [Offline.status] 里。 */
enum class OfflineKind {
    NO_HOST, REFUSED, TIMEOUT, CERTIFICATE, STATUS, OTHER,
    /** 还没填配对码。 */
    NO_CODE,
    /** 配对码不对、过期了或者用过了。 */
    OLD_CODE,
    /** 填的是给手机用的码，只能拿数据，不能推。 */
    PHONE_CODE,
}

data class Offline(val kind: OfflineKind, val status: Int = 0) {
    companion object {
        /** 是网络的问题才有返回，别的错误照样往外抛。 */
        fun of(e: Throwable): Offline? = when (e) {
            is ApiException -> Offline(OfflineKind.STATUS, e.status)
            is java.net.UnknownHostException, is UnresolvedAddressException -> Offline(OfflineKind.NO_HOST)
            is java.net.http.HttpConnectTimeoutException, is HttpRequestTimeoutException, is java.net.SocketTimeoutException, is java.net.http.HttpTimeoutException -> Offline(OfflineKind.TIMEOUT)
            is javax.net.ssl.SSLException -> Offline(OfflineKind.CERTIFICATE)
            is java.net.ConnectException -> (e.cause as? UnresolvedAddressException)?.let { Offline(OfflineKind.NO_HOST) } ?: Offline(OfflineKind.REFUSED)
            is IOException, is SerializationException -> if ("timeout" in e::class.simpleName.orEmpty().lowercase()) Offline(OfflineKind.TIMEOUT) else Offline(OfflineKind.OTHER)
            else -> null
        }
    }
}

/** 从后端拿来的一份，连同拿到哪、推到哪。存在 server.json 里，重启后接着来。 */
@Serializable
private data class Saved(val address: String = "", val cursor: String? = null, val pushedAt: Instant? = null, val data: BookData = BookData())

/**
 * 和自己搭的后端来回：推这台电脑的，拿别的电脑的。格式见 docs/同步.md。
 */
class Sync(private val home: Home, private val http: HttpClient) {
    private var saved = home.read(FILE)?.let { runCatching { wireJson.decodeFromString(Saved.serializer(), it) }.getOrNull() } ?: Saved()
    private var pushed: StatePush? = null

    /** 别的电脑的数据。 */
    val book = Book(saved.data)

    /** 用配对码换一个这台电脑的令牌，换到才算数。 */
    suspend fun claim(address: String, code: String, device: String): Pair<String?, Offline?> = try {
        val reply = SyncApi.claim(http, address, ClaimRequest(code, device, "linux"))
        if (reply.role == "computer") reply.token to null else null to Offline(OfflineKind.PHONE_CODE)
    } catch (e: Exception) {
        null to when {
            e is ApiException && e.status in setOf(400, 401, 410) -> Offline(OfflineKind.OLD_CODE)
            else -> Offline.of(e) ?: throw e
        }
    }

    /** 向后端要一个给手机用的配对码。 */
    suspend fun pair(address: String, token: String): PairCode = SyncApi(http, address, token).pair()

    /** 先试通再用。返回 null 表示通了。 */
    suspend fun test(address: String, token: String): Offline? = try {
        SyncApi(http, address, token).state()
        null
    } catch (e: Exception) { Offline.of(e) ?: throw e }

    /** 换了地址，以前拿来的和推到哪都不算数。 */
    @Synchronized
    fun reset(address: String) {
        saved = Saved(address)
        book.absorb(BookData())
        pushed = null
        save()
    }

    /** 来回一次。[lock] 是改 [book] 时要拿的锁。返回 [book] 有没有变。 */
    suspend fun run(address: String, token: String, mine: BookData, device: DeviceInfo, lock: Any): Boolean {
        if (saved.address != address) synchronized(lock) { reset(address) }
        val now = Clock.System.now()
        val api = SyncApi(http, address, token)
        // 往回多推一点，和上次挨着的那几条可能刚改过时间；端收到重复的会当没看见
        val since = saved.pushedAt?.minus(10.minutes)
        fun fresh(at: Instant) = since == null || at > since
        val news = StatePush(
            device, mine.accounts, mine.readings.filter { fresh(it.observedAt) },
            mine.usage.filter { since == null || it.hour > since - 2.hours }, mine.ranOut.filter { fresh(it.at) },
        )
        if (news != pushed) {
            val parts = news.readings.chunked(2000).ifEmpty { listOf(emptyList()) }
            parts.forEachIndexed { i, some -> api.push(if (i == 0) news.copy(readings = some) else StatePush(device, mine.accounts, some)) }
            pushed = news
        }
        val own = mine.accounts.map { it.id }.toSet()
        val reply = api.state(saved.cursor)
        return synchronized(lock) {
            val changed = book.absorb(reply.data.copy(accounts = reply.accounts.filter { it.id !in own }))
            saved = saved.copy(cursor = reply.cursor, pushedAt = now)
            save()
            changed
        }
    }

    /** [book] 变了以后调。 */
    private fun save() { saved = saved.copy(data = book.data); home.write(FILE, wireJson.encodeToString(Saved.serializer(), saved)) }

    private companion object {
        const val FILE = "server.json"
    }
}
