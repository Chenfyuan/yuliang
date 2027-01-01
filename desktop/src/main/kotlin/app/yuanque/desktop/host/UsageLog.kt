package app.yuanque.desktop.host

import app.yuliang.model.Provider
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.io.RandomAccessFile
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/**
 * 从 Claude Code 和 Codex 自己留在这台电脑上的会话日志里数用量。只取时间和 token 数，对话内容不看也不留。
 * 反复读的缓存不算：同一段内容每问一句都会重读一遍，算进去数字会大几十倍，看不出真正做了多少事。
 */
class UsageLog(private val claude: File = File(System.getenv("CLAUDE_CONFIG_DIR") ?: "${Home.user}/.claude"), private val codex: File = File(System.getenv("CODEX_HOME") ?: "${Home.user}/.codex")) {
    private class Entry(val hour: Long, val tokens: Long)

    /** 读过的一个文件。日志只会往后加，下次从上次的地方接着读。 */
    private class Seen {
        var offset = 0L
        /** Codex 记的是累计数，要减去上一次的。 */
        var total = 0L
        /** 同一条消息会写好几行，续接的会话还会把旧消息抄一遍，按编号只算一次。 */
        val entries = HashMap<String, Entry>()

        fun put(id: String, at: Instant, tokens: Long) {
            if (tokens > 0 && tokens > (entries[id]?.tokens ?: 0)) entries[id] = Entry(at.epochSeconds / 3600, tokens)
        }
    }

    private val files = HashMap<String, Seen>()

    /** 这个账户最近 31 天每个钟头的用量。第一次要把日志读一遍，之后只读新增的。目录里没有日志就是空的。 */
    @Synchronized
    fun read(account: LocalAccount, now: Instant): Map<Instant, Long> {
        val since = now - 31.days
        val (dir, take) = when (account.provider) {
            Provider.CLAUDE_CODE -> File(account.dir?.let(::File) ?: claude, "projects") to ::claudeLine
            Provider.CODEX -> File(account.dir?.let(::File) ?: codex, "sessions") to ::codexLine
            else -> return emptyMap()
        }
        val once = HashMap<String, Entry>()
        val logs = dir.walkTopDown().onFail { _, _ -> }.filter { it.isFile && it.name.endsWith(".jsonl") && it.lastModified() >= since.toEpochMilliseconds() }.toList()
        for (file in logs) {
            val seen = files[file.path]?.takeIf { file.length() >= it.offset } ?: Seen().also { files[file.path] = it }
            if (file.length() > seen.offset) runCatching { follow(file, seen, take) }
            for ((id, entry) in seen.entries) if (entry.tokens > (once[id]?.tokens ?: 0)) once[id] = entry
        }
        files.keys.removeAll(files.keys.filter { it.startsWith(dir.path + "/") } - logs.map { it.path }.toSet())
        return once.values.groupBy { it.hour }.map { (hour, some) -> Instant.fromEpochSeconds(hour * 3600) to some.sumOf { it.tokens } }.filter { it.first >= since }.toMap()
    }

    /** 从上次的地方读到最后一个完整的行。日志可能有几百 MB，一块一块地过，不整个读进来。 */
    private fun follow(file: File, seen: Seen, take: (String, Seen) -> Unit) = RandomAccessFile(file, "r").use { f ->
        f.seek(seen.offset)
        var buffer = ByteArray(1 shl 20)
        var held = 0
        while (true) {
            val read = f.read(buffer, held, buffer.size - held)
            if (read <= 0) break
            held += read
            var done = 0
            var i = held - read
            while (i < held) {
                if (buffer[i] == '\n'.code.toByte()) {
                    if (MARKS.any { contains(buffer, done, i, it) }) take(String(buffer, done, i - done), seen)
                    done = i + 1
                }
                i++
            }
            seen.offset += done
            buffer.copyInto(buffer, 0, done, held)
            held -= done
            // 一行比缓冲区还长，换个大的
            if (held == buffer.size) buffer = buffer.copyOf(buffer.size * 2)
        }
    }

    /** type 是 assistant 的行里有这条消息的编号、模型和 token 数。 */
    private fun claudeLine(line: String, seen: Seen) {
        val root = parse(line) ?: return
        val message = root["message"] as? JsonObject ?: return
        val usage = message["usage"] as? JsonObject ?: return
        // 用 CC Switch 之类换成别家的模型时，用的不是 Claude 的额度
        if (root.text("type") != "assistant" || message.text("model")?.startsWith("claude", ignoreCase = true) != true) return
        val at = root.at() ?: return
        seen.put(message.text("id") ?: root.text("uuid") ?: "$at", at, usage.number("input_tokens") + usage.number("cache_creation_input_tokens") + usage.number("output_tokens"))
    }

    /** token_count 事件里有到目前为止的累计数。 */
    private fun codexLine(line: String, seen: Seen) {
        val root = parse(line) ?: return
        val payload = root["payload"] as? JsonObject ?: return
        val usage = (payload["info"] as? JsonObject)?.get("total_token_usage") as? JsonObject ?: return
        val at = root.at() ?: return
        if (payload.text("type") != "token_count") return
        val total = usage.number("input_tokens") - usage.number("cached_input_tokens") + usage.number("output_tokens")
        // 压缩过上下文后累计数可能从头来
        val spent = if (total >= seen.total) total - seen.total else total
        seen.total = total
        seen.put("$at:$total", at, spent)
    }

    private companion object {
        val MARKS = listOf("\"output_tokens\"".toByteArray(), "\"total_token_usage\"".toByteArray())

        fun contains(bytes: ByteArray, from: Int, to: Int, mark: ByteArray): Boolean {
            var i = from
            while (i <= to - mark.size) {
                if (bytes[i] == mark[0]) {
                    var j = 1
                    while (j < mark.size && bytes[i + j] == mark[j]) j++
                    if (j == mark.size) return true
                }
                i++
            }
            return false
        }

        fun parse(line: String) = runCatching { Json.parseToJsonElement(line) as? JsonObject }.getOrNull()
        fun JsonObject.text(key: String) = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
        fun JsonObject.number(key: String) = (get(key) as? JsonPrimitive)?.longOrNull?.coerceAtLeast(0) ?: 0
        fun JsonObject.at() = text("timestamp")?.let { runCatching { Instant.parse(it) }.getOrNull() }
    }
}
