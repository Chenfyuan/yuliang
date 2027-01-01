package app.yuliang.desktop

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermissions

/** 打包时从根目录的 VERSION 放进来。 */
val APP_VERSION: String = Home::class.java.getResource("/VERSION")?.readText()?.trim() ?: "0"

enum class Os {
    MAC, WINDOWS, LINUX;

    companion object {
        val current: Os = System.getProperty("os.name").lowercase().let {
            when {
                "mac" in it -> MAC
                "win" in it -> WINDOWS
                else -> LINUX
            }
        }
    }
}

enum class Look(val label: String) { SYSTEM("跟随系统"), LIGHT("浅色"), DARK("深色") }

@Serializable
data class Config(
    val codex: Boolean = true,
    val kiro: Boolean = true,
    val server: String = "",
    val alerts: Boolean = true,
    val look: Look = Look.SYSTEM,
)

/** 所有数据都在用户目录下的 .yuliang 里，只有本人能读。 */
class Home(val dir: Path = Path.of(System.getenv("YULIANG_HOME") ?: (System.getProperty("user.home") + "/.yuliang"))) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true; coerceInputValues = true }

    init {
        Files.createDirectories(dir)
        private(dir, "rwx------")
    }

    fun file(name: String): Path = dir.resolve(name)

    fun loadConfig(): Config = runCatching { json.decodeFromString<Config>(Files.readString(file("config.json"))) }.getOrDefault(Config())
    fun saveConfig(config: Config) = write("config.json", json.encodeToString(Config.serializer(), config))

    /** 先写临时文件再改名，写到一半断电也不会留下半截文件。 */
    fun write(name: String, text: String) {
        val temp = file("$name.tmp")
        Files.writeString(temp, text)
        private(temp, "rw-------")
        Files.move(temp, file(name), StandardCopyOption.REPLACE_EXISTING)
    }

    fun append(name: String, text: String) {
        Files.writeString(file(name), text, StandardOpenOption.CREATE, StandardOpenOption.APPEND)
    }

    fun read(name: String): String? = file(name).takeIf(Files::exists)?.let { runCatching { Files.readString(it) }.getOrNull() }

    companion object {
        fun private(path: Path, mode: String) {
            if (Os.current != Os.WINDOWS) runCatching { Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(mode)) }
        }

        val user: File get() = File(System.getProperty("user.home"))
    }
}
