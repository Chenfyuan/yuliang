package app.yuanque.desktop.host

import app.yuliang.model.Provider
import java.io.File
import java.nio.file.Files

enum class FixKind { INSTALL, LOGIN, UPDATE, KEY }

/**
 * 一件用户点一下就能解决的事：打开终端，运行官方工具自己的安装、登录或更新命令；或者换一个 Key。
 * 登录全程由官方工具完成，圆缺不碰密码和令牌。按钮和说明上的字在语言文件里。
 */
data class Fix(val kind: FixKind, val provider: Provider, /** 换 Key 时是空的。 */ val command: String = "") {
    companion object {
        /** 安装命令出自 https://code.claude.com/docs/en/setup，装好后的位置也是。 */
        val INSTALL_CLAUDE = Fix(FixKind.INSTALL, Provider.CLAUDE_CODE, "curl -fsSL https://claude.ai/install.sh | bash && ~/.local/bin/claude auth login")

        /** 登录命令，[dir] 是这个账户自己的目录。 */
        fun login(provider: Provider, program: File, dir: String? = null): Fix {
            val at = dir?.let { "${folderOf(provider)}=${Commands.quote(it)} " }.orEmpty()
            return Fix(FixKind.LOGIN, provider, at + Commands.quote(program.path) + if (provider == Provider.CLAUDE_CODE) " auth login" else " login")
        }

        fun update(provider: Provider, program: File) = Fix(FixKind.UPDATE, provider, Commands.quote(program.path) + " update")

        /** 指定登录和设置放在哪个目录的环境变量，见 docs/功能清单.md。 */
        fun folderOf(provider: Provider) = when (provider) {
            Provider.CLAUDE_CODE -> "CLAUDE_CONFIG_DIR"
            Provider.CODEX -> "CODEX_HOME"
            else -> error("$provider 只有一个账户")
        }
    }
}

object Terminal {
    /** 每个终端后面跟着“运行后面这些”的写法。先用系统里设成默认的。 */
    private val known = listOf(
        listOf("xdg-terminal-exec"), listOf("ptyxis", "--"), listOf("kgx", "--"), listOf("gnome-terminal", "--"), listOf("konsole", "-e"), listOf("xfce4-terminal", "-x"),
        listOf("mate-terminal", "-x"), listOf("lxterminal", "-e"), listOf("deepin-terminal", "-e"), listOf("kitty"), listOf("alacritty", "-e"), listOf("foot"),
        listOf("wezterm", "start", "--"), listOf("ghostty", "-e"), listOf("x-terminal-emulator", "-e"), listOf("xterm", "-e"),
    )

    fun find(): List<String>? = known.firstNotNullOfOrNull { t -> Commands.find(t[0])?.let { listOf(it.path) + t.drop(1) } }

    /** 打开终端运行命令，结束后等用户按回车再关，免得出错时一闪而过。返回 false 表示没找到终端。 */
    fun open(home: Home, command: String, done: String, failed: String): Boolean {
        val terminal = find() ?: return false
        val name = "run-${System.nanoTime()}.sh"
        // 命令放进脚本里再运行，不用管每个终端怎么处理引号。脚本一开始就把自己删掉
        home.write(name, "#!/bin/sh\nrm -f \"\$0\"\n${script(command, done, failed)}")
        Home.private(home.file(name), "rwx------")
        val started = Commands.start(terminal + listOf("sh", home.file(name).toString())) ?: return false
        // 有的终端把窗口交给已经开着的进程就退出了，退出码是 0；出错的换下一招没有意义，直接说打不开
        started.outputStream.close()
        return !started.waitFor(700, java.util.concurrent.TimeUnit.MILLISECONDS) || started.exitValue() == 0
    }

    internal fun script(command: String, done: String, failed: String): String {
        val path = Commands.path.replace("'", "'\\''")
        return "PATH='$path'; export PATH\nprintf '%s\\n\\n' ${Commands.quote("$ $command")}\n$command\ncode=\$?\nif [ \$code -eq 0 ]; then printf '\\n%s ' ${Commands.quote(done)}; else printf '\\n%s ' ${Commands.quote(failed)}; fi\nread -r _\n"
    }

    fun cleanUp(home: Home) {
        home.dir.toFile().listFiles { f: File -> f.name.startsWith("run-") && f.name.endsWith(".sh") }?.forEach { runCatching { Files.delete(it.toPath()) } }
    }
}
