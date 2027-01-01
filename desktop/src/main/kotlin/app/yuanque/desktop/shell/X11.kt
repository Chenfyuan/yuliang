package app.yuanque.desktop.shell

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLong
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.NativeLongByReference
import com.sun.jna.ptr.PointerByReference
import java.awt.Window
import kotlin.math.roundToInt

/**
 * 标题栏是我们自己画的，所以有几件事要直接告诉窗口管理器：从这里开始拖动或缩放（贴边、分屏才和别的程序一样）、
 * 窗口四周有多少是阴影、把窗口叫到最前面。都是 GTK 程序也在用的公开约定。
 * 哪一步不行就当没有，窗口照样能用。
 */
object X11 {
    @Suppress("FunctionName", "LongParameterList")
    private interface Lib : Library {
        fun XOpenDisplay(name: String?): Pointer?
        fun XCloseDisplay(display: Pointer): Int
        fun XResourceManagerString(display: Pointer): String?
        fun XInternAtom(display: Pointer, name: String, onlyIfExists: Int): NativeLong
        fun XDefaultRootWindow(display: Pointer): NativeLong
        fun XChangeProperty(display: Pointer, window: NativeLong, property: NativeLong, type: NativeLong, format: Int, mode: Int, data: Pointer, count: Int): Int
        fun XSendEvent(display: Pointer, window: NativeLong, propagate: Int, mask: NativeLong, event: Pointer): Int
        fun XUngrabPointer(display: Pointer, time: NativeLong): Int
        fun XFlush(display: Pointer): Int
        fun XFree(data: Pointer): Int
        fun XGetSelectionOwner(display: Pointer, selection: NativeLong): NativeLong
        fun XGetWindowProperty(display: Pointer, window: NativeLong, property: NativeLong, offset: NativeLong, length: NativeLong, delete: Int, type: NativeLong, actualType: NativeLongByReference, actualFormat: IntByReference, count: NativeLongByReference, after: NativeLongByReference, data: PointerByReference): Int
    }

    @Suppress("FunctionName")
    private interface Shape : Library {
        fun XShapeCombineRectangles(display: Pointer, window: NativeLong, kind: Int, x: Int, y: Int, rectangles: Pointer, count: Int, operation: Int, ordering: Int)
    }

    private val lib: Lib? by lazy { runCatching { Native.load("X11", Lib::class.java) }.getOrNull() }
    private val shape: Shape? by lazy { runCatching { Native.load("Xext", Shape::class.java) }.getOrNull() }

    /** 必须用 AWT 自己的那条连接：按下鼠标后指针归它管，别的连接放不开。 */
    private val display: Pointer? by lazy { runCatching { Pointer(Class.forName("sun.awt.X11.XToolkit").getDeclaredMethod("getDisplay").apply { isAccessible = true }.invoke(null) as Long).takeIf { Pointer.nativeValue(it) != 0L } }.getOrNull() }

    private fun <T> locked(work: (Lib, Pointer) -> T): T? {
        val x = lib ?: return null
        val d = display ?: return null
        val kit = Class.forName("sun.awt.SunToolkit")
        return runCatching {
            kit.getMethod("awtLock").invoke(null)
            try { work(x, d) } finally { kit.getMethod("awtUnlock").invoke(null) }
        }.getOrNull()
    }

    /**
     * 屏幕要放大多少。Java 只认 GNOME 的一个旧设置，别的桌面都写在 Xft.dpi 里，不看它的话高分屏上整个窗口都很小。
     * Java 只会放大整数倍，那部分交给它，剩下的零头 [zoom] 由界面自己乘上去。要在碰到任何界面类之前调用。
     */
    fun scale() {
        val dpi = lib?.let { x -> runCatching { x.XOpenDisplay(null)?.let { d -> x.XResourceManagerString(d).also { _ -> x.XCloseDisplay(d) } } }.getOrNull() }
            ?.lineSequence()?.firstOrNull { it.startsWith("Xft.dpi:") }?.substringAfter(':')?.trim()?.toFloatOrNull()
        val (whole, rest) = split(dpi, System.getenv("GDK_SCALE")?.toFloatOrNull())
        zoom = rest
        if (whole > 1 && System.getProperty("sun.java2d.uiScale") == null) System.setProperty("sun.java2d.uiScale", whole.toString())
    }

    /** 1.5 倍是 1 和 1.5，3 倍是 3 和 1。 */
    internal fun split(dpi: Float?, scale: Float?): Pair<Int, Float> {
        val all = maxOf((dpi ?: 96f) / 96, scale ?: 1f).coerceIn(1f, 4f)
        val whole = all.toInt()
        return whole to (all / whole * 20).roundToInt() / 20f
    }

    var zoom = 1f
        private set

    /** 程序在任务栏和应用列表里认领自己的名字，要在打开第一个窗口之前设。 */
    fun name(id: String) {
        runCatching {
            val kit = java.awt.Toolkit.getDefaultToolkit()
            kit.javaClass.getDeclaredField("awtAppClassName").apply { isAccessible = true }.set(kit, id)
        }
    }

    private fun idOf(window: Window): NativeLong? = runCatching { Native.getWindowID(window) }.getOrNull()?.takeIf { it != 0L }?.let(::NativeLong)

    private fun longs(vararg values: Long) = Memory(values.size * NativeLong.SIZE.toLong()).apply { values.forEachIndexed { i, v -> setNativeLong(i * NativeLong.SIZE.toLong(), NativeLong(v)) } }

    /** 发给窗口管理器的一条请求。 */
    private fun ask(window: Window, message: String, vararg data: Long, before: (Lib, Pointer) -> Unit = { _, _ -> }): Boolean {
        val id = idOf(window) ?: return false
        return locked { x, d ->
            before(x, d)
            val size = NativeLong.SIZE.toLong()
            // XClientMessageEvent，按 64 位系统的排法，字段都从 8 的倍数开始
            val event = Memory(24 * size).apply { clear() }
            event.setInt(0, 33)
            event.setInt(2 * size, 1)
            event.setPointer(3 * size, d)
            event.setNativeLong(4 * size, id)
            event.setNativeLong(5 * size, x.XInternAtom(d, message, 0))
            event.setInt(6 * size, 32)
            data.forEachIndexed { i, v -> event.setNativeLong((7 + i) * size, NativeLong(v)) }
            x.XSendEvent(d, x.XDefaultRootWindow(d), 0, NativeLong((1L shl 20) or (1L shl 19)), event)
            x.XFlush(d)
        } != null
    }

    /** 从指针现在的位置开始拖动（[edge] 是 8）或缩放。 */
    fun drag(window: Window, edge: Int): Boolean {
        if (!supports("_NET_WM_MOVERESIZE")) return false
        val at = java.awt.MouseInfo.getPointerInfo()?.location ?: return false
        val scale = window.graphicsConfiguration.defaultTransform
        return ask(window, "_NET_WM_MOVERESIZE", (at.x * scale.scaleX).toLong(), (at.y * scale.scaleY).toLong(), edge.toLong(), 1, 1) { x, d -> x.XUngrabPointer(d, NativeLong(0)) }
    }

    /** 托盘面板不该出现在任务栏和切换窗口的列表里。窗口露面以后才能说。 */
    fun skipTaskbar(window: Window) {
        val (bar, pager) = locked { x, d -> x.XInternAtom(d, "_NET_WM_STATE_SKIP_TASKBAR", 0).toLong() to x.XInternAtom(d, "_NET_WM_STATE_SKIP_PAGER", 0).toLong() } ?: return
        ask(window, "_NET_WM_STATE", 1, bar, pager, 1)
    }

    fun toFront(window: Window) { ask(window, "_NET_ACTIVE_WINDOW", 2, 0, 0) }

    /** 有合成器，窗口管理器也认得阴影的约定，才自己画阴影。 */
    val shadows: Boolean by lazy {
        supports("_GTK_FRAME_EXTENTS") && locked { x, d -> x.XGetSelectionOwner(d, x.XInternAtom(d, "_NET_WM_CM_S0", 0)).toLong() != 0L } == true
    }

    private val supported: Set<Long> by lazy {
        locked { x, d ->
            val (type, format) = NativeLongByReference() to IntByReference()
            val (count, after) = NativeLongByReference() to NativeLongByReference()
            val data = PointerByReference()
            x.XGetWindowProperty(d, x.XDefaultRootWindow(d), x.XInternAtom(d, "_NET_SUPPORTED", 0), NativeLong(0), NativeLong(1024), 0, NativeLong(4), type, format, count, after, data)
            val at = data.value ?: return@locked emptySet()
            (0 until count.value.toInt()).map { at.getNativeLong(it * NativeLong.SIZE.toLong()).toLong() }.toSet().also { x.XFree(at) }
        }.orEmpty()
    }

    private fun supports(name: String) = locked { x, d -> x.XInternAtom(d, name, 0).toLong() }?.let { it in supported } == true

    /** 窗口四周 [margin] 像素是阴影：不算在窗口大小里，鼠标点上去也穿过去，只留 [grip] 像素好拉边。 */
    fun frame(window: Window, margin: Int, grip: Int) {
        val id = idOf(window) ?: return
        val scale = window.graphicsConfiguration.defaultTransform.scaleX
        fun px(n: Int) = (n * scale).toLong()
        locked { x, d ->
            x.XChangeProperty(d, id, x.XInternAtom(d, "_GTK_FRAME_EXTENTS", 0), NativeLong(6), 32, 0, longs(px(margin), px(margin), px(margin), px(margin)), 4)
            val cut = px(margin - grip).coerceAtLeast(0)
            val box = Memory(8).apply { setShort(0, cut.toShort()); setShort(2, cut.toShort()); setShort(4, (px(window.width) - 2 * cut).coerceIn(1, 32767).toShort()); setShort(6, (px(window.height) - 2 * cut).coerceIn(1, 32767).toShort()) }
            shape?.XShapeCombineRectangles(d, id, 2, 0, 0, box, 1, 0, 0)
            x.XFlush(d)
        }
    }
}
