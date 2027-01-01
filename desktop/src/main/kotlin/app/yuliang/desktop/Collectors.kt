package app.yuliang.desktop

import app.yuliang.model.Reading
import app.yuliang.parse.ClaudeStatusLine
import app.yuliang.parse.Codex
import app.yuliang.parse.KiroUsage
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.time.Clock
import kotlin.time.Instant

/** 读状态栏脚本存下的最新一份用量。 */
class ClaudeCollector(private val home: Home) {
    private var seen = 0L

    fun poll(): List<Reading> {
        val file = home.file(ClaudeSetup.DATA)
        val modified = runCatching { Files.getLastModifiedTime(file).toMillis() }.getOrNull() ?: return emptyList()
        if (modified == seen) return emptyList()
        seen = modified
        return ClaudeStatusLine.parse(runCatching { Files.readString(file) }.getOrDefault(""), Instant.fromEpochMilliseconds(modified))
    }
}

class CodexCollector(private val dir: File = File(System.getenv("CODEX_HOME") ?: "${Home.user}/.codex")) {
    private var seen: Pair<String, Long>? = null

    val installed: Boolean get() = dir.isDirectory

    /** 从最近的几个会话日志里找最新的一条额度记录。日志可能很大，只读末尾。 */
    fun pollLogs(): List<Reading> {
        val files = recentLogs()
        val newest = files.firstOrNull() ?: return emptyList()
        val mark = newest.path to newest.length()
        if (mark == seen) return emptyList()
        seen = mark
        return files.map { lastReading(it) }.filter { it.isNotEmpty() }.maxByOrNull { it.first().observedAt }.orEmpty()
    }

    private fun recentLogs(): List<File> {
        fun newestFirst(d: File) = d.listFiles { f -> f.isDirectory && f.name.all(Char::isDigit) }?.sortedByDescending { it.name }.orEmpty()
        val days = newestFirst(File(dir, "sessions")).asSequence().flatMap { newestFirst(it) }.flatMap { newestFirst(it) }.take(8)
        return days.flatMap { d -> d.listFiles { f -> f.name.endsWith(".jsonl") }.orEmpty().asSequence() }
            .sortedByDescending { it.lastModified() }.take(5).toList()
    }

    private fun lastReading(file: File): List<Reading> = runCatching {
        RandomAccessFile(file, "r").use { raf ->
            val size = minOf(raf.length(), TAIL)
            val bytes = ByteArray(size.toInt())
            raf.seek(raf.length() - size)
            raf.readFully(bytes)
            String(bytes).lineSequence().toList().asReversed().firstNotNullOfOrNull { Codex.parseLogLine(it).ifEmpty { null } }
        }
    }.getOrNull().orEmpty()

    sealed interface Answer {
        data class Readings(val list: List<Reading>) : Answer
        data class Problem(val text: String) : Answer
    }

    /** 问官方 CLI 自带的 app-server 要当前额度，登录由 Codex 自己处理，我们拿不到也不需要令牌。 */
    fun ask(): Answer {
        val program = Commands.find("codex") ?: return Answer.Problem("没找到 codex 命令，只读会话日志")
        val process = runCatching {
            ProcessBuilder(Commands.launch(program) + "app-server").directory(Home.user)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .apply { environment()["PATH"] = Commands.path }.start()
        }.getOrElse { return Answer.Problem("codex 启动不了") }
        val answers = ArrayBlockingQueue<String>(64)
        thread(isDaemon = true) { runCatching { process.inputStream.bufferedReader().forEachLine { answers.offer(it) } } }
        try {
            val out = process.outputStream.bufferedWriter()
            fun send(line: String) { out.write(line); out.newLine(); out.flush() }
            send("""{"id":1,"method":"initialize","params":{"clientInfo":{"name":"yuliang","title":"Yuliang","version":"$APP_VERSION"}}}""")
            if (waitFor(answers, 1) == null) return Answer.Problem("codex 没有回应")
            send("""{"method":"initialized"}""")
            send("""{"id":2,"method":"account/rateLimits/read"}""")
            val reply = waitFor(answers, 2) ?: return Answer.Problem("codex 没有回应")
            val readings = Codex.parseRateLimitsResponse(reply, Clock.System.now())
            return when {
                readings.isNotEmpty() -> Answer.Readings(readings)
                "authentication required" in reply -> Answer.Problem("codex 还没登录 ChatGPT 账号")
                else -> Answer.Problem("codex 没给出额度")
            }
        } catch (_: java.io.IOException) {
            return Answer.Problem("codex 提前退出了")
        } finally {
            process.descendants().forEach { it.destroy() }
            process.destroy()
            if (!process.waitFor(2, TimeUnit.SECONDS)) process.destroyForcibly()
        }
    }

    private fun waitFor(answers: ArrayBlockingQueue<String>, id: Int): String? {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (true) {
            val line = answers.poll(deadline - System.nanoTime(), TimeUnit.NANOSECONDS) ?: return null
            if (Codex.replyId(line) == id) return line
        }
    }

    private companion object {
        const val TAIL = 1_000_000L
    }
}

/** kiro-cli 没有专门的用量命令，只能让它执行 /usage。--v2 保证这是本地命令，不会当成提问发给模型。 */
class KiroCollector {
    fun ask(): CodexCollector.Answer {
        val program = Commands.find("kiro-cli") ?: return CodexCollector.Answer.Problem("没找到 kiro-cli 命令")
        val result = Commands.run(program, "chat", "--no-interactive", "/usage", "--v2", seconds = 40)
            ?: return CodexCollector.Answer.Problem("kiro-cli 没有回应")
        val readings = KiroUsage.parse(result.out + "\n" + result.err, Clock.System.now())
        return when {
            readings.isNotEmpty() -> CodexCollector.Answer.Readings(readings)
            result.code != 0 -> CodexCollector.Answer.Problem("kiro-cli 报错，可能没登录或版本太旧")
            else -> CodexCollector.Answer.Problem("没认出 kiro-cli 打印的用量")
        }
    }
}
