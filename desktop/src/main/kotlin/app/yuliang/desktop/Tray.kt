package app.yuliang.desktop

import java.awt.Color
import java.awt.Dimension
import java.awt.GraphicsEnvironment
import java.awt.Image
import java.awt.Point
import java.awt.Rectangle
import java.awt.RenderingHints
import java.awt.SystemTray
import java.awt.Toolkit
import java.awt.TrayIcon
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.geom.RoundRectangle2D
import java.awt.image.BaseMultiResolutionImage
import java.awt.image.BufferedImage
import kotlin.math.roundToInt

/** 托盘或菜单栏图标：五根刻度，亮着的是最紧张那个工具还剩的。 */
class Tray(private val onClick: (Point) -> Unit) {
    var icon: TrayIcon? = null
        private set
    private var shown: Pair<Int, Boolean>? = null

    fun show(): Boolean {
        if (!SystemTray.isSupported()) return false
        val made = TrayIcon(image(5, false), "余量").apply {
            isImageAutoSize = true
            addMouseListener(object : MouseAdapter() {
                override fun mouseReleased(e: MouseEvent) = onClick(e.locationOnScreen)
            })
        }
        return runCatching { SystemTray.getSystemTray().add(made) }.onSuccess { icon = made }.isSuccess
    }

    fun update(left: Double?, tooltip: String) {
        val target = icon ?: return
        val on = if (left == null || left <= 0) 0 else (left / 20).roundToInt().coerceIn(1, 5)
        val low = left != null && left < 25
        target.toolTip = tooltip.take(120)
        if (shown == on to low) return
        shown = on to low
        target.image = image(on, low)
    }

    fun hide() { icon?.let { SystemTray.getSystemTray().remove(it) }; icon = null }

    private fun image(on: Int, low: Boolean): Image {
        val size = if (Os.current == Os.MAC) 18 else SystemTray.getSystemTray().trayIconSize.width.coerceAtLeast(16)
        return BaseMultiResolutionImage(draw(size, on, low), draw(size * 2, on, low), draw(size * 3, on, low))
    }

    companion object {
        /** macOS 用模板图，系统自己决定黑白；Windows 看任务栏是深是浅。 */
        private val lightBar: Boolean by lazy {
            Os.current == Os.WINDOWS && Commands.exec(
                listOf("reg", "query", "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize", "/v", "SystemUsesLightTheme"), 5,
            )?.out?.contains("0x1") == true
        }

        fun draw(size: Int, on: Int, low: Boolean): BufferedImage {
            val img = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
            val g = img.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            val base = if (Os.current == Os.MAC || lightBar) Color.BLACK else Color.WHITE
            val lit = if (low && Os.current != Os.MAC) Color(0xFF, 0x6A, 0x4D) else base
            val u = size / 16.0
            for (i in 0 until 5) {
                g.color = if (i < on) lit else Color(base.red, base.green, base.blue, 80)
                g.fill(RoundRectangle2D.Double((1 + i * 3) * u, 2.5 * u, 2 * u, 11 * u, 2 * u, 2 * u))
            }
            g.dispose()
            return img
        }

        /** 面板贴着图标那一侧弹出，不超出屏幕可用范围。 */
        fun place(click: Point, panel: Dimension): Point {
            val screen = GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.map { it.defaultConfiguration }
                .firstOrNull { it.bounds.contains(click) } ?: GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration
            val inset = Toolkit.getDefaultToolkit().getScreenInsets(screen)
            val b = screen.bounds
            return placeIn(click, panel, Rectangle(b.x + inset.left, b.y + inset.top, b.width - inset.left - inset.right, b.height - inset.top - inset.bottom))
        }

        fun placeIn(click: Point, panel: Dimension, area: Rectangle): Point {
            val gap = 8
            val x = (click.x - panel.width / 2).coerceIn(area.x + gap, maxOf(area.x + gap, area.x + area.width - panel.width - gap))
            val y = if (click.y < area.y + area.height / 2) area.y + gap else area.y + area.height - panel.height - gap
            return Point(x, maxOf(area.y, y))
        }
    }
}
