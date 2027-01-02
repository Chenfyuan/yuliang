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
    /** 上次问的时间和连着失败的次数，失败多了就问得慢一点。 */
    val askedAt: Instant? = null,
    val failures: Int = 0,
    /** 对方连着几次说 Key 不对。 */
    val refused: Int = 0,
) {
    /** 连着两次说 Key 不对，就当它真的不能用了，不是偶尔一次。 */
    val dead: Boolean get() = refused >= 2

    /** 隔多久问一次：打开着 5 分钟，没打开 15 分钟。连着失败就成倍拉长，最多一个小时；Key 不能用了就不老去问，六个小时看一眼。 */
    fun due(now: Instant, every: Duration = 5.minutes): Boolean = askedAt == null || now - askedAt >= (if (dead) 6.hours else minOf(every * (1 shl failures.coerceAtMost(4)), 60.minutes)) - 20.seconds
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
)

/** 全部落盘的东西。设置一个文件，每个来源的读数各一个文件，秘密另外加密。 */
class Store(private val dir: File, private val vault: Vault) {
    init { dir.mkdirs() }


    fun settings(): Settings = read("settings.json", Settings.serializer()) ?: Settings()
    fun save(settings: Settings) = write("settings.json", Settings.serializer(), settings)

    fun book(id: String): BookData = read("book-$id.json", BookData.serializer()) ?: BookData()
    fun save(id: String, book: BookData) = write("book-$id.json", BookData.serializer(), book)
    fun purse(): Purse = read("purse.json", Purse.serializer()) ?: Purse()
    fun save(purse: Purse) = write("purse.json", Purse.serializer(), purse)

    fun dropBook(id: String) { File(dir, "book-$id.json").delete() }

    /** 系统密钥库偶尔会坏，先试一下能不能存，免得白用掉配对码。 */
    fun check() { if (runCatching { vault.open(vault.seal("ok")) }.getOrNull() != "ok") throw FaultException(Fault.VAULT) }

    fun secret(id: String): Secret? = open("end-$id")?.let { runCatching { wireJson.decodeFromString(Secret.serializer(), it) }.getOrNull() }
    fun saveSecret(id: String, secret: Secret) = seal("end-$id", wireJson.encodeToString(Secret.serializer(), secret))
    fun dropSecret(id: String) { File(dir, "end-$id").delete() }

    fun key(id: String): String? = open("key-$id")
    fun saveKey(id: String, key: String) = seal("key-$id", key)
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

    companion object {
        /** 手机能直接查的几家，顺序同功能清单。 */
        val KEYED = listOf(Provider.COPILOT, Provider.MINIMAX, Provider.GLM, Provider.KIMI_CODE, Provider.MIMO, Provider.MOONSHOT, Provider.SILICONFLOW, Provider.OPENROUTER, Provider.DEEPSEEK)

        /** 官方没有公开说明接口的，填 Key 的页面上要写明。 */
        val UNPUBLISHED = setOf(Provider.GLM, Provider.KIMI_CODE)

        /** 手机没有官方办法查的两家，和它们自己的用量页。网址见 support.claude.com/en/articles/9797557 和 developers.openai.com/cookbook/articles/sign-in-with-chatgpt。 */
        val OFFICIAL = mapOf(Provider.CLAUDE_CODE to "https://claude.ai/settings/usage", Provider.CODEX to "https://chatgpt.com/settings/usage")

        /**
         * 能选哪几版。国内版和国际版账号不通的，要让用户自己选；只有一个的不用选。
         * 硅基流动国内版的余额接口 2026-08-14 停了（docs.siliconflow.cn/docs/release-notes/overview），国际版的说明里还在。
         */
        fun regions(p: Provider): List<Region> = when (p) { Provider.MINIMAX, Provider.GLM, Provider.KIMI_CODE, Provider.MOONSHOT -> Region.entries; Provider.SILICONFLOW -> listOf(Region.GLOBAL); else -> listOf(Region.CHINA) }
    }
}
