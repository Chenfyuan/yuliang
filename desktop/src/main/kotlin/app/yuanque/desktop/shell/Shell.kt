package app.yuanque.desktop.shell

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.yuanque.desktop.ui.Chassis
import app.yuanque.desktop.ui.Chrome
import app.yuanque.desktop.ui.Edge
import java.awt.AWTEvent
import java.awt.Frame
import java.awt.MouseInfo
import java.awt.Point
import java.awt.Rectangle
import java.awt.Toolkit
import java.awt.event.AWTEventListener
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.MouseEvent
import kotlin.math.roundToInt

/** 界面上的尺寸换成 Java 窗口的尺寸。 */
val Int.zoomed: Int get() = (this * X11.zoom).roundToInt()

/** 主窗口的外壳：标题栏按钮、移动、缩放、四周的阴影。[layout] 是系统设置里按钮的排法。 */
class Shell(private val window: Frame, layout: () -> String?, private val close: () -> Unit) : Chassis {
    override val buttons by derivedStateOf { buttonsOf(layout()) }
    override var flat by mutableStateOf(false)
        private set
    override var margin by mutableStateOf(if (X11.shadows) SHADOW else 0)
        private set

    private val sized = object : ComponentAdapter() { override fun componentResized(e: ComponentEvent) = fit() }

    fun attach() {
        window.addComponentListener(sized)
        window.addWindowStateListener { fit() }
        fit()
    }

    /** 占满屏幕时没有圆角和阴影。 */
    private fun fit() {
        flat = window.extendedState and Frame.MAXIMIZED_BOTH != 0
        margin = if (X11.shadows && !flat) SHADOW else 0
        if (X11.shadows) X11.frame(window, margin.zoomed, GRIP.zoomed)
    }

    override fun press(button: Chrome) = when (button) {
        Chrome.CLOSE -> close()
        Chrome.MINIMIZE -> window.extendedState = window.extendedState or Frame.ICONIFIED
        Chrome.MAXIMIZE -> window.extendedState = if (flat) Frame.NORMAL else Frame.MAXIMIZED_BOTH
    }

    override fun move() { if (!X11.drag(window, 8)) follow { from, by -> Rectangle(from.x + by.x, from.y + by.y, from.width, from.height) } }

    override fun resize(edge: Edge) {
        if (flat) return
        if (X11.drag(window, edge.code)) return
        val left = edge in setOf(Edge.LEFT, Edge.TOP_LEFT, Edge.BOTTOM_LEFT)
        val right = edge in setOf(Edge.RIGHT, Edge.TOP_RIGHT, Edge.BOTTOM_RIGHT)
        val top = edge in setOf(Edge.TOP, Edge.TOP_LEFT, Edge.TOP_RIGHT)
        val bottom = edge in setOf(Edge.BOTTOM, Edge.BOTTOM_LEFT, Edge.BOTTOM_RIGHT)
        val least = window.minimumSize
        follow { from, by ->
            val w = (from.width + if (right) by.x else if (left) -by.x else 0).coerceAtLeast(least.width)
            val h = (from.height + if (bottom) by.y else if (top) -by.y else 0).coerceAtLeast(least.height)
            Rectangle(if (left) from.x + from.width - w else from.x, if (top) from.y + from.height - h else from.y, w, h)
        }
    }

    /** 窗口管理器不认拖动的请求时，自己跟着鼠标走，松开为止。 */
    private fun follow(place: (Rectangle, Point) -> Rectangle) {
        val start = MouseInfo.getPointerInfo()?.location ?: return
        val from = window.bounds
        val kit = Toolkit.getDefaultToolkit()
        kit.addAWTEventListener(object : AWTEventListener {
            override fun eventDispatched(e: AWTEvent) {
                when (e.id) {
                    MouseEvent.MOUSE_DRAGGED -> MouseInfo.getPointerInfo()?.location?.let { window.bounds = place(from, Point(it.x - start.x, it.y - start.y)) }
                    MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_MOVED -> kit.removeAWTEventListener(this)
                }
            }
        }, AWTEvent.MOUSE_EVENT_MASK or AWTEvent.MOUSE_MOTION_EVENT_MASK)
    }

    companion object {
        const val SHADOW = 24
        private const val GRIP = 8

        /** appmenu:minimize,maximize,close：冒号两边是标题栏的两边。没有这个设置的桌面三个都放在右边。 */
        fun buttonsOf(layout: String?): Pair<List<Chrome>, List<Chrome>> {
            val sides = (layout ?: ":minimize,maximize,close").split(':').map { side -> side.split(',').mapNotNull { name -> Chrome.entries.firstOrNull { it.name.equals(name.trim(), true) } } }
            return sides[0] to sides.getOrElse(1) { emptyList() }
        }
    }
}
