package app.yuanque.data

import app.yuanque.pair.PairLink
import app.yuliang.net.ApiException
import app.yuliang.net.ClaimRequest
import app.yuliang.net.DeviceInfo
import app.yuliang.net.StateReply
import app.yuliang.net.SyncApi
import app.yuliang.net.YuliangApi
import app.yuliang.net.yuliangHttp
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.Url
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Instant

/** 连不上、拿不到的原因。怎么说给人听在界面那边。 */
@Serializable
enum class Fault {
    /** 一个地址都不通。 */
    UNREACHABLE,
    /** 令牌不认了，要重新扫码。 */
    REVOKED,
    /** 电脑或后端太旧，没有这套接口。 */
    OLD,
    /** 配对码过期、用过了，或者输错太多次。 */
    EXPIRED,
    /** 地址不让用：公网的 http，或者根本不是地址。 */
    ADDRESS,
    /** 安卓 17 起，连局域网要用户点头。 */
    LOCAL_NETWORK,
    /** 系统密钥库用不了，令牌没法安全保存。 */
    VAULT,
    OTHER,
}

class FaultException(val fault: Fault) : Exception(fault.name)

/** 手机连着的一个端：电脑自己，或者用户的后端。令牌和地址单独加密存，见 [Secret]。 */
@Serializable
data class End(
    val id: String,
    val name: String,
    val os: String,
    val cursor: String? = null,
    val devices: List<DeviceInfo> = emptyList(),
    /** 上次拿到数据的时间。 */
    val okAt: Instant? = null,
    val fault: Fault? = null,
    /** 只用来显示，不含令牌。 */
    val host: String = "",
) {
    val server: Boolean get() = os == "server"
}

@Serializable
data class Secret(val token: String, val at: List<String>, /** 电脑证书的指纹，见 [PairLink.print]。 */ val print: String? = null)

/** 和端说话：配对、拿数据。一个端可能有几个地址，挨个试，第一个通的就用它。 */
class EndClient(base: HttpClient, private val visits: Visits? = null, private val allows: (String) -> Boolean = { true }) {
    private fun near(base: HttpClient) = yuliangHttp(base).config { install(HttpTimeout) { connectTimeoutMillis = 4_000; requestTimeoutMillis = 25_000; socketTimeoutMillis = 15_000 } }
    private val open = near(base)
    private val pinned = ConcurrentHashMap<String, HttpClient>()
    private fun http(print: String?) = if (print == null) open else pinned.getOrPut(print) { near(only(print, visits)) }

    /** 用配对码换令牌。返回令牌，和真正通了的那个地址。 */
    suspend fun claim(link: PairLink, phone: String): Pair<String, String> {
        // 先问一句在不在，免得把只能用一次的配对码发给别的设备
        val http = http(link.print)
        val at = usable(link.at).firstOrNull { at -> quietly { http.get("$at/healthz").let { it.status.isSuccess() && it.bodyAsText().trim() == "ok" } } == true } ?: throw FaultException(Fault.UNREACHABLE)
        return told { SyncApi.claim(http, at, ClaimRequest(link.code, phone, "android")) }.token to at
    }

    /** 拿一份数据，返回数据和这次通了的地址，下次先试它。 */
    suspend fun state(secret: Secret, cursor: String?): Pair<StateReply, String> {
        val http = http(secret.print)
        for (at in usable(secret.at)) {
            try { return told { SyncApi(http, at, secret.token).state(cursor) } to at } catch (e: FaultException) { if (e.fault != Fault.UNREACHABLE) throw e }
        }
        throw FaultException(Fault.UNREACHABLE)
    }

    private fun usable(at: List<String>): List<String> {
        val right = at.filter { YuliangApi.check(it) == null }.ifEmpty { throw FaultException(Fault.ADDRESS) }
        return right.filter(allows).ifEmpty { throw FaultException(Fault.LOCAL_NETWORK) }
    }

    private suspend fun <T> quietly(block: suspend () -> T): T? = try { block() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }

    private suspend fun <T> told(block: suspend () -> T): T = try { block() } catch (e: ApiException) {
        throw FaultException(when (e.status) { 401, 403 -> Fault.REVOKED; 404 -> Fault.OLD; 410 -> Fault.EXPIRED; else -> Fault.OTHER })
    } catch (e: CancellationException) { throw e } catch (_: Exception) {
        // 连不上，或者这个地址现在是别的设备、答的不是这套格式，都当成没通
        throw FaultException(Fault.UNREACHABLE)
    }

    companion object {
        /** 显示用：去掉 http://，默认端口不写。 */
        fun host(address: String): String = runCatching { Url(address).let { if (it.port == it.protocol.defaultPort) it.host else "${it.host}:${it.port}" } }.getOrDefault(address)
    }
}
