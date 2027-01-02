package app.yuanque.data

import app.yuanque.view.Look
import app.yuanque.view.WidgetFace
import app.yuliang.forecast.AlertMemory
import app.yuliang.model.BookData
import app.yuliang.model.Provider
import app.yuliang.model.Tracked
import app.yuliang.model.WindowKind
import app.yuliang.net.wireJson
import app.yuliang.parse.Region
import java.io.File
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable

/** 手机自己拿 Key 查的一个账户。Key 在 [Store.key] 里加密存着。 */
@Serializable
data class KeyAccount(
    val tracked: Tracked,
    val region: Region = Region.CHINA,
    /** 只有 GitHub Copilot 有：用户说自己是哪一档。 */
    val tier: Tier? = null,
    /** 只有 New API 中转站有：用户填的网址，见 [Shelf.site]。 */
    val site: String? = null,
    /** 上次问的时间和连着失败的次数，失败多了就问得慢一点。 */
    val askedAt: Instant? = null,
    val failures: Int = 0,
    /** 对方连着几次说 Key 不对。 */
    val refused: Int = 0,
    /** 用网页登录的，是什么时候登录的；填 Key 的是空的。 */
    val signedAt: Instant? = null,
) {
    /** 连着两次说 Key 不对，就当它真的不能用了，不是偶尔一次。 */
    val dead: Boolean get() = refused >= 2

    /** 网页登录一次最多用到哪天；填 Key 的是空的。 */
    val until: Instant? get() = signedAt?.let { at -> Door.of(tracked.provider)?.let { at + it.life } }

    /** 一个星期以内就到期的，返回是哪天。 */
    fun ending(now: Instant): Instant? = until?.takeIf { !dead && it - now < 7.days }

    /** 隔多久问一次：打开着 5 分钟，没打开 15 分钟。连着失败就成倍拉长，最多一个小时；Key 不能用了就不老去问，六个小时看一眼。 */
    fun due(now: Instant, every: Duration = 5.minutes): Boolean = askedAt == null || now - askedAt >= (if (dead) 6.hours else minOf(maxOf(every, if (signedAt == null) every else SIGNED) * (1 shl failures.coerceAtMost(4)), 60.minutes)) - 20.seconds

    companion object {
        /** 网页登录的半小时问一次就够：每次都要先换令牌，换的时候断网就得重新登录。 */
        private val SIGNED = 30.minutes
    }
}

/** 正在盯着的那个额度：从 [since] 盯到 [reset]。[account] 是 [key]。 */
@Serializable
data class Watching(val account: String, val window: WindowKind, val since: Instant, val reset: Instant)

@Serializable
data class Settings(
    val alerts: Boolean = true,
    val back: Boolean = true,
    val look: Look = Look.SYSTEM,
    val wallpaper: Boolean = true,
    val face: WidgetFace = WidgetFace.TIME,
    /** 不提醒的账户、概览里藏起来的账户，写的是 [app.yuanque.view.AccountView.id]。 */
    val muted: Set<String> = emptySet(),
    val hidden: Set<String> = emptySet(),
    val ends: List<End> = emptyList(),
    val keys: List<KeyAccount> = emptyList(),
    val watching: Watching? = null,
    /** 已经问过要不要允许后台刷新。答应没答应都不再问，设置里还能改。 */
    val askedBackground: Boolean = false,
    val memory: AlertMemory = AlertMemory(),
    /** 剩百分之几时先提醒一次。5 就是只用共用的那条规则。 */
    val line: Int = 5,
    /** 快重置了还剩很多、今天的份额用完、余额快花完，要不要说。 */
    val spare: Boolean = true,
    val today: Boolean = false,
    val money: Boolean = true,
    /** 查余额的账户低于多少提醒，单位是它自己的币种。没写的只看还够用几天。 */
    val floors: Map<String, Double> = emptyMap(),
    /** 夜里不打扰，和从几点到几点。 */
    val quiet: Boolean = false,
    val quietFrom: Int = 23,
    val quietTo: Int = 8,
    /** 每周、每月的额度只分给周一到周五。 */
    val workdays: Boolean = false,
    /** 安卓自己的几种提醒说过哪些，见 [Calls]。 */
    val told: Map<String, Instant> = emptyMap(),
    /** 走势存到哪一刻了，见 [Past]。 */
    val pastAt: Instant? = null,
    /** 用户自己排的账户顺序，写的是 [key]。空的就照原来的顺序。 */
    val order: List<String> = emptyList(),
    /** 套餐哪天到期，用户自己填的。写的是 [key]。 */
    val renewals: Map<String, Renewal> = emptyMap(),
    /** 打开要验指纹或锁屏密码。开着时，圆缺外面的金额也一起遮住。 */
    val lock: Boolean = false,
    /** 余额写成 ••••，里外都遮。 */
    val veil: Boolean = false,
    /** 有新版时在首页说一声。 */
    val news: Boolean = true,
    /** 上次去看版本号的时间，和看到的最新版。[passed] 是用户说不用再提的那一版。 */
    val newsAt: Instant? = null,
    val newest: String? = null,
    val passed: String? = null,
) {
    /** 圆缺外面（小组件、通知、快捷设置、屏保）要不要遮住金额。 */
    fun veiled(outside: Boolean): Boolean = veil || outside && lock

    /** 换手机时带走的那些：喜好带走，这台手机自己的记录、连着的电脑和锁不带。 */
    fun portable(): Settings = copy(ends = emptyList(), keys = emptyList(), watching = null, askedBackground = false, memory = AlertMemory(), told = emptyMap(), pastAt = null, lock = false, newsAt = null, newest = null, passed = null)
}

/** 全部落盘的东西。设置一个文件，每个来源的读数各一个文件，秘密另外加密。 */
class Store(private val dir: File, private val vault: Vault) {
    init { dir.mkdirs() }


    fun settings(): Settings = read("settings.json", Settings.serializer()) ?: Settings()
    fun save(settings: Settings) = write("settings.json", Settings.serializer(), settings)

    fun book(id: String): BookData = read("book-$id.json", BookData.serializer()) ?: BookData()
    fun save(id: String, book: BookData) = write("book-$id.json", BookData.serializer(), book)
    fun purse(): Purse = read("purse.json", Purse.serializer()) ?: Purse()
    fun save(purse: Purse) = write("purse.json", Purse.serializer(), purse)

    /** 9 天以前的走势。 */
    val past = Past(File(dir, "past.tsv"))

    fun dropBook(id: String) { File(dir, "book-$id.json").delete() }

    /** 系统密钥库偶尔会坏，先试一下能不能存，免得白用掉配对码。 */
    fun check() { if (runCatching { vault.open(vault.seal("ok")) }.getOrNull() != "ok") throw FaultException(Fault.VAULT) }

    fun secret(id: String): Secret? = open("end-$id")?.let { runCatching { wireJson.decodeFromString(Secret.serializer(), it) }.getOrNull() }
    fun saveSecret(id: String, secret: Secret) = seal("end-$id", wireJson.encodeToString(Secret.serializer(), secret))
    fun dropSecret(id: String) { File(dir, "end-$id").delete() }

    fun key(id: String): String? = open("key-$id")
    fun saveKey(id: String, key: String) = seal("key-$id", key)
    /** 网页登录的令牌，放在和 Key 一样的地方。 */
    fun ticket(id: String): Ticket? = key(id)?.let { runCatching { wireJson.decodeFromString(Ticket.serializer(), it) }.getOrNull() }
    fun saveTicket(id: String, ticket: Ticket) = saveKey(id, wireJson.encodeToString(Ticket.serializer(), ticket))
    fun dropKey(id: String) { File(dir, "key-$id").delete() }

    private fun open(name: String): String? = vault.open(runCatching { File(dir, name).readText() }.getOrNull())
    private fun seal(name: String, text: String) = put(name, vault.seal(text))

    private fun <T> read(name: String, serializer: KSerializer<T>): T? = runCatching { wireJson.decodeFromString(serializer, File(dir, name).readText()) }.getOrNull()

    /** 先写到旁边再换过去，写到一半断电也不会丢掉旧的。 */
    private fun put(name: String, text: String) {
        val temp = File(dir, "$name.tmp")
        temp.writeText(text)
        temp.renameTo(File(dir, name))
    }

    private fun <T> write(name: String, serializer: KSerializer<T>, value: T) = put(name, wireJson.encodeToString(serializer, value))
}
