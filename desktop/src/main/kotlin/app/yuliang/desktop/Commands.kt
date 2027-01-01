package app.yuliang.desktop

import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * 从 Finder 或开始菜单启动的程序拿不到终端里的 PATH，
 * 所以自己把常见的安装位置补上，再问一次登录 shell。
 */
object Commands {
    private val extra: List<String> by lazy {
        val home = Home.user
        val nvm = File(home, ".nvm/versions/node").listFiles()?.sortedByDescending { it.name }?.map { "${it.path}/bin" }.orEmpty()
        val common = listOf(
            "/opt/homebrew/bin", "/usr/local/bin", "$home/.local/bin", "$home/.npm-global/bin", "$home/.volta/bin",
            "$home/.bun/bin", "$home/.cargo/bin", "$home/.local/share/mise/shims", "$home/.asdf/shims", "$home/Library/pnpm",
        )
        val windows = listOfNotNull(System.getenv("APPDATA")?.let { "$it\\npm" }, System.getenv("LOCALAPPDATA")?.let { "$it\\Programs\\kiro-cli" })
        (if (Os.current == Os.WINDOWS) windows else common + nvm + loginPath()).filter { File(it).isDirectory }
    }

    val path: String by lazy { (System.getenv("PATH").orEmpty().split(File.pathSeparator) + extra).filter { it.isNotBlank() }.distinct().joinToString(File.pathSeparator) }

    private fun loginPath(): List<String> {
        val shell = System.getenv("SHELL")?.takeIf { File(it).canExecute() && !it.endsWith("fish") } ?: return emptyList()
        // 有些 shell 配置会往标准输出打印欢迎语，用标记把 PATH 框出来
        val out = exec(listOf(shell, "-ilc", "printf '<<%s>>' \"\$PATH\""), 5, emptyMap())?.out ?: return emptyList()
        return Regex("<<(.*)>>").find(out)?.groupValues?.get(1)?.split(':').orEmpty()
    }

    fun find(name: String): File? {
        val names = if (Os.current == Os.WINDOWS) listOf("$name.exe", "$name.cmd", "$name.bat") else listOf(name)
        return path.split(File.pathSeparator).asSequence().flatMap { dir -> names.map { File(dir, it) } }.firstOrNull { it.isFile && it.canExecute() }
    }

    class Result(val code: Int, val out: String, val err: String)

    fun run(program: File, vararg args: String, seconds: Long = 30): Result? =
        exec(launch(program) + args, seconds, mapOf("PATH" to path, "NO_COLOR" to "1"))

    /** .cmd 和 .bat 不能直接启动，要经过 cmd。 */
    fun launch(program: File): List<String> =
        if (program.extension.lowercase() in setOf("cmd", "bat")) listOf("cmd", "/c", program.path) else listOf(program.path)

    fun exec(command: List<String>, seconds: Long, env: Map<String, String> = emptyMap(), input: String? = null): Result? = runCatching {
        val process = ProcessBuilder(command).directory(Home.user).apply { environment().putAll(env) }.start()
        val out = StringBuilder()
        val err = StringBuilder()
        val readers = listOf(process.inputStream to out, process.errorStream to err).map { (stream, sink) ->
            thread(isDaemon = true) { runCatching { stream.bufferedReader().forEachLine { sink.append(it).append('\n') } } }
        }
        process.outputStream.use { if (input != null) it.write(input.toByteArray()) }
        if (!process.waitFor(seconds, TimeUnit.SECONDS)) {
            process.descendants().forEach { it.destroyForcibly() }
            process.destroyForcibly()
            return null
        }
        readers.forEach { it.join(1000) }
        Result(process.exitValue(), out.toString(), err.toString())
    }.getOrNull()
}
