package app.yuliang.server

import app.yuliang.model.Reading
import app.yuliang.net.BalanceApi
import app.yuliang.net.PushRequest
import app.yuliang.net.PushResponse
import app.yuliang.net.wireJson
import app.yuliang.net.yuliangHttp
import io.ktor.client.HttpClient
import io.ktor.client.engine.java.Java
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.UserIdPrincipal
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.bearer
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.request.contentLength
import io.ktor.server.request.receive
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
import org.slf4j.LoggerFactory
import java.io.File
import kotlin.system.exitProcess
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

private val log = LoggerFactory.getLogger("yuliang")
private const val MAX_BODY = 1_000_000L

fun main(args: Array<String>) {
    val dir = File(System.getenv("YULIANG_DATA") ?: "data").apply { mkdirs() }
    val store = Store(File(dir, "yuliang.db").path)
    when (args.firstOrNull()) {
        null, "serve" -> serve(store)
        "device" -> device(store, args.drop(1))
        else -> usage()
    }
}

private fun device(store: Store, args: List<String>) = when {
    args.size == 2 && args[0] == "add" -> {
        if (args[1] in store.devices()) { System.err.println("已经有叫 ${args[1]} 的设备，先 remove 再重新添加"); exitProcess(1) }
        println(store.addDevice(args[1]))
        System.err.println("这是 ${args[1]} 的令牌，只显示这一次，填进 App 的设置里。")
    }
    args.size == 2 && args[0] == "remove" -> println(if (store.removeDevice(args[1])) "已吊销 ${args[1]}" else "没有叫 ${args[1]} 的设备")
    args.size == 1 && args[0] == "list" -> store.devices().forEach(::println)
    else -> usage()
}

private fun usage(): Nothing {
    System.err.println("用法：yuliang-server [serve] | device add 名字 | device remove 名字 | device list")
    exitProcess(2)
}

private fun serve(store: Store) {
    val host = System.getenv("YULIANG_HOST") ?: "127.0.0.1"
    val port = System.getenv("YULIANG_PORT")?.toInt() ?: 8787
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    pollBalances(scope, store)
    scope.launch { while (true) { runCatching { store.prune() }.onFailure { log.warn("清理旧读数失败", it) }; delay(6.hours) } }
    log.info("监听 $host:$port，已登记 ${store.devices().size} 台设备")
    embeddedServer(CIO, port = port, host = host) { yuliang(store) }.start(wait = true)
}

/** Key 从环境变量读，没设就不查。 */
private fun pollBalances(scope: CoroutineScope, store: Store) {
    val api = BalanceApi(yuliangHttp(HttpClient(Java)))
    val jobs: List<Pair<String, suspend (Instant) -> List<Reading>>> = listOfNotNull(
        System.getenv("OPENROUTER_API_KEY")?.takeIf { it.isNotBlank() }?.let { key -> "OpenRouter" to { now -> api.openRouter(key, now) } },
        System.getenv("DEEPSEEK_API_KEY")?.takeIf { it.isNotBlank() }?.let { key -> "DeepSeek" to { now -> api.deepSeek(key, now) } },
    )
    for ((name, fetch) in jobs) scope.launch {
        while (true) {
            runCatching { store.add(fetch(Clock.System.now())) }.onFailure { log.warn("查询 $name 余额失败：${it.message}") }
            delay(10.minutes)
        }
    }
}

fun Application.yuliang(store: Store) {
    install(ContentNegotiation) { json(wireJson) }
    install(Authentication) {
        bearer("device") { authenticate { store.deviceOf(it.token)?.let(::UserIdPrincipal) } }
    }
    routing {
        get("/healthz") { call.respondText("ok") }
        authenticate("device") {
            post("/v1/readings") {
                val length = call.request.contentLength()
                if (length == null || length > MAX_BODY) return@post call.respond(HttpStatusCode.PayloadTooLarge)
                val request = runCatching { call.receive<PushRequest>() }.getOrElse { return@post call.respond(HttpStatusCode.BadRequest) }
                call.respond(PushResponse(store.add(request.readings)))
            }
            get("/v1/readings") {
                val since = call.request.queryParameters["since"]?.let {
                    runCatching { Instant.parse(it) }.getOrElse { return@get call.respond(HttpStatusCode.BadRequest) }
                }
                call.respond(store.readings(since))
            }
        }
    }
}
