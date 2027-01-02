package app.yuanque.desktop.host

import app.yuliang.model.Account
import app.yuliang.model.EachSerializer
import app.yuliang.model.Provider
import app.yuliang.model.Tracked
import app.yuliang.parse.Region
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermissions

/** 打包时从根目录的 VERSION 放进来。 */
val APP_VERSION: String = Home::class.java.getResource("/VERSION")?.readText()?.trim() ?: "0"

enum class Shade { SYSTEM, LIGHT, DARK }

/** 界面用哪种语言。 */
enum class Tongue { SYSTEM, ZH, EN }

/** 电脑版能加的服务。别的先只有手机有，等手机定稿再加过来，这里先不列出来。 */
val LISTED: List<Provider> = listOf(
    Provider.CLAUDE_CODE, Provider.CODEX, Provider.GROK, Provider.COPILOT, Provider.KIRO, Provider.MINIMAX,
    Provider.MOONSHOT, Provider.SILICONFLOW, Provider.OPENROUTER, Provider.DEEPSEEK,
)

/** 填 Key 就能查的，别的靠官方程序。 */
val Provider.keyed: Boolean get() = !metered || this == Provider.MINIMAX

/** 没找到官方办法分开几个账号的，只做一个账户。 */
val Provider.single: Boolean get() = this == Provider.KIRO || this == Provider.GROK || this == Provider.COPILOT

/** 国内版和国际版的 Key 不通用，要用户自己选。 */
val Provider.regional: Boolean get() = this == Provider.MINIMAX || this == Provider.MOONSHOT || this == Provider.SILICONFLOW

/** 这台电脑上跟踪的一个账户。[id] 以后不变，见 docs/同步.md。 */
@Serializable
data class LocalAccount(
    val id: String,
    val provider: Provider,
    val name: String? = null,
    /** 官方程序放登录和日志的目录。空的就是这台电脑平时用的那个。 */
    val dir: String? = null,
    /** [dir] 是圆缺建的，移除账户时可以一起删。用户自己的目录只读不删。 */
    val owned: Boolean = false,
    /** 用 Key 的服务分国内版和国际版。 */
    val region: Region? = null,
) {
    val account: Account get() = Account(provider, name)
}

object EachLocalAccount : EachSerializer<LocalAccount>(LocalAccount.serializer())
object EachAccount : EachSerializer<Account>(Account.serializer())
object EachProvider : EachSerializer<Provider>(Provider.serializer())

@Serializable
data class Config(
    @Serializable(EachLocalAccount::class) val accounts: List<LocalAccount> = emptyList(),
    /** 自动找过的工具。以后版本多出来的新工具会自动加上，用户移除过的不会再冒出来。 */
    @Serializable(EachProvider::class) val known: List<Provider> = emptyList(),
    /** 照样查，只是不放在概览和托盘面板里。 */
    @Serializable(EachAccount::class) val hidden: List<Account> = emptyList(),
    /** 快用完时不提醒的账户。 */
    @Serializable(EachAccount::class) val muted: List<Account> = emptyList(),
    val server: String = "",
    /** 开着“同步到手机”，让局域网里配对过的手机来读。 */
    val phones: Boolean = false,
    /** 在别的设备上显示的电脑名，空的用主机名。 */
    val device: String = "",
    val alerts: Boolean = true,
    /** 用完过的额度重置后说一声。 */
    val back: Boolean = true,
    val look: Shade = Shade.SYSTEM,
    val language: Tongue = Tongue.SYSTEM,
    /** 关掉窗口后已经说过一次“还在后台运行”。 */
    val toldBackground: Boolean = false,
    /** 看过第一次打开的那一页了。 */
    val welcomed: Boolean = false,
) {
    fun of(provider: Provider): List<LocalAccount> = accounts.filter { it.provider == provider }

    fun show(account: Account, on: Boolean) = copy(hidden = if (on) hidden - account else (hidden + account).distinct())
    fun mute(account: Account, on: Boolean) = copy(muted = if (on) (muted + account).distinct() else muted - account)

    /** 改名后，藏没藏、提不提醒跟着走。 */
    fun renamed(id: String, name: String?): Config {
        val old = accounts.firstOrNull { it.id == id } ?: return this
        val now = old.copy(name = name)
        fun List<Account>.moved() = map { if (it == old.account) now.account else it }
        return copy(accounts = accounts.map { if (it.id == id) now else it }, hidden = hidden.moved(), muted = muted.moved())
    }

    companion object {
        /** 装了就能读、不用用户填东西的，第一次打开时都先加上，没装的不显示。 */
        val FOUND_BY_ITSELF = LISTED.filter { it.metered && it != Provider.MINIMAX }
    }
}

/**
 * 所有数据都在用户目录下的 .yuanque 里，只有本人能读。以前叫“余量”时放在 .yuliang 里，装过的人继续用那个文件夹：
 * Claude Code 的设置里写着那里的脚本路径，搬走就断了。
 */
class Home(val dir: Path = System.getenv("YUANQUE_HOME")?.let(Path::of) ?: choose(user.toPath())) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true; coerceInputValues = true }

    init {
        Files.createDirectories(dir)
        private(dir, "rwx------")
    }

    fun file(name: String): Path = dir.resolve(name)

    /** [hasKey] 是说这家以前存过 Key 没有，从“余量”升级时用。 */
    fun loadConfig(hasKey: (Provider) -> Boolean = { false }): Config {
        val root = read("config.json")?.let { runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull() } ?: JsonObject(emptyMap())
        val saved = runCatching { json.decodeFromJsonElement(Config.serializer(), root) }.getOrDefault(Config())
        fun wanted(provider: Provider) = (root[provider.name.lowercase()] as? JsonPrimitive)?.booleanOrNull != false
        val news = (Config.FOUND_BY_ITSELF - saved.known.toSet()).filter { p -> wanted(p) && saved.of(p).isEmpty() } +
            (if ("accounts" in root) emptyList() else listOf(Provider.OPENROUTER, Provider.DEEPSEEK).filter(hasKey))
        return saved.copy(
            accounts = saved.accounts + news.map { LocalAccount(Tracked.newId(), it) },
            known = (saved.known + Config.FOUND_BY_ITSELF).distinct(),
            // 从“余量”升级来的不用再看一遍介绍
            welcomed = saved.welcomed || ("accounts" !in root && root.isNotEmpty()),
            // “余量”只有中文，升级上来不该忽然变成英文
            language = if (root.isNotEmpty() && "language" !in root) Tongue.ZH else saved.language,
        ).also { if (it != saved) saveConfig(it) }
    }

    fun saveConfig(config: Config) = write("config.json", json.encodeToString(Config.serializer(), config))

    /** 先写临时文件再改名，写到一半断电也不会留下半截文件。 */
    fun write(name: String, text: String) {
        val temp = file("$name.tmp")
        Files.writeString(temp, text)
        private(temp, "rw-------")
        Files.move(temp, file(name), StandardCopyOption.REPLACE_EXISTING)
    }

    fun append(name: String, text: String) {
        val made = !Files.exists(file(name))
        Files.writeString(file(name), text, StandardOpenOption.CREATE, StandardOpenOption.APPEND)
        if (made) private(file(name), "rw-------")
    }

    fun read(name: String): String? = file(name).takeIf(Files::exists)?.let { runCatching { Files.readString(it) }.getOrNull() }

    fun delete(name: String) { Files.deleteIfExists(file(name)) }

    companion object {
        private const val FOLDER = ".yuanque"
        private const val OLD_FOLDER = ".yuliang"

        val user: File get() = File(System.getenv("HOME")?.takeIf { it.startsWith("/") } ?: System.getProperty("user.home"))

        fun choose(user: Path): Path {
            val now = user.resolve(FOLDER)
            val old = user.resolve(OLD_FOLDER)
            return if (!Files.exists(now) && listOf("config.json", "history.jsonl").any { Files.exists(old.resolve(it)) }) old else now
        }

        /** 设置里写的路径是不是我们的数据文件夹。 */
        fun isOurs(path: String) = FOLDER in path || OLD_FOLDER in path

        fun private(path: Path, mode: String) {
            runCatching { Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(mode)) }
        }
    }
}
