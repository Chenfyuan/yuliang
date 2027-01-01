package app.yuliang.desktop

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * 把一段脚本接进 Claude Code 官方的状态栏设置。脚本把用量存到 .yuliang 里，
 * 再原样调用用户本来的状态栏命令，所以原来的显示不变。全程不碰登录令牌。
 */
class ClaudeSetup(
    private val home: Home,
    private val claudeDir: Path = Path.of(System.getenv("CLAUDE_CONFIG_DIR") ?: (System.getProperty("user.home") + "/.claude")),
) {
    enum class State { NOT_FOUND, READY, CONNECTED, BROKEN }

    private val settings: Path get() = claudeDir.resolve("settings.json")
    private val json = Json { prettyPrint = true; @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class) run { prettyPrintIndent = "  " } }
    private val windows = Os.current == Os.WINDOWS
    private val script: Path get() = home.file(if (windows) "claude-statusline.ps1" else "claude-statusline.sh")

    fun state(): State {
        if (!Files.isDirectory(claudeDir)) return State.NOT_FOUND
        val root = readSettings() ?: return State.BROKEN
        return if (isOurs(root["statusLine"]) && Files.exists(script)) State.CONNECTED else State.READY
    }

    fun connect() {
        check(Files.isDirectory(claudeDir)) { "没找到 Claude Code 的配置目录" }
        val root = readSettings() ?: error("settings.json 不是有效的 JSON，没有改动它")
        val current = root["statusLine"] as? JsonObject
        if (!isOurs(current)) {
            val command = (current?.get("command") as? JsonPrimitive)?.contentOrNull
            Files.deleteIfExists(home.file(PREVIOUS))
            Files.deleteIfExists(home.file(PREVIOUS_JSON))
            if (current != null) home.write(PREVIOUS_JSON, current.toString())
            if (command != null) home.write(PREVIOUS, command)
        }
        // Windows 自带的 PowerShell 5 看到 BOM 才按 UTF-8 读脚本，没有的话中文会乱
        home.write(script.fileName.toString(), if (windows) "\uFEFF" + POWERSHELL else SHELL)
        Home.private(script, "rwx------")
        if (Files.exists(settings)) Files.copy(settings, home.file("claude-settings-backup.json"), StandardCopyOption.REPLACE_EXISTING)
        val ours = (current ?: JsonObject(emptyMap())) + mapOf("type" to JsonPrimitive("command"), "command" to JsonPrimitive(command()))
        writeSettings(JsonObject(root + ("statusLine" to JsonObject(ours))))
    }

    fun disconnect() {
        val root = readSettings() ?: error("settings.json 不是有效的 JSON，没有改动它")
        if (isOurs(root["statusLine"])) {
            val previous = home.read(PREVIOUS_JSON)?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() }
            writeSettings(JsonObject(if (previous != null) root + ("statusLine" to previous) else root - "statusLine"))
        }
        listOf(PREVIOUS, PREVIOUS_JSON, script.fileName.toString(), DATA).forEach { Files.deleteIfExists(home.file(it)) }
    }

    /** Windows 上 Claude Code 可能用 Git Bash 也可能用 PowerShell 执行，路径写正斜杠两边都认。 */
    private fun command(): String {
        val path = script.toString().replace('\\', '/')
        return if (windows) "powershell -NoProfile -ExecutionPolicy Bypass -File \"$path\"" else "\"$path\""
    }

    private fun isOurs(line: Any?): Boolean =
        ((line as? JsonObject)?.get("command") as? JsonPrimitive)?.contentOrNull?.contains("claude-statusline.") == true &&
            ((line["command"] as JsonPrimitive).content).contains(home.dir.fileName.toString())

    private fun readSettings(): JsonObject? {
        if (!Files.exists(settings)) return JsonObject(emptyMap())
        val text = runCatching { Files.readString(settings) }.getOrNull() ?: return null
        if (text.isBlank()) return JsonObject(emptyMap())
        return runCatching { Json.parseToJsonElement(text) as JsonObject }.getOrNull()
    }

    private fun writeSettings(root: JsonObject) {
        // settings.json 可能是指向 dotfiles 仓库的软链接，要写到真正的文件里，不能把链接换掉
        val target = if (Files.exists(settings)) settings.toRealPath() else settings
        val temp = target.resolveSibling("settings.json.yuliang")
        Files.writeString(temp, json.encodeToString(JsonObject.serializer(), root) + "\n")
        if (Files.exists(target) && !windows) runCatching { Files.setPosixFilePermissions(temp, Files.getPosixFilePermissions(target)) }
        Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING)
    }

    companion object {
        const val DATA = "claude-status.json"
        private const val PREVIOUS = "previous-statusline"
        private const val PREVIOUS_JSON = "previous-statusline.json"

        private val SHELL = """
            |#!/bin/sh
            |# 由“余量”生成：存下 Claude Code 给状态栏的用量，再调用你原来的状态栏命令。
            |dir=${'$'}(cd "${'$'}(dirname "${'$'}0")" && pwd)
            |input=${'$'}(cat)
            |umask 077
            |case "${'$'}input" in
            |  *'"rate_limits"'*)
            |    tmp="${'$'}dir/$DATA.${'$'}${'$'}"
            |    printf '%s' "${'$'}input" > "${'$'}tmp" && mv -f "${'$'}tmp" "${'$'}dir/$DATA"
            |    ;;
            |esac
            |if [ -s "${'$'}dir/$PREVIOUS" ]; then
            |  run=${'$'}(command -v bash || command -v sh)
            |  printf '%s' "${'$'}input" | "${'$'}run" "${'$'}dir/$PREVIOUS"
            |else
            |  flat=${'$'}(printf '%s' "${'$'}input" | tr -d ' \n\t')
            |  left() {
            |    used=${'$'}(printf '%s' "${'$'}flat" | sed -n "s/.*\"${'$'}1\":{[^}]*\"used_percentage\":\([0-9]*\).*/\1/p")
            |    [ -n "${'$'}used" ] && printf '%s剩 %s%%  ' "${'$'}2" "${'$'}((100 - used))"
            |  }
            |  left five_hour '5 小时'
            |  left seven_day '每周'
            |fi
            |exit 0
            |""".trimMargin()

        private val POWERSHELL = """
            |# 由“余量”生成：存下 Claude Code 给状态栏的用量，再调用你原来的状态栏命令。
            |${'$'}utf8 = New-Object System.Text.UTF8Encoding ${'$'}false
            |[Console]::InputEncoding = ${'$'}utf8
            |[Console]::OutputEncoding = ${'$'}utf8
            |${'$'}OutputEncoding = ${'$'}utf8
            |${'$'}dir = Split-Path -Parent ${'$'}MyInvocation.MyCommand.Path
            |${'$'}text = [Console]::In.ReadToEnd()
            |if (${'$'}text.Contains('"rate_limits"')) {
            |  ${'$'}tmp = Join-Path ${'$'}dir "$DATA.${'$'}PID"
            |  [IO.File]::WriteAllText(${'$'}tmp, ${'$'}text, ${'$'}utf8)
            |  Move-Item -Force ${'$'}tmp (Join-Path ${'$'}dir '$DATA')
            |}
            |${'$'}previous = Join-Path ${'$'}dir '$PREVIOUS'
            |if (Test-Path ${'$'}previous) {
            |  ${'$'}git = (Get-Command git -ErrorAction SilentlyContinue).Source
            |  ${'$'}bash = if (${'$'}git) { Join-Path (Split-Path -Parent (Split-Path -Parent ${'$'}git)) 'bin\bash.exe' }
            |  if (${'$'}bash -and (Test-Path ${'$'}bash)) { ${'$'}text | & ${'$'}bash (${'$'}previous -replace '\\', '/') }
            |  else { ${'$'}text | powershell -NoProfile -Command ([IO.File]::ReadAllText(${'$'}previous, ${'$'}utf8)) }
            |} else {
            |  ${'$'}limits = (${'$'}text | ConvertFrom-Json).rate_limits
            |  ${'$'}parts = @()
            |  if (${'$'}limits.five_hour) { ${'$'}parts += "5 小时剩 ${'$'}([math]::Floor(100 - ${'$'}limits.five_hour.used_percentage))%" }
            |  if (${'$'}limits.seven_day) { ${'$'}parts += "每周剩 ${'$'}([math]::Floor(100 - ${'$'}limits.seven_day.used_percentage))%" }
            |  ${'$'}parts -join '  '
            |}
            |exit 0
            |""".trimMargin()
    }
}
