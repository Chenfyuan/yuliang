package app.yuanque.data

import io.ktor.client.plugins.api.Send
import io.ktor.client.plugins.api.createClientPlugin
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import java.io.File

/** 连过一次网：几点、连了谁、成没成。[code] 是对方回的状态码，0 是没连上。 */
data class Visit(val at: Instant, val host: String, val code: Int) {
    val reached: Boolean get() = code != 0
    val fine: Boolean get() = code in 200..299
}

/**
 * 联网记录。只记时间、域名和成没成，不记 Key、不记完整的网址、不记对方回了什么。
 * 只存在这台手机里，留 7 天，随时能清空。每行一条，新的接在后面。
 */
class Visits(private val file: File, private val clock: () -> Instant = { Clock.System.now() }) {
    private val list = ArrayDeque<Visit>()
    private var loaded = false

    @Synchronized fun add(host: String, code: Int) {
        load()
        val visit = Visit(Instant.fromEpochSeconds(clock().epochSeconds), host, code)
        list += visit
        runCatching { file.parentFile?.mkdirs(); file.appendText(line(visit)) }
        if (list.size > MOST + 500) tidy()
    }

    /** 新的在前。 */
    @Synchronized fun all(): List<Visit> { load(); val from = clock() - KEEP; return list.filter { it.at > from }.asReversed() }

    @Synchronized fun clear() { loaded = true; list.clear(); file.delete() }

    private fun load() {
        if (loaded) return
        loaded = true
        runCatching { file.forEachLine { row -> row.split(' ').takeIf { it.size == 3 }?.let { (at, code, host) -> list += Visit(Instant.fromEpochSeconds(at.toLong()), host, code.toInt()) } } }
        if (list.size > MOST || list.firstOrNull()?.let { it.at < clock() - KEEP } == true) tidy()
    }

    private fun tidy() {
        val from = clock() - KEEP
        val kept = list.filter { it.at > from }.takeLast(MOST)
        list.clear()
        list += kept
        runCatching { File(file.path + ".tmp").let { it.writeText(kept.joinToString("", transform = ::line)); it.renameTo(file) } }
    }

    private fun line(v: Visit) = "${v.at.epochSeconds} ${v.code} ${v.host}\n"

    companion object {
        val KEEP = 7.days
        private const val MOST = 5000
    }
}

/** 装在每一个连网的客户端上，所以一次也漏不掉。 */
fun watcher(visits: Visits) = createClientPlugin("Visits") {
    on(Send) { request ->
        val host = request.url.run { if (port == 0 || port == protocol.defaultPort) host else "$host:$port" }
        try { proceed(request).also { visits.add(host, it.response.status.value) } } catch (e: Throwable) { visits.add(host, 0); throw e }
    }
}
