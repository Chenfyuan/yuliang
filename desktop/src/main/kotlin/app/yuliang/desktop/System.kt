package app.yuliang.desktop

import java.awt.TrayIcon
import java.io.File
import java.nio.channels.FileLock
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardOpenOption

/** 系统通知。 */
class Notifier(private val tray: () -> TrayIcon?) {
    fun show(title: String, text: String) {
        when (Os.current) {
            // 标题和正文当参数传给脚本，不拼进脚本里，里面有引号也不会出错
            Os.MAC -> Commands.exec(
                listOf("/usr/bin/osascript", "-e", "on run argv", "-e", "display notification (item 2 of argv) with title (item 1 of argv)", "-e", "end run", title, text), 10,
            )
            Os.LINUX -> if (Commands.exec(listOf("notify-send", "-a", "余量", title, text), 10)?.code != 0) tray()?.displayMessage(title, text, TrayIcon.MessageType.NONE)
            Os.WINDOWS -> tray()?.displayMessage(title, text, TrayIcon.MessageType.NONE)
        }
    }
}

/** 开机启动。只有安装包版本能用，开发时直接跑没有固定的程序路径。 */
object Autostart {
    private val program: String? = System.getProperty("jpackage.app-path")
    private val macFile = File(Home.user, "Library/LaunchAgents/app.yuliang.desktop.plist")
    private val linuxFile = File(System.getenv("XDG_CONFIG_HOME") ?: "${Home.user}/.config", "autostart/yuliang.desktop")
    private const val RUN_KEY = "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Run"

    val available: Boolean get() = program != null

    fun enabled(): Boolean = when (Os.current) {
        Os.MAC -> macFile.exists()
        Os.LINUX -> linuxFile.exists()
        Os.WINDOWS -> Commands.exec(listOf("reg", "query", RUN_KEY, "/v", "Yuliang"), 10)?.code == 0
    }

    fun set(on: Boolean) {
        val path = program ?: return
        when (Os.current) {
            Os.MAC -> toggle(macFile, on) {
                val safe = path.replace("&", "&amp;").replace("<", "&lt;")
                """<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
  <key>Label</key><string>app.yuliang.desktop</string>
  <key>ProgramArguments</key><array><string>$safe</string><string>--hidden</string></array>
  <key>RunAtLoad</key><true/>
</dict></plist>
"""
            }
            Os.LINUX -> toggle(linuxFile, on) { "[Desktop Entry]\nType=Application\nName=余量\nExec=\"$path\" --hidden\nX-GNOME-Autostart-enabled=true\n" }
            Os.WINDOWS -> if (on) {
                Commands.exec(listOf("reg", "add", RUN_KEY, "/v", "Yuliang", "/t", "REG_SZ", "/d", "\\\"$path\\\" --hidden", "/f"), 10)
            } else {
                Commands.exec(listOf("reg", "delete", RUN_KEY, "/v", "Yuliang", "/f"), 10)
            }
        }
    }

    private fun toggle(file: File, on: Boolean, text: () -> String) {
        if (on) { file.parentFile.mkdirs(); file.writeText(text()) } else file.delete()
    }
}

/** 只开一个。第二次启动时让已经开着的那个把窗口显示出来。 */
class SingleInstance(private val home: Home) {
    private var lock: FileLock? = null
    private val signal = home.file("show")

    fun acquire(): Boolean {
        lock = runCatching { FileChannel.open(home.file("lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE).tryLock() }.getOrNull()
        if (lock == null) runCatching { Files.writeString(signal, "") } else Files.deleteIfExists(signal)
        return lock != null
    }

    fun asked(): Boolean = Files.deleteIfExists(signal)
}
