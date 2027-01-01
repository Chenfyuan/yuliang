package app.yuanque.desktop.host

import app.yuliang.model.Provider
import app.yuliang.model.Reading
import app.yuliang.model.Trouble
import app.yuliang.parse.ClaudeStatusLine
import app.yuliang.parse.ClaudeUsage
import app.yuliang.parse.Codex
import app.yuliang.parse.Copilot
import app.yuliang.parse.Grok
import app.yuliang.parse.KiroUsage
import app.yuliang.parse.Plans
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.attribute.FileTime
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.time.Clock

/** 没问到的原因。怎么说在语言文件里，同步给别的设备时用 [trouble]。 */
enum class Problem(val trouble: Trouble) {
    /** 这台电脑上没装，不算出错。 */
    MISSING(Trouble.NOT_INSTALLED),
    SILENT(Trouble.FAILED),
    /** 有回应，但暂时没有数字。 */
    NO_NUMBERS(Trouble.FAILED),
    /** 打印的东西认不出来，多半是它改了格式。 */
    UNREADABLE(Trouble.FAILED),
    SIGNED_OUT(Trouble.SIGNED_OUT),
    TOO_OLD(Trouble.TOO_OLD),
    /** Claude Code 被切到了别的供应商。 */
    SWITCHED(Trouble.OTHER_PROVIDER),
    NO_PLAN(Trouble.NO_PLAN),
    /** 没有 codex 命令，只看会话日志，有新对话才有新数字。不算读不到。 */
    LOGS_ONLY(Trouble.NOT_INSTALLED),
    BAD_KEY(Trouble.BAD_KEY),
    /** OpenRouter 的 Key 没设额度上限，查不到余额。 */
    NO_LIMIT(Trouble.FAILED),
    OFFLINE(Trouble.FAILED),
}

/** 问一次的结果。[problem] 为空就是拿到了读数。 */
data class Answer(val readings: List<Reading> = emptyList(), val problem: Problem? = null, val fix: Fix? = null, val plan: String? = null)

/** 读状态栏脚本存下的最新用量。 */
class ClaudeCollector(private val home: Home) {
    private var seen: FileTime? = null

    fun poll(): List<Reading> {
        val file = home.file(ClaudeSetup.DATA)
        val at = runCatching { Files.getLastModifiedTime(file) }.getOrNull() ?: return emptyList()
        if (at == seen) return emptyList()
        seen = at
        return home.read(ClaudeSetup.DATA)?.let { ClaudeStatusLine.parse(it, kotlin.time.Instant.fromEpochMilliseconds(at.toMillis())) }.orEmpty()
    }
}

/**
 * 官方的 Claude Code 终端版，只装好、登录过就行，不用开着。让它自己执行 /usage，登录和令牌都由它管。
 * 桌面 App 和 VS Code 插件里的 Claude Code 不对外提供命令，但套餐额度是同一份，从这里查到的数字一样准。
 */
class ClaudeCli(private val home: Home) {
    /** 套餐不会天天变，开着的时候问一次就够。 */
    private val plans = mutableMapOf<String, String>()

    fun find(): File? = Commands.find("claude")

    private fun envOf(account: LocalAccount) = account.dir?.let { mapOf("CLAUDE_CONFIG_DIR" to it) }.orEmpty()

    /** --safe-mode 不加载你的 hooks、插件和 MCP，--no-session-persistence 不留会话记录。 */
    private fun usage(program: File, account: LocalAccount, vararg more: String, without: Collection<String> = emptyList()) = Commands.run(
        program, "-p", "/usage", "--output-format", "stream-json", "--verbose", "--safe-mode", "--no-session-persistence", *more,
        seconds = 60, env = envOf(account), without = without, dir = home.dir.toFile(),
    )

    /** 还没加进来的账户也用它看登录成了没有。 */
    fun status(program: File, account: LocalAccount): String = Commands.run(program, "auth", "status", "--json", env = envOf(account), without = OVERRIDES)?.out.orEmpty()

    fun signOut(program: File, account: LocalAccount) { Commands.run(program, "auth", "logout", env = envOf(account), without = OVERRIDES) }

    fun ask(account: LocalAccount): Answer {
        val program = find() ?: return Answer(problem = Problem.MISSING, fix = Fix.INSTALL_CLAUDE)
        val login = Fix.login(Provider.CLAUDE_CODE, program, account.dir)
        // CC Switch 之类把别家的地址写在用户设置里。这里只问订阅额度，所以先不读用户设置，切走了也照样问得到
        var result = usage(program, account, "--setting-sources", "local", without = OVERRIDES)
        var readings = ClaudeUsage.parse(result?.out.orEmpty(), Clock.System.now())
        var said = result?.said.orEmpty()
        if (readings.isNullOrEmpty()) {
            // 这样问不出来，就照它平时的设置再问一次
            result = usage(program, account) ?: result
            said += result?.said.orEmpty()
            readings = ClaudeUsage.parse(result?.out.orEmpty(), Clock.System.now()) ?: readings
        }
        if (result == null) return Answer(problem = Problem.SILENT)
        if (readings != null && readings.isEmpty()) return Answer(problem = Problem.NO_NUMBERS)
        if (readings != null) return Answer(readings, plan = plans.getOrPut(account.id) { Plans.ofClaude(status(program, account)).orEmpty() }.ifEmpty { null })
        plans -= account.id
        if (ClaudeUsage.isTooOld(said)) return Answer(problem = Problem.TOO_OLD, fix = Fix.update(Provider.CLAUDE_CODE, program))
        val status = Commands.run(program, "auth", "status", "--json", env = envOf(account))?.out.orEmpty()
        return when (ClaudeUsage.loginOf(status)) {
            null -> Answer(problem = Problem.SIGNED_OUT, fix = login)
            "claude.ai" -> Answer(problem = if (Plans.ofClaude(status) == null) Problem.NO_PLAN else Problem.NO_NUMBERS)
            else -> Answer(problem = Problem.SWITCHED, fix = login)
        }
    }

    companion object {
        /**
         * 用了其中任何一个，Claude Code 就不用订阅登录，改用别的供应商或者 API Key。
         * 顺序见 https://code.claude.com/docs/en/authentication 的 Authentication precedence。
         */
        private val OVERRIDES = listOf(
            "CLAUDE_CODE_USE_BEDROCK", "CLAUDE_CODE_USE_VERTEX", "CLAUDE_CODE_USE_FOUNDRY", "ANTHROPIC_AUTH_TOKEN", "ANTHROPIC_API_KEY", "ANTHROPIC_BASE_URL", "ANTHROPIC_PROFILE",
        )
    }
}

class CodexCollector(private val normal: File = File(System.getenv("CODEX_HOME") ?: "${Home.user}/.codex")) {
    private val seen = mutableMapOf<String, Pair<String, Long>>()

    fun find(): File? = Commands.find("codex")

    fun dirOf(account: LocalAccount): File = account.dir?.let(::File) ?: normal
    private fun envOf(account: LocalAccount) = account.dir?.let { mapOf("CODEX_HOME" to it) }.orEmpty()

    fun signedIn(program: File, account: LocalAccount): Boolean = Commands.run(program, "login", "status", env = envOf(account))?.code == 0
    fun signOut(program: File, account: LocalAccount) { Commands.run(program, "logout", env = envOf(account)) }

    /** 从最近的几个会话日志里找最新的一条额度记录。日志可能很大，只读末尾。 */
    fun pollLogs(account: LocalAccount): List<Reading> {
        val files = recentLogs(dirOf(account)).ifEmpty { return emptyList() }
        val mark = files[0].path to files[0].length()
        if (seen.put(account.id, mark) == mark) return emptyList()
        return files.map(::lastReading).filter { it.isNotEmpty() }.maxByOrNull { it[0].observedAt }.orEmpty()
    }

    private fun recentLogs(dir: File): List<File> {
        fun File.newestFirst() = listFiles { f -> f.isDirectory && f.name.all(Char::isDigit) }.orEmpty().sortedByDescending { it.name }
        return File(dir, "sessions").newestFirst().asSequence().flatMap { it.newestFirst() }.flatMap { it.newestFirst() }.take(8)
            .flatMap { it.listFiles { f -> f.name.endsWith(".jsonl") }.orEmpty().asSequence() }.sortedByDescending { it.lastModified() }.take(5).toList()
    }

    private fun lastReading(file: File): List<Reading> = runCatching {
        RandomAccessFile(file, "r").use { f ->
            val size = minOf(f.length(), 1_000_000L).toInt()
            f.seek(f.length() - size)
            String(ByteArray(size).also(f::readFully)).split('\n').asReversed().firstNotNullOfOrNull { line -> Codex.parseLogLine(line).ifEmpty { null } }
        }
    }.getOrNull().orEmpty()

    /** 问官方 CLI 自带的 app-server 要当前额度，登录由 Codex 自己处理，我们拿不到也不需要令牌。 */
    fun ask(account: LocalAccount): Answer {
        val program = find() ?: return Answer(problem = if (dirOf(account).isDirectory) Problem.LOGS_ONLY else Problem.MISSING)
        return Talk.with(listOf(program.path, "app-server"), envOf(account), 25) { talk ->
            fun ask(id: Int, line: String): String? { talk.line(line); return talk.lines().firstOrNull { Codex.replyId(it) == id } }
            ask(1, """{"id":1,"method":"initialize","params":{"clientInfo":{"name":"yuanque","title":"Yuanque","version":"$APP_VERSION"}}}""") ?: return@with null
            talk.line("""{"method":"initialized"}""")
            val reply = ask(2, """{"id":2,"method":"account/rateLimits/read"}""") ?: return@with null
            val readings = Codex.parseRateLimitsResponse(reply, Clock.System.now())
            when {
                readings.isNotEmpty() -> Answer(readings, plan = Plans.ofCodex(reply))
                "authentication required" in reply -> Answer(problem = Problem.SIGNED_OUT, fix = Fix.login(Provider.CODEX, program, account.dir))
                else -> Answer(problem = Problem.NO_NUMBERS)
            }
        } ?: Answer(problem = Problem.SILENT)
    }
}

/** 官方终端版自带的 grok usage --json，2.0 起才有。太旧的会把 usage 当成一句提问发出去，所以先看版本。 */
class GrokCollector {
    fun ask(): Answer {
        val program = Commands.find("grok") ?: return Answer(problem = Problem.MISSING)
        val version = (Commands.run(program, "--version", seconds = 15) ?: return Answer(problem = Problem.SILENT)).said
        val old = Answer(problem = Problem.TOO_OLD, fix = Fix.update(Provider.GROK, program))
        if (!Grok.canTellUsage(version)) return old
        val result = Commands.run(program, "usage", "--json", seconds = 15) ?: return Answer(problem = Problem.SILENT)
        Grok.parse(result.out, Clock.System.now())?.let { (readings, plan) -> return if (readings.isEmpty()) Answer(problem = Problem.NO_NUMBERS) else Answer(readings, plan = plan) }
        return when {
            Grok.isUnknownCommand(result.said) -> old
            Grok.isSignedOut(result.said) -> Answer(problem = Problem.SIGNED_OUT, fix = Fix.login(Provider.GROK, program))
            else -> Answer(problem = Problem.UNREADABLE)
        }
    }
}

/** 直接和官方终端版说 JSON-RPC，问完就结束它。 */
class CopilotCollector {
    fun ask(): Answer {
        val program = Commands.find("copilot") ?: return Answer(problem = Problem.MISSING)
        return Talk.with(listOf(program.path, "--headless", "--stdio", "--no-auto-update"), emptyMap(), 25) { talk ->
            talk.framed("""{"jsonrpc":"2.0","id":1,"method":"account.getQuota","params":{}}""")
            val reply = talk.frames().firstOrNull(Copilot::isReply) ?: return@with null
            val readings = Copilot.parse(reply, Clock.System.now())
            when {
                readings.isNotEmpty() -> Answer(readings)
                Copilot.isSignedOut(reply) -> Answer(problem = Problem.SIGNED_OUT, fix = Fix.login(Provider.COPILOT, program))
                else -> Answer(problem = Problem.NO_NUMBERS)
            }
        } ?: Answer(problem = Problem.SILENT)
    }
}

/** kiro-cli 没有专门的用量命令，只能让它执行 /usage。--v2 保证这是本地命令，不会当成提问发给模型。 */
class KiroCollector {
    fun ask(): Answer {
        val program = Commands.find("kiro-cli") ?: return Answer(problem = Problem.MISSING)
        val result = Commands.run(program, "chat", "--no-interactive", "/usage", "--v2", seconds = 40) ?: return Answer(problem = Problem.SILENT)
        val readings = KiroUsage.parse(result.out + "\n" + result.err, Clock.System.now())
        if (readings.isNotEmpty()) return Answer(readings)
        if (Commands.run(program, "whoami")?.code.let { it != null && it != 0 }) return Answer(problem = Problem.SIGNED_OUT, fix = Fix.login(Provider.KIRO, program))
        return Answer(problem = Problem.UNREADABLE)
    }
}

/** 和一个程序一问一答，到时间就结束它。 */
private class Talk(private val process: Process) {
    private val out: InputStream = process.inputStream.buffered()

    fun line(text: String) = send(text + "\n")
    fun framed(text: String) = send("Content-Length: ${text.toByteArray().size}\r\n\r\n$text")
    private fun send(text: String) { process.outputStream.write(text.toByteArray()); process.outputStream.flush() }

    fun lines(): Sequence<String> = generateSequence { readLine() }

    fun frames(): Sequence<String> = generateSequence {
        var size = -1
        while (true) {
            val head = readLine() ?: return@generateSequence null
            if (head.isEmpty()) { if (size >= 0) break else continue }
            if (head.startsWith("Content-Length:", ignoreCase = true)) size = head.substringAfter(':').trim().toIntOrNull() ?: return@generateSequence null
        }
        String(out.readNBytes(size)).ifEmpty { null }
    }

    private fun readLine(): String? {
        val bytes = java.io.ByteArrayOutputStream()
        while (true) when (val b = out.read()) {
            -1 -> return if (bytes.size() == 0) null else bytes.toString()
            '\n'.code -> return bytes.toString().trimEnd('\r')
            else -> bytes.write(b)
        }
    }

    companion object {
        private val clock = Executors.newSingleThreadScheduledExecutor { Thread(it, "talk").apply { isDaemon = true } }

        fun <T> with(command: List<String>, env: Map<String, String>, seconds: Long, work: (Talk) -> T?): T? {
            val process = Commands.start(command, env) ?: return null
            // 出错信息不看，但要一直读走，不然对方会卡住
            kotlin.concurrent.thread(isDaemon = true) { runCatching { process.errorStream.transferTo(java.io.OutputStream.nullOutputStream()) } }
            val limit = clock.schedule({ Commands.kill(process) }, seconds, TimeUnit.SECONDS)
            return try { runCatching { work(Talk(process)) }.getOrNull() } finally { limit.cancel(false); Commands.kill(process) }
        }
    }
}
