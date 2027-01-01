package app.yuanque.desktop.shell

import app.yuanque.desktop.host.APP_VERSION
import app.yuanque.desktop.host.Commands
import app.yuanque.desktop.host.Home
import java.awt.image.BufferedImage
import java.io.File
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

/** 各桌面认程序用的名字，.desktop 文件也叫这个。 */
const val APP_ID = "io.github.chenfyuan.yuanque"

/** 开机启动。只有安装包版本能用，直接跑 jar 没有固定的程序路径。 */
object Autostart {
    private val program: String? = System.getProperty("jpackage.app-path")
    private val dir = File(System.getenv("XDG_CONFIG_HOME")?.ifBlank { null } ?: "${Home.user}/.config", "autostart")
    private val file = File(dir, "$APP_ID.desktop")
    /** 叫“余量”时写的那份。 */
    private val old = File(dir, "yuliang.desktop")

    val available: Boolean get() = program != null

    var on: Boolean
        get() = file.exists()
        set(value) {
            val path = program ?: return
            if (value) { dir.mkdirs(); file.writeText("[Desktop Entry]\nType=Application\nName=Yuanque\nName[zh_CN]=圆缺\nIcon=$APP_ID\nTryExec=$path\nExec=\"$path\" --hidden\nX-GNOME-Autostart-enabled=true\n") } else file.delete()
            old.delete()
        }

    /** 从“余量”升级来的，开着的接着开，换成新的写法。 */
    fun upgrade() { if (program != null && old.exists()) on = true }
}

/** 一台电脑上一个人只开一份。再点一次图标，把已经开着的那份叫出来。 */
class SingleInstance(private val home: Home) {
    private var lock: FileLock? = null
    private val ask = home.file("show-window").toFile()
    private val running = home.file("running").toFile()

    /** 已经开着一份时返回 false。开着的是旧版本（刚升级过）就请它让位，等它退了自己来。 */
    fun acquire(): Boolean {
        val channel = FileChannel.open(home.file("lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE)
        fun take() = runCatching { channel.tryLock() }.getOrNull().also { lock = it } != null
        if (!take()) {
            runCatching { Files.writeString(ask.toPath(), APP_VERSION) }
            val other = running.takeIf { it.exists() }?.readText()
            val until = System.nanoTime() + 8_000_000_000
            while (other != null && other != APP_VERSION && lock == null) { if (System.nanoTime() > until) return false; Thread.sleep(200); take() }
            if (lock == null) return false
        }
        ask.delete()
        runCatching { running.writeText(APP_VERSION) }
        return true
    }

    enum class Asked { SHOW, MAKE_WAY }

    /** 有没有人又点了一次图标。 */
    fun asked(): Asked? {
        val version = ask.takeIf { it.exists() }?.let { f -> runCatching { f.readText() }.getOrNull().also { f.delete() } } ?: return null
        return if (version.isBlank() || version == APP_VERSION) Asked.SHOW else Asked.MAKE_WAY
    }
}

/** 托盘图标：一个圆环，剩多少画多少，和界面里的是同一个。 */
object TrayIcon {
    private val SIZES = listOf(16, 22, 24, 32, 48, 64)

    /** [dark] 是面板底色深，线要画成白的。[tint] 是快用完时的颜色，空的用黑白。 */
    fun draw(left: Double?, dark: Boolean, tint: Int?): List<Pixmap> = SIZES.map { size ->
        val image = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(java.awt.RenderingHints.KEY_STROKE_CONTROL, java.awt.RenderingHints.VALUE_STROKE_PURE)
        val base = if (dark) 0xFFFFFF else 0x232629
        val wide = size * .15f
        val pad = size * .07 + wide / 2
        val d = size - 2 * pad
        g.color = java.awt.Color(base or (0x5C shl 24), true)
        g.stroke = java.awt.BasicStroke(wide * .55f)
        g.draw(java.awt.geom.Ellipse2D.Double(pad, pad, d, d))
        if (left != null && left > 0) {
            g.color = java.awt.Color(tint ?: base)
            g.stroke = java.awt.BasicStroke(wide, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND)
            g.draw(java.awt.geom.Arc2D.Double(pad, pad, d, d, 90.0, -360 * left.coerceAtMost(100.0) / 100, java.awt.geom.Arc2D.OPEN))
        }
        g.dispose()
        // 网络字节序的 ARGB
        val pixels = image.getRGB(0, 0, size, size, null, 0, size)
        Pixmap(size, size, ByteArray(pixels.size * 4).also { out -> pixels.forEachIndexed { i, p -> for (k in 0..3) out[i * 4 + k] = (p ushr (24 - 8 * k)).toByte() } })
    }

    /** 面板贴着图标那一侧弹出，不超出屏幕可用范围。 */
    fun place(x: Int, y: Int, width: Int, height: Int, area: java.awt.Rectangle): java.awt.Point {
        val gap = 8
        val left = (x - width / 2).coerceIn(area.x + gap, maxOf(area.x + gap, area.x + area.width - width - gap))
        val top = if (y < area.y + area.height / 2) area.y + gap else area.y + area.height - height - gap
        return java.awt.Point(left, maxOf(area.y, top))
    }
}

/** 通知上的图标。装了安装包的用系统里登记的，直接跑 jar 的从程序里取一份出来。 */
fun iconName(home: Home): String {
    if (File("/usr/share/icons/hicolor/128x128/apps/$APP_ID.png").exists()) return APP_ID
    val file = home.file("icon.png")
    return runCatching { Home::class.java.getResourceAsStream("/icon.png")!!.use { Files.copy(it, file, StandardCopyOption.REPLACE_EXISTING) }; file.toString() }.getOrDefault(APP_ID)
}

/** 用系统里设成默认的程序打开。 */
fun browse(target: String) { Commands.find("xdg-open")?.let { Commands.start(listOf(it.path, target)) } }

/** 系统的首选语言。LANGUAGE 里能排好几个，头一个最想要。 */
fun systemLanguage(env: Map<String, String> = System.getenv()): String {
    val main = listOf("LC_ALL", "LC_MESSAGES", "LANG").firstNotNullOfOrNull { env[it]?.ifBlank { null } }.orEmpty()
    val first = env["LANGUAGE"]?.split(':')?.firstOrNull { it.isNotBlank() }
    return if (first != null && main.substringBefore('.') !in setOf("", "C", "POSIX")) first else main
}

