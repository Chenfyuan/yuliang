package app.yuanque.desktop.host

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.StandardProtocolFamily
import java.net.StandardSocketOptions
import java.nio.channels.Channels
import java.nio.channels.ClosedChannelException
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/** 手机发来的一个请求。[query] 是问号后面那一段，[token] 是 Authorization 里的令牌。 */
class Asked(val method: String, val path: String, val query: String?, val token: String?, val body: String)

class Said(val status: Int, val text: String = "", val type: String = "text/plain; charset=utf-8")

/**
 * 在局域网里听着，读一个请求、答一次就断开。只听 IPv4，二维码里给的也只有 IPv4 地址。
 * 不用 JDK 自带的 HttpServer：它要先读完请求才轮到我们看是谁，外面乱发一通也会收到它回的 400。
 */
class Endpoint private constructor(private val door: ServerSocketChannel, private val near: (InetAddress) -> Boolean, private val answer: (Asked) -> Said) {
    val port: Int = (door.localAddress as InetSocketAddress).port

    private val room = Semaphore(MOST)
    private val guests = ConcurrentHashMap.newKeySet<SocketChannel>()
    private val workers = Executors.newCachedThreadPool { Thread(it, "phones").apply { isDaemon = true } }
    private val clock = Executors.newSingleThreadScheduledExecutor { Thread(it, "phones-clock").apply { isDaemon = true } }

    init { workers.execute(::listen) }

    /** 马上停，正连着的也断开。 */
    fun close() {
        door.close()
        guests.forEach { runCatching { it.close() } }
        workers.shutdownNow()
        clock.shutdownNow()
    }

    private fun listen() {
        while (true) {
            val guest = try { door.accept() } catch (_: ClosedChannelException) { return } catch (_: IOException) { Thread.sleep(200); continue }
            // 不是局域网来的，一个字节也不回
            val welcome = runCatching { near((guest.remoteAddress as InetSocketAddress).address) }.getOrDefault(false)
            if (!welcome || !room.tryAcquire()) { runCatching { guest.close() }; continue }
            guests += guest
            try {
                workers.execute { try { serve(guest) } catch (_: IOException) { /* 手机走开了 */ } finally { leave(guest) } }
            } catch (_: java.util.concurrent.RejectedExecutionException) { leave(guest); return }
        }
    }

    private fun leave(guest: SocketChannel) { guests -= guest; runCatching { guest.close() }; room.release() }

    private fun serve(guest: SocketChannel) {
        // 连上来不说话的，或者拿得太慢的，到时间就断开
        val limit = clock.schedule({ runCatching { guest.close() } }, PATIENCE, TimeUnit.SECONDS)
        try {
            val from = Channels.newInputStream(guest).buffered()
            val (asked, problem) = read(from)
            val said = if (asked == null) Said(problem) else try { answer(asked) } catch (_: Exception) { Said(500) }
            val body = said.text.toByteArray()
            val head = "HTTP/1.1 ${said.status} ${REASONS[said.status].orEmpty()}\r\nContent-Type: ${said.type}\r\nContent-Length: ${body.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n"
            Channels.newOutputStream(guest).write(head.toByteArray(Charsets.US_ASCII) + body)
            guest.shutdownOutput()
            // 没读完就断开，对方可能连回答都收不到，所以把剩下的读掉一些，最多再等两秒
            if (asked == null) { clock.schedule({ runCatching { guest.close() } }, 2, TimeUnit.SECONDS); from.readNBytes(MOST_BODY) }
        } finally { limit.cancel(false) }
    }

    /** 读不懂的返回该回的状态码。 */
    private fun read(from: InputStream): Pair<Asked?, Int> {
        var left = MOST_HEAD
        fun line(): String? {
            val bytes = ByteArrayOutputStream()
            while (left-- > 0) when (val b = from.read()) { -1 -> return null; '\n'.code -> return bytes.toString(Charsets.ISO_8859_1).removeSuffix("\r"); else -> bytes.write(b) }
            return null
        }
        val (method, target) = line()?.split(' ')?.takeIf { it.size == 3 && it[2].startsWith("HTTP/1.") } ?: return null to 400
        val heads = HashMap<String, String>()
        while (true) {
            val one = line() ?: return null to 400
            if (one.isEmpty()) break
            val colon = one.indexOf(':').takeIf { it > 0 } ?: return null to 400
            heads[one.take(colon).lowercase()] = one.drop(colon + 1).trim()
        }
        val body = ByteArrayOutputStream()
        fun take(n: Int) = from.readNBytes(n).also(body::write).size == n
        // 说好了多长就读那么长，没说的一段一段地收
        if (heads["transfer-encoding"].equals("chunked", true)) while (true) {
            val size = line()?.substringBefore(';')?.trim()?.toIntOrNull(16)?.takeIf { it >= 0 } ?: return null to 400
            if (size > MOST_BODY - body.size()) return null to 413
            if (size == 0) break
            if (!take(size) || line() != "") return null to 400
        } else {
            val size = (heads["content-length"] ?: "0").toLongOrNull()?.takeIf { it >= 0 } ?: return null to 400
            if (size > MOST_BODY) return null to 413
            if (!take(size.toInt())) return null to 400
        }
        val token = heads["authorization"]?.takeIf { it.startsWith("Bearer ", true) }?.drop(7)?.trim()
        return Asked(method, target.substringBefore('?'), target.substringAfter('?', "").ifEmpty { null }, token, body.toString(Charsets.UTF_8)) to 200
    }

    companion object {
        private const val MOST = 16
        private const val MOST_HEAD = 16 * 1024
        private const val MOST_BODY = 64 * 1024
        private const val PATIENCE = 30L
        private val REASONS = mapOf(200 to "OK", 400 to "Bad Request", 401 to "Unauthorized", 403 to "Forbidden", 404 to "Not Found", 405 to "Method Not Allowed", 410 to "Gone", 413 to "Content Too Large", 500 to "Internal Server Error")

        /** 端口是 0 时由系统挑一个空着的。开不了返回 null。 */
        fun open(port: Int, near: (InetAddress) -> Boolean = Lan::isNear, answer: (Asked) -> Said): Endpoint? = try {
            val door = ServerSocketChannel.open(StandardProtocolFamily.INET)
            try { door.setOption(StandardSocketOptions.SO_REUSEADDR, true).bind(InetSocketAddress(port)); Endpoint(door, near, answer) } catch (e: IOException) { door.close(); throw e }
        } catch (_: IOException) { null }
    }
}
