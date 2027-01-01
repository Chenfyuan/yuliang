package app.yuliang.server

import app.yuliang.model.Reading
import app.yuliang.net.BalanceApi
import app.yuliang.net.yuliangHttp
import io.ktor.client.HttpClient
import io.ktor.client.engine.java.Java
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.contentLength
import io.ktor.server.request.header
import io.ktor.server.request.receiveText
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import org.slf4j.LoggerFactory
import java.io.File
import java.net.InetAddress
import kotlin.system.exitProcess
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

private val log = LoggerFactory.getLogger("yuanque")
private const val MAX_BODY = 1_000_000L

fun main(args: Array<String>) {
    val dir = File(System.getenv("YUANQUE_DATA") ?: "data").apply { mkdirs() }
    val book = Book(File(dir, "yuanque.db").path)
    when (args.firstOrNull()) {
        null, "serve" -> serve(book)
        "pair" -> pair(book, args.getOrNull(1))
        "list" -> book.peers().filter { it.os != "server" }.forEach { println("${it.id}  ${it.name}  ${if (it.role == Book.PHONE) "手机，只能看" else "电脑"}  ${it.seenAt?.let { at -> "上次来过 $at" } ?: "还没来过"}") }
        "remove" -> println(if (args.getOrNull(1)?.toLongOrNull()?.let(book::remove) == true) "断开了" else "没有这个编号，用 list 看看")
        else -> usage()
    }
}

/** 码单独占一行写到标准输出，别的话写到标准错误，方便脚本里取。 */
private fun pair(book: Book, role: String?) {
    if (role != Book.PHONE && role != Book.COMPUTER) usage()
    val (code, _) = book.pairCode(role)
    println(code)
    System.err.println("10 分钟内有效，只能用一次。在${if (role == Book.PHONE) "手机" else "电脑"}上的圆缺里填后端的地址和这个配对码。")
}

private fun usage(): Nothing {
    System.err.println(
        """
        用法：yuanque-server [serve]        跑起来
              yuanque-server pair computer  给一台电脑要配对码，它能推数据也能看
              yuanque-server pair phone     给一部手机要配对码，它只能看
              yuanque-server list           连着哪些设备
              yuanque-server remove 编号    断开一台
        """.trimIndent(),
    )
    exitProcess(2)
}

private fun serve(book: Book) {
    val host = System.getenv("YUANQUE_HOST") ?: "127.0.0.1"
    val port = System.getenv("YUANQUE_PORT")?.toInt() ?: 8787
    val name = written("YUANQUE_NAME") ?: runCatching { InetAddress.getLocalHost().hostName }.getOrDefault("server")
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    watchBalances(scope, book, name)
    scope.launch { while (true) { runCatching { book.prune() }.onFailure { log.warn("清理旧读数失败", it) }; delay(6.hours) } }
    log.info("监听 $host:$port，连着 ${book.peers().count { it.os != "server" }} 台设备")
    embeddedServer(CIO, port = port, host = host) { yuanque(book, name) }.start(wait = true)
}

/**
 * 给人看的环境变量。很多服务器的语言环境不是 UTF-8（没设，或者设了却没装），Java 会把里面的中文全读成问号方块，
 * 所以在 Linux 上自己去读原样的字节。读不到，或者写的不是 UTF-8，再听 Java 的。
 */
internal fun written(name: String, raw: File = File("/proc/self/environ")): String? {
    val line = runCatching { raw.readBytes().toString(Charsets.ISO_8859_1) }.getOrNull()?.split('\u0000')?.firstOrNull { it.startsWith("$name=") }
    val value = line?.substringAfter('=')?.toByteArray(Charsets.ISO_8859_1)?.let { runCatching { it.decodeToString(throwOnInvalidSequence = true) }.getOrNull() }
    return (value ?: System.getenv(name))?.trim()?.ifEmpty { null }
}

/** 后端也能自己查余额，Key 从环境变量读，没设就不查。查来的当成后端这台电脑上的账户。 */
private fun watchBalances(scope: CoroutineScope, book: Book, name: String) {
    val api = BalanceApi(yuliangHttp(HttpClient(Java)))
    val jobs: List<Pair<String, suspend (Instant) -> List<Reading>>> = listOfNotNull(
        System.getenv("OPENROUTER_API_KEY")?.takeIf { it.isNotBlank() }?.let { key -> "OPENROUTER" to { now -> api.openRouter(key, now) } },
        System.getenv("DEEPSEEK_API_KEY")?.takeIf { it.isNotBlank() }?.let { key -> "DEEPSEEK" to { now -> api.deepSeek(key, now) } },
    )
    if (jobs.isEmpty()) return
    val accounts = JsonArray(jobs.map { (provider, _) -> obj("id" to book.ownAccount(provider), "provider" to provider) })
    for ((provider, fetch) in jobs) scope.launch {
        while (true) {
            runCatching {
                val readings = fetch(Clock.System.now()).map { obj("account" to book.ownAccount(provider), "window" to "BALANCE", "observedAt" to it.observedAt.toString(), "source" to "OFFICIAL_API", "balance" to it.balance, "unit" to it.unit) }
                book.push(book.self(name), JsonObject(mapOf("device" to obj("name" to name, "os" to "server"), "accounts" to accounts, "readings" to JsonArray(readings))))
            }.onFailure { log.warn("查询 $provider 余额失败：${it.message}") }
            delay(10.minutes)
        }
    }
}

private fun obj(vararg fields: Pair<String, Any?>) = JsonObject(fields.filter { it.second != null }.associate { (k, v) -> k to if (v is Number) JsonPrimitive(v) else JsonPrimitive(v.toString()) })

/** 接口见 docs/同步.md。 */
fun Application.yuanque(book: Book, name: String) {
    suspend fun ApplicationCall.say(body: JsonObject) = respondText(body.toString(), ContentType.Application.Json)
    suspend fun ApplicationCall.body(): JsonObject? = runCatching { Json.parseToJsonElement(receiveText()) as? JsonObject }.getOrNull()
    /** 认出是谁。认不出、或者手机想做电脑的事，直接回绝。 */
    suspend fun ApplicationCall.peer(computer: Boolean = false): Peer? {
        val token = request.header("Authorization")?.takeIf { it.startsWith("Bearer ", ignoreCase = true) }?.drop(7)?.trim()
        val peer = token?.let(book::peerOf)
        if (peer == null) respond(HttpStatusCode.Unauthorized)
        else if (computer && peer.role != Book.COMPUTER) { respond(HttpStatusCode.Forbidden); return null }
        return peer
    }
    suspend fun ApplicationCall.tooBig(): Boolean = (request.contentLength() ?: Long.MAX_VALUE).let { it > MAX_BODY }.also { if (it) respond(HttpStatusCode.PayloadTooLarge) }

    routing {
        get("/healthz") { call.respondText("ok") }
        get("/v2/state") {
            call.peer() ?: return@get
            call.say(book.state(name, call.request.queryParameters["after"]))
        }
        post("/v2/push") {
            val peer = call.peer(computer = true) ?: return@post
            if (call.tooBig()) return@post
            val accepted = call.body()?.let { book.push(peer, it) } ?: return@post call.respond(HttpStatusCode.BadRequest)
            call.say(obj("accepted" to accepted))
        }
        post("/v2/pair") {
            call.peer(computer = true) ?: return@post
            val role = if ((call.body()?.get("for") as? JsonPrimitive)?.contentOrNull == Book.COMPUTER) Book.COMPUTER else Book.PHONE
            val (code, until) = book.pairCode(role)
            call.say(obj("code" to code, "expiresAt" to until.toString()))
        }
        post("/v2/pair/claim") {
            if (call.tooBig()) return@post
            val body = call.body()
            fun text(key: String) = (body?.get(key) as? JsonPrimitive)?.contentOrNull?.trim()?.take(60)?.takeIf { it.isNotEmpty() }
            val (code, device, os) = Triple(text("code"), text("name"), text("os"))
            if (code == null || device == null || os == null) return@post call.respond(HttpStatusCode.BadRequest)
            val (token, role) = book.claim(code, device, os) ?: return@post call.respond(HttpStatusCode.Gone)
            call.say(buildJsonObject { put("token", JsonPrimitive(token)); put("for", JsonPrimitive(role)) })
        }
    }
}
