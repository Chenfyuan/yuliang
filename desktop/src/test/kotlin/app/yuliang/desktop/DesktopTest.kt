package app.yuliang.desktop

import app.yuliang.model.Provider
import app.yuliang.model.WindowKind
import java.awt.Dimension
import java.awt.Point
import java.awt.Rectangle
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopTest {
    private val root: Path = Files.createTempDirectory("yuliang test 空格")
    private val home = Home(root.resolve(".yuliang"))
    private val claude: Path = Files.createDirectories(root.resolve(".claude"))
    private val setup = ClaudeSetup(home, claude)
    private val settings = claude.resolve("settings.json")
    private val input = """{"session_id":"s","cwd":"/a b","rate_limits":{"five_hour":{"used_percentage":78.4,"resets_at":1799999999},"seven_day":{"used_percentage":39,"resets_at":1800000000}}}"""

    private fun statusLine(): String {
        val command = Regex("\"command\": \"(.*)\"").findAll(Files.readString(settings)).last().groupValues[1].replace("\\\"", "\"")
        return Commands.exec(listOf("sh", "-c", command), 10, input = input)!!.out
    }

    @Test fun versionComesFromTheOneFile() = assertEquals(File("../VERSION").readText().trim(), APP_VERSION)

    @Test fun connectsWithoutExistingStatusLine() {
        Files.writeString(settings, """{"model":"opus","permissions":{"allow":["Bash(ls:*)"]}}""")
        assertEquals(ClaudeSetup.State.READY, setup.state())
        setup.connect()
        assertEquals(ClaudeSetup.State.CONNECTED, setup.state())
        assertEquals("5 小时剩 22%  每周剩 61%", statusLine().trim())
        val got = ClaudeCollector(home).poll()
        assertEquals(mapOf(WindowKind.FIVE_HOUR to 78.4, WindowKind.WEEK to 39.0), got.associate { it.window to it.usedPercent })
        setup.disconnect()
        assertEquals("{\"model\":\"opus\",\"permissions\":{\"allow\":[\"Bash(ls:*)\"]}}", Files.readString(settings).replace(Regex("\\s"), ""))
    }

    @Test fun keepsTheUsersOwnStatusLine() {
        val own = """{"statusLine":{"type":"command","command":"read x; echo \"mine: ${'$'}{#x}\" && echo 'second'","padding":0,"refreshInterval":5},"z":1}"""
        Files.writeString(settings, own)
        setup.connect()
        setup.connect()
        assertTrue("\"refreshInterval\": 5" in Files.readString(settings))
        assertEquals("mine: ${input.length}\nsecond\n", statusLine())
        setup.disconnect()
        assertEquals(own.filterNot { it == ' ' }, Files.readString(settings).filterNot { it.isWhitespace() })
        assertFalse(Files.exists(home.file("claude-statusline.sh")))
    }

    @Test fun neverTouchesBrokenSettings() {
        Files.writeString(settings, "{ // 注释\n \"a\": 1 }")
        assertEquals(ClaudeSetup.State.BROKEN, setup.state())
        assertFailsWith<IllegalStateException> { setup.connect() }
        assertEquals("{ // 注释\n \"a\": 1 }", Files.readString(settings))
    }

    @Test fun writesThroughSymlink() {
        val real = root.resolve("dotfiles.json")
        Files.writeString(real, "{}")
        Files.createSymbolicLink(settings, real)
        setup.connect()
        assertTrue(Files.isSymbolicLink(settings))
        assertTrue("claude-statusline" in Files.readString(real))
    }

    @Test fun codexTakesNewestRecordAcrossSessions() {
        fun log(day: String, name: String, vararg lines: String) =
            File(root.toFile(), ".codex/sessions/2026/12/$day").apply { mkdirs() }.resolve(name).writeText(lines.joinToString("\n", postfix = "\n"))
        fun record(at: String, used: Double) =
            """{"timestamp":"$at","type":"event_msg","payload":{"type":"token_count","rate_limits":{"limit_id":"codex","primary":{"used_percent":$used,"window_minutes":300,"resets_at":1799999999},"secondary":null}}}"""
        log("30", "rollout-a.jsonl", record("2026-12-30T10:00:00Z", 10.0))
        log("31", "rollout-b.jsonl", record("2026-12-31T10:00:00Z", 20.0), record("2026-12-31T11:00:00Z", 30.0), """{"type":"other"}""")
        log("31", "rollout-c.jsonl", """{"type":"no limits here"}""")
        val collector = CodexCollector(root.resolve(".codex").toFile())
        val got = collector.pollLogs().single()
        assertEquals(Provider.CODEX to 30.0, got.provider to got.usedPercent)
        assertTrue(collector.pollLogs().isEmpty(), "没有新内容就不重复读")
    }

    @Test fun secretsFallBackToPrivateFile() {
        val secrets = Secrets(home)
        secrets.set(Secrets.Name.DEEPSEEK, " sk-abc ")
        assertEquals("sk-abc", Secrets(home).get(Secrets.Name.DEEPSEEK))
        assertFailsWith<IllegalArgumentException> { secrets.set(Secrets.Name.DEEPSEEK, "a\" b") }
        secrets.set(Secrets.Name.DEEPSEEK, "")
        assertEquals(null, Secrets(home).get(Secrets.Name.DEEPSEEK))
        home.write("x", "y")
        if (Os.current != Os.WINDOWS) assertEquals("rw-------", java.nio.file.attribute.PosixFilePermissions.toString(Files.getPosixFilePermissions(home.file("x"))))
    }

    @Test fun panelStaysOnScreen() {
        val area = Rectangle(0, 25, 1440, 875)
        val panel = Dimension(360, 320)
        assertEquals(Point(1072, 33), Tray.placeIn(Point(1430, 10), panel, area))
        assertEquals(Point(520, 572), Tray.placeIn(Point(700, 890), panel, area))
    }
}
