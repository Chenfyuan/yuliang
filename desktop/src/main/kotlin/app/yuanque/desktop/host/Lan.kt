package app.yuanque.desktop.host

import java.io.File
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

/** 手机从局域网里怎么找到这台电脑。 */
object Lan {
    /** 一块网卡。[real] 是真的网卡，或者桥接着真网卡；[metric] 有值是说上网走它，越小越优先。 */
    data class Card(val name: String, val addresses: List<String>, val real: Boolean, val metric: Int? = null)

    /** 测试时换成别的网卡。 */
    internal var found: () -> List<Card> = ::cards

    /** 二维码里写的地址，手机从前往后试。 */
    fun addresses(port: Int): List<String> = (pick(found()) + listOfNotNull(localName())).map { "http://$it:$port" }

    /**
     * 上网走的那块排在最前。Docker、虚拟机、VPN 的地址手机连不上，不写；只有 Tailscale 例外，手机上也装了就连得到，放最后。
     * 一块真网卡都没有（比如自己就在容器里），就用上网走的那块。
     */
    fun pick(cards: List<Card>): List<String> {
        fun Card.usable(test: (String) -> Boolean) = addresses.filter(test)
        val sorted = cards.sortedBy { it.metric ?: Int.MAX_VALUE }
        val home = sorted.filter { it.real }.flatMap { it.usable(::isHome) }.ifEmpty { sorted.filter { it.metric != null }.flatMap { it.usable(::isHome) }.take(1) }
        return (home.take(3) + sorted.filter { it.name.startsWith("tailscale") }.flatMap { it.usable(::isTailscale) }.take(1)).distinct()
    }

    private fun parts(address: String) = address.split('.').mapNotNull { it.toIntOrNull() }.takeIf { it.size == 4 }

    private fun isHome(address: String): Boolean = parts(address)?.let { p -> p[0] == 10 || p[0] == 192 && p[1] == 168 || p[0] == 172 && p[1] in 16..31 } == true
    private fun isTailscale(address: String): Boolean = parts(address)?.let { p -> p[0] == 100 && p[1] in 64..127 } == true

    /** 是不是从家里的网络来的。电脑直接连着公网时，外面来的一律不理。 */
    fun isNear(from: InetAddress): Boolean = from.isLoopbackAddress || from.isLinkLocalAddress || from.isSiteLocalAddress ||
        if (from is Inet4Address) isTailscale(from.hostAddress) else from.address[0].toInt() and 0xFE == 0xFC

    private fun cards(): List<Card> {
        val routes = defaultRoutes(runCatching { File("/proc/net/route").readText() }.getOrDefault(""))
        return runCatching { NetworkInterface.getNetworkInterfaces().toList() }.getOrDefault(emptyList()).filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
            .map { card -> Card(card.name, card.inetAddresses.toList().filterIsInstance<Inet4Address>().map { it.hostAddress }, isReal(card.name), routes[card.name]) }
    }

    /** 有 device 的是真网卡。网桥、绑定、VLAN 看它下面接着谁：虚拟机用的网桥下面没有真网卡。 */
    internal fun isReal(name: String, root: File = File("/sys/class/net"), depth: Int = 0): Boolean {
        val dir = File(root, name)
        return File(dir, "device").exists() || depth < 4 && dir.list().orEmpty().any { it.startsWith("lower_") && isReal(it.removePrefix("lower_"), root, depth + 1) }
    }

    /** /proc/net/route 里目的地和掩码都是 0 的就是上网走的，同一块网卡取最优先的。 */
    internal fun defaultRoutes(table: String): Map<String, Int> = table.lines().drop(1).map { it.split(Regex("\\s+")) }
        .filter { it.size > 7 && it[1] == "00000000" && it[7] == "00000000" }.groupBy({ it[0] }, { it[6].toIntOrNull() ?: 0 }).mapValues { it.value.min() }

    /** 换了 IP 以后手机还能靠这个名字找过来。要有 Avahi 在运行，别的设备才认得。 */
    private fun localName(): String? = if (!File("/run/avahi-daemon/pid").exists()) null else
        runCatching { InetAddress.getLocalHost().hostName.substringBefore('.') }.getOrNull()?.takeIf { it.isNotBlank() && it != "localhost" }?.let { "$it.local" }

    /**
     * 防火墙开着时，给出放行 [port] 的命令，由用户自己运行。没有防火墙返回 null。
     * 只看它在不在运行：查具体规则要管理员权限，会弹出输密码的窗口。Fedora Workstation 默认就放行这些端口，所以界面上只在连不上时才提。
     */
    fun openPort(port: Int): String? = when {
        running("firewalld") -> "sudo firewall-cmd --add-port=$port/tcp && sudo firewall-cmd --permanent --add-port=$port/tcp"
        runCatching { File("/etc/ufw/ufw.conf").readLines().any { it.trim().equals("ENABLED=yes", true) } }.getOrDefault(false) -> "sudo ufw allow $port/tcp"
        else -> null
    }

    private fun running(service: String) = Commands.find("systemctl")?.let { Commands.run(it, "is-active", "--quiet", service, seconds = 5)?.code } == 0
}
