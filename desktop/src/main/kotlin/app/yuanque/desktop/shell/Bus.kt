package app.yuanque.desktop.shell

import org.freedesktop.dbus.Struct
import org.freedesktop.dbus.Tuple
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.annotations.Position
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBus
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.interfaces.Properties
import org.freedesktop.dbus.messages.DBusSignal
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant
import kotlin.concurrent.thread

/** 桌面上几个公开的 D-Bus 接口，只写用得到的。 */
class Pixmap(@field:Position(0) val width: Int, @field:Position(1) val height: Int, @field:Position(2) val argb: ByteArray) : Struct()
class Tip(@field:Position(0) val icon: String, @field:Position(1) val pixmaps: List<Pixmap>, @field:Position(2) val title: String, @field:Position(3) val text: String) : Struct()

@DBusInterfaceName("org.kde.StatusNotifierWatcher")
interface Watcher : DBusInterface {
    fun RegisterStatusNotifierItem(service: String)

    class StatusNotifierHostRegistered(path: String) : DBusSignal(path)
}

@DBusInterfaceName("org.kde.StatusNotifierItem")
interface Item : DBusInterface {
    fun Activate(x: Int, y: Int)
    fun SecondaryActivate(x: Int, y: Int)
    fun ContextMenu(x: Int, y: Int)
    fun Scroll(delta: Int, orientation: String)

    class NewIcon(path: String) : DBusSignal(path)
    class NewToolTip(path: String) : DBusSignal(path)
    class NewTitle(path: String) : DBusSignal(path)
}

class Entry(@field:Position(0) val id: Int, @field:Position(1) val properties: Map<String, Variant<*>>, @field:Position(2) val children: List<Variant<*>>) : Struct()
class EntryOnly(@field:Position(0) val id: Int, @field:Position(1) val properties: Map<String, Variant<*>>) : Struct()
class Clicked(@field:Position(0) val id: Int, @field:Position(1) val event: String, @field:Position(2) val data: Variant<*>, @field:Position(3) val time: UInt32) : Struct()
class Layout<A, B>(@field:Position(0) val revision: A, @field:Position(1) val entry: B) : Tuple()
class Shown<A, B>(@field:Position(0) val updates: A, @field:Position(1) val errors: B) : Tuple()

@DBusInterfaceName("com.canonical.dbusmenu")
interface Menus : DBusInterface {
    fun GetLayout(parent: Int, depth: Int, names: List<String>): Layout<UInt32, Entry>
    fun GetGroupProperties(ids: List<Int>, names: List<String>): List<EntryOnly>
    fun GetProperty(id: Int, name: String): Variant<*>
    fun Event(id: Int, event: String, data: Variant<*>, time: UInt32)
    fun EventGroup(events: List<Clicked>): List<Int>
    fun AboutToShow(id: Int): Boolean
    fun AboutToShowGroup(ids: List<Int>): Shown<List<Int>, List<Int>>

    class LayoutUpdated(path: String, val revision: UInt32, val parent: Int) : DBusSignal(path, revision, parent)
}

class Server<A, B, C, D>(@field:Position(0) val name: A, @field:Position(1) val maker: B, @field:Position(2) val version: C, @field:Position(3) val spec: D) : Tuple()

@DBusInterfaceName("org.freedesktop.Notifications")
interface Notes : DBusInterface {
    fun Notify(app: String, replaces: UInt32, icon: String, title: String, text: String, actions: List<String>, hints: Map<String, Variant<*>>, timeout: Int): UInt32
    fun GetServerInformation(): Server<String, String, String, String>

    class ActionInvoked(path: String, val id: UInt32, val key: String) : DBusSignal(path, id, key)
}

@DBusInterfaceName("org.freedesktop.portal.Settings")
interface Portal : DBusInterface {
    fun Read(namespace: String, key: String): Variant<*>

    class SettingChanged(path: String, val namespace: String, val key: String, val value: Variant<*>) : DBusSignal(path, namespace, key, value)
}

/** 和桌面说话：托盘、通知，还有系统是深色还是浅色。没有 D-Bus 的系统上，这些都当没有。 */
class Bus private constructor(private val connection: DBusConnection) {

    // ---- 系统的样子 ----

    private val portal = runCatching { connection.getRemoteObject("org.freedesktop.portal.Desktop", "/org/freedesktop/portal/desktop", Portal::class.java) }.getOrNull()

    private fun read(namespace: String, key: String): Any? = runCatching {
        var value: Any? = portal?.Read(namespace, key)
        while (value is Variant<*>) value = value.value
        value
    }.getOrNull()

    /** [dark] 是系统喜欢深色，[buttons] 是标题栏按钮的排法，比如 appmenu:close，冒号左边的在左边。问不到的是空的。 */
    data class Style(val dark: Boolean?, val buttons: String?)

    /** 要问别的程序，它卡住时可能等很久，别在界面的线程上问。 */
    fun style() = Style((read(APPEARANCE, SCHEME) as? UInt32)?.toInt()?.let { it == 1 }, read(GNOME, LAYOUT) as? String)

    fun onStyle(tell: () -> Unit) {
        // 在信号的线程里不能再问别人，另开一个
        runCatching { connection.addSigHandler(Portal.SettingChanged::class.java) { if (it.namespace == APPEARANCE && it.key == SCHEME || it.namespace == GNOME && it.key == LAYOUT) thread(isDaemon = true) { tell() } } }
    }

    // ---- 通知 ----

    private val opens = java.util.concurrent.ConcurrentHashMap<Int, () -> Unit>()

    init {
        runCatching { connection.addSigHandler(Notes.ActionInvoked::class.java) { signal -> opens.remove(signal.id.toInt())?.invoke() } }
    }

    /** [button] 是通知上的按钮，点它或点通知本身都会 [open]。 */
    fun notify(app: String, icon: String, title: String, text: String, button: String, open: () -> Unit) { thread(isDaemon = true) { runCatching { send(app, icon, title, text, button, open) } } }

    private fun send(app: String, icon: String, title: String, text: String, button: String, open: () -> Unit) {
        val notes = connection.getRemoteObject("org.freedesktop.Notifications", "/org/freedesktop/Notifications", Notes::class.java)
        val hints = mapOf<String, Variant<*>>("desktop-entry" to Variant(APP_ID), "urgency" to Variant(1.toByte()))
        // 正文可以带简单的标记，尖括号和 & 要换掉
        // Xfce 把点通知本身也画成一个按钮，再给一个就重了
        val click = listOf("default", button) + if (notes.GetServerInformation().name.startsWith("Xfce")) emptyList() else listOf("open", button)
        val id = notes.Notify(app, UInt32(0), icon, title, text.replace("&", "&amp;").replace("<", "&lt;"), click, hints, -1)
        opens[id.toInt()] = open
    }

    // ---- 托盘 ----

    /** 托盘里的图标和右键菜单。 */
    class Row(val text: String, val enabled: Boolean = true, val run: () -> Unit = {})

    inner class Tray(private val onMenu: () -> Unit, private val onClick: (Int, Int) -> Unit) : Item, Properties {
        @Volatile private var icon: List<Pixmap> = emptyList()
        @Volatile private var title = ""
        @Volatile private var detail = ""
        /** 空的是分隔线。 */
        @Volatile private var rows: List<Row?> = emptyList()
        @Volatile private var revision = 1L
        private val service = "org.kde.StatusNotifierItem-${ProcessHandle.current().pid()}-1"
        private var exported = false

        /** 桌面上有没有地方放托盘图标。 */
        @Volatile var hosted = false
            private set

        /** 挂上去。没有托盘的桌面上只是先等着，以后有了会自己出现。 */
        fun show(changed: (Boolean) -> Unit) {
            runCatching {
                connection.requestBusName(service)
                connection.exportObject(ITEM, this)
                connection.exportObject(MENU, menu)
                exported = true
                // 桌面重启以后要重新登记一次。在信号的线程里不能再问别人，另开一个
                fun again() { thread(isDaemon = true) { hosted = register(); changed(hosted) } }
                connection.addSigHandler(DBus.NameOwnerChanged::class.java) { if (it.name == WATCHER) again() }
                connection.addSigHandler(Watcher.StatusNotifierHostRegistered::class.java) { again() }
            }
            hosted = register()
        }

        private fun register(): Boolean = exported && runCatching {
            connection.getRemoteObject(WATCHER, "/StatusNotifierWatcher", Watcher::class.java).RegisterStatusNotifierItem(service)
            connection.getRemoteObject(WATCHER, "/StatusNotifierWatcher", Properties::class.java).Get<Any?>(WATCHER, "IsStatusNotifierHostRegistered").let { (it as? Variant<*>)?.value ?: it } == true
        }.getOrDefault(false)

        fun icon(all: List<Pixmap>) { icon = all; send(Item.NewIcon(ITEM)) }

        fun update(title: String, detail: String, rows: List<Row?>) {
            val newMenu = rows.map { it?.text to it?.enabled } != this.rows.map { it?.text to it?.enabled }
            this.title = title; this.detail = detail; this.rows = rows
            send(Item.NewToolTip(ITEM)); send(Item.NewTitle(ITEM))
            if (newMenu) { revision++; send(Menus.LayoutUpdated(MENU, UInt32(revision), 0)) }
        }

        private fun send(signal: DBusSignal) { if (exported) runCatching { connection.sendMessage(signal) } }

        override fun getObjectPath() = ITEM
        override fun isRemote() = false
        override fun Activate(x: Int, y: Int) = onClick(x, y)
        override fun SecondaryActivate(x: Int, y: Int) = onClick(x, y)
        override fun ContextMenu(x: Int, y: Int) {}
        override fun Scroll(delta: Int, orientation: String) {}

        private fun all(): Map<String, Variant<*>> = mapOf(
            "Category" to Variant("ApplicationStatus"), "Id" to Variant(APP_ID), "Title" to Variant(title.ifEmpty { "Yuanque" }), "Status" to Variant("Active"), "WindowId" to Variant(0),
            "IconName" to Variant(""), "IconPixmap" to Variant(icon, "a(iiay)"), "OverlayIconName" to Variant(""), "OverlayIconPixmap" to Variant(emptyList<Pixmap>(), "a(iiay)"),
            "AttentionIconName" to Variant(""), "AttentionIconPixmap" to Variant(emptyList<Pixmap>(), "a(iiay)"), "AttentionMovieName" to Variant(""),
            "ToolTip" to Variant(Tip("", emptyList(), title, detail), "(sa(iiay)ss)"), "ItemIsMenu" to Variant(false), "Menu" to Variant(org.freedesktop.dbus.ObjectPath(null, MENU), "o"),
        )

        @Suppress("UNCHECKED_CAST")
        override fun <A : Any?> Get(name: String, property: String): A = all()[property] as A
        override fun <A : Any?> Set(name: String, property: String, value: A) {}
        override fun GetAll(name: String): Map<String, Variant<*>> = if (name == "org.kde.StatusNotifierItem") all() else emptyMap()

        private val menu = object : Menus, Properties {
            override fun getObjectPath() = MENU
            override fun isRemote() = false

            private fun of(id: Int): Map<String, Variant<*>> = when {
                id == 0 -> mapOf("children-display" to Variant("submenu"))
                else -> rows.getOrNull(id - 1).let { r -> if (r == null) mapOf("type" to Variant("separator")) else mapOf("label" to Variant(r.text.replace("_", "__")), "enabled" to Variant(r.enabled), "visible" to Variant(true)) }
            }

            override fun GetLayout(parent: Int, depth: Int, names: List<String>) =
                Layout(UInt32(revision), Entry(parent, of(parent), if (parent != 0 || depth == 0) emptyList() else rows.indices.map { Variant(Entry(it + 1, of(it + 1), emptyList()), "(ia{sv}av)") }))

            override fun GetGroupProperties(ids: List<Int>, names: List<String>) = ids.ifEmpty { (0..rows.size).toList() }.map { EntryOnly(it, of(it)) }
            override fun GetProperty(id: Int, name: String): Variant<*> = of(id)[name] ?: Variant("")
            override fun Event(id: Int, event: String, data: Variant<*>, time: UInt32) { if (event == "opened") onMenu() else if (event == "clicked") rows.getOrNull(id - 1)?.run?.invoke() }
            override fun EventGroup(events: List<Clicked>): List<Int> { events.forEach { Event(it.id, it.event, it.data, it.time) }; return emptyList() }
            override fun AboutToShow(id: Int): Boolean { onMenu(); return false }
            override fun AboutToShowGroup(ids: List<Int>) = Shown(emptyList<Int>(), emptyList<Int>())

            @Suppress("UNCHECKED_CAST")
            override fun <A : Any?> Get(name: String, property: String): A = GetAll(MENUS)[property] as A
            override fun <A : Any?> Set(name: String, property: String, value: A) {}
            override fun GetAll(name: String): Map<String, Variant<*>> = mapOf("Version" to Variant(UInt32(3)), "TextDirection" to Variant("ltr"), "Status" to Variant("normal"), "IconThemePath" to Variant(emptyList<String>(), "as"))
        }
    }

    fun close() { runCatching { connection.disconnect() } }

    companion object {
        private const val WATCHER = "org.kde.StatusNotifierWatcher"
        private const val MENUS = "com.canonical.dbusmenu"
        private const val ITEM = "/StatusNotifierItem"
        private const val MENU = "/MenuBar"
        private const val APPEARANCE = "org.freedesktop.appearance"
        private const val SCHEME = "color-scheme"
        private const val GNOME = "org.gnome.desktop.wm.preferences"
        private const val LAYOUT = "button-layout"

        fun open(): Bus? = runCatching { Bus(DBusConnectionBuilder.forSessionBus().withShared(false).build()) }.getOrNull()
    }
}
