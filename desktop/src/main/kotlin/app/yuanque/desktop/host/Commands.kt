package app.yuanque.desktop.host

import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * 从应用列表启动的程序拿不到终端里的 PATH，所以自己把常见的安装位置补上，再问一次登录 shell。
 * 圆缺常驻后台，用户后来才装的命令也要找得到，所以位置每次都现查。
 */
object Commands {
    /** 测试时排在最前面的位置。 */
    internal var front: List<String> = emptyList()

    private val login: List<String> by lazy(::loginPath)

    val path: String
        get() {
            val home = Home.user
            val nvm = File(home, ".nvm/versions/node").listFiles()?.sortedByDescending { it.name }?.map { "${it.path}/bin" }.orEmpty()
            val common = listOf(
                "$home/.local/bin", "$home/bin", "/usr/local/bin", "/usr/bin", "/bin", "/snap/bin", "/home/linuxbrew/.linuxbrew/bin", "/opt/homebrew/bin",
                "$home/.npm-global/bin", "$home/.volta/bin", "$home/.bun/bin", "$home/.cargo/bin", "$home/.local/share/pnpm", "$home/.local/share/mise/shims",
                "$home/.asdf/shims", "$home/.grok/bin",
            )
            return (front + System.getenv("PATH").orEmpty().split(':') + login + common + nvm).filter { it.isNotBlank() && File(it).isDirectory }.distinct().joinToString(":")
        }

    private fun loginPath(): List<String> {
        val shell = System.getenv("SHELL")?.takeIf { File(it).canExecute() && !it.endsWith("fish") } ?: return emptyList()
        // 有些 shell 配置会往标准输出打印欢迎语，用标记把 PATH 框出来
        val out = exec(listOf(shell, "-ilc", "printf '<<%s>>' \"\$PATH\""), 5)?.out ?: return emptyList()
        return Regex("<<(.*)>>").find(out)?.groupValues?.get(1)?.split(':').orEmpty()
    }

    fun find(name: String): File? = path.split(':').asSequence().map { File(it, name) }.firstOrNull { it.isFile && it.canExecute() }

    class Result(val code: Int, val out: String, val err: String) { val said: String get() = out + err }

    /** 环境里 [without] 这几个变量不带过去。超时或启动不了返回 null。 */
    fun run(program: File, vararg args: String, seconds: Long = 30, env: Map<String, String> = emptyMap(), without: Collection<String> = emptyList(), dir: File = Home.user): Result? =
        exec(listOf(program.path) + args, seconds, env, without, dir)

    fun start(command: List<String>, env: Map<String, String> = emptyMap(), without: Collection<String> = emptyList(), dir: File = Home.user): Process? = runCatching {
        ProcessBuilder(command).directory(dir).apply {
            environment() += mapOf("PATH" to if (command[0].startsWith("/") && command.getOrNull(1) == "-ilc") System.getenv("PATH").orEmpty() else path, "NO_COLOR" to "1")
            environment() -= without.toSet()
            environment() += env
        }.start()
    }.getOrNull()

    fun exec(command: List<String>, seconds: Long, env: Map<String, String> = emptyMap(), without: Collection<String> = emptyList(), dir: File = Home.user, input: String? = null): Result? {
        val process = start(command, env, without, dir) ?: return null
        return try {
            val out = StringBuilder()
            val err = StringBuilder()
            val readers = listOf(process.inputStream to out, process.errorStream to err).map { (stream, sink) ->
                thread(isDaemon = true) { runCatching { stream.bufferedReader().use { r -> r.forEachLine { sink.append(it).append('\n') } } } }
            }
            runCatching { process.outputStream.use { if (input != null) it.write(input.toByteArray()) } }
            if (!process.waitFor(seconds, TimeUnit.SECONDS)) return null
            readers.forEach { it.join(1000) }
            Result(process.exitValue(), out.toString(), err.toString())
        } finally {
            kill(process)
        }
    }

    fun kill(process: Process) {
        if (!process.isAlive) return
        process.descendants().forEach { it.destroyForcibly() }
        process.destroyForcibly()
    }

    /** 放进 shell 命令里给人看、给人运行的样子。 */
    fun quote(text: String): String = if (text.isNotEmpty() && text.all { it.isLetterOrDigit() && it.code < 128 || it in "/._-:=@%+," }) text else "'" + text.replace("'", "'\\''") + "'"
}
