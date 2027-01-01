package app.yuanque.desktop.host

import app.yuliang.words.Wording
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * 可选的状态栏接入：把一段脚本接进 Claude Code 官方的状态栏设置。脚本把用量存到圆缺的文件夹里，
 * 再原样调用用户本来的状态栏命令，所以原来的显示不变。全程不碰登录令牌。
 */
class ClaudeSetup(
    private val home: Home,
    private val claudeDir: Path = Path.of(System.getenv("CLAUDE_CONFIG_DIR") ?: "${Home.user}/.claude"),
) {
    enum class State { NOT_FOUND, READY, CONNECTED, BROKEN }

    /** 状态栏脚本的情况：从没运行过、运行过但没有额度、收到过额度。 */
    enum class Heard { NEVER, NO_LIMITS, WORKING }

    class Broken : Exception()

    private val settings: Path get() = claudeDir.resolve("settings.json")
    private val script: Path get() = home.file(SCRIPT)
    @OptIn(ExperimentalSerializationApi::class)
    private val json = Json { prettyPrint = true; prettyPrintIndent = "  " }

    fun state(): State {
        if (!Files.isDirectory(claudeDir)) return State.NOT_FOUND
        val root = readSettings() ?: return State.BROKEN
        return if (isOurs(root["statusLine"]) && Files.exists(script)) State.CONNECTED else State.READY
    }

    val heard: Heard get() = if (Files.exists(home.file(DATA))) Heard.WORKING else if (Files.exists(home.file(SEEN))) Heard.NO_LIMITS else Heard.NEVER

    /** 设置里有没有填别家的地址或 Key（CC Switch 就是这么切换的）。只看这几项是不是空的，里面的内容不显示也不保存。 */
    fun usesAnotherProvider(): Boolean {
        val root = readSettings() ?: return false
        val env = root["env"] as? JsonObject
        return "apiKeyHelper" in root || ELSEWHERE.any { !(env?.get(it) as? JsonPrimitive)?.contentOrNull.isNullOrEmpty() }
    }

    fun connect(wording: Wording) {
        val root = readSettings() ?: throw Broken()
        val current = root["statusLine"] as? JsonObject
        if (!isOurs(current)) {
            home.delete(PREVIOUS)
            home.delete(PREVIOUS_JSON)
            if (current != null) home.write(PREVIOUS_JSON, current.toString())
            (current?.get("command") as? JsonPrimitive)?.contentOrNull?.let { home.write(PREVIOUS, it) }
        }
        writeScript(wording)
        if (Files.exists(settings)) Files.copy(settings, home.file("claude-settings-backup.json"), StandardCopyOption.REPLACE_EXISTING)
        // 留着用户设过的 padding 之类，只换命令
        val ours = current.orEmpty() + mapOf("type" to JsonPrimitive("command"), "command" to JsonPrimitive("\"$script\""))
        writeSettings(JsonObject(root + ("statusLine" to JsonObject(ours))))
    }

    /** 已经接入的，把脚本换成这一版的，别的都不动。 */
    fun renew(wording: Wording) { if (state() == State.CONNECTED) writeScript(wording) }

    fun disconnect() {
        val root = readSettings() ?: throw Broken()
        if (isOurs(root["statusLine"])) {
            val previous = home.read(PREVIOUS_JSON)?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() }
            writeSettings(JsonObject(if (previous != null) root + ("statusLine" to previous) else root - "statusLine"))
        }
        listOf(PREVIOUS, PREVIOUS_JSON, SCRIPT, DATA, SEEN).forEach(home::delete)
    }

    private fun writeScript(wording: Wording) {
        val text = ClaudeSetup::class.java.getResource("/claude-statusline.sh")!!.readText()
            .replace("@FIVE@", wording.statusLine(five = true)).replace("@WEEK@", wording.statusLine(five = false))
        if (home.read(SCRIPT) != text) home.write(SCRIPT, text)
        Home.private(script, "rwx------")
    }

    private fun Wording.statusLine(five: Boolean) = if (this === Wording.ZH) (if (five) "5 小时剩 %s%%  " else "每周剩 %s%%  ") else if (five) "5-hour %s%% left  " else "Weekly %s%% left  "

    private fun isOurs(line: Any?): Boolean = ((line as? JsonObject)?.get("command") as? JsonPrimitive)?.contentOrNull
        ?.let { "claude-statusline." in it && (Home.isOurs(it) || home.dir.fileName.toString() in it) } == true

    private fun readSettings(): JsonObject? {
        if (!Files.exists(settings)) return JsonObject(emptyMap())
        val text = runCatching { Files.readString(settings) }.getOrNull() ?: return null
        if (text.isBlank()) return JsonObject(emptyMap())
        return runCatching { Json.parseToJsonElement(text) as JsonObject }.getOrNull()
    }

    private fun writeSettings(root: JsonObject) {
        // settings.json 可能是指向 dotfiles 仓库的软链接，要写到真正的文件里，不能把链接换掉
        val target = if (Files.exists(settings)) settings.toRealPath() else settings
        val temp = target.resolveSibling("settings.json.yuanque")
        Files.writeString(temp, json.encodeToString(JsonObject.serializer(), root) + "\n")
        if (Files.exists(target)) runCatching { Files.setPosixFilePermissions(temp, Files.getPosixFilePermissions(target)) }
        Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING)
    }

    companion object {
        const val DATA = "claude-status.json"
        private const val SEEN = "claude-status.seen"
        private const val SCRIPT = "claude-statusline.sh"
        private const val PREVIOUS = "previous-statusline"
        private const val PREVIOUS_JSON = "previous-statusline.json"
        private val ELSEWHERE = listOf("ANTHROPIC_BASE_URL", "ANTHROPIC_AUTH_TOKEN", "ANTHROPIC_API_KEY", "CLAUDE_CODE_USE_BEDROCK", "CLAUDE_CODE_USE_VERTEX", "CLAUDE_CODE_USE_FOUNDRY")
    }
}
