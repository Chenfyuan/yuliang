package app.yuanque.desktop

import app.yuanque.desktop.host.APP_VERSION
import app.yuanque.desktop.host.ClaudeCli
import app.yuanque.desktop.host.ClaudeCollector
import app.yuanque.desktop.host.ClaudeSetup
import app.yuanque.desktop.host.CodexCollector
import app.yuanque.desktop.host.Commands
import app.yuanque.desktop.host.Config
import app.yuanque.desktop.host.CopilotCollector
import app.yuanque.desktop.host.Engine
import app.yuanque.desktop.host.FixKind
import app.yuanque.desktop.host.GrokCollector
import app.yuanque.desktop.host.Home
import app.yuanque.desktop.host.KiroCollector
import app.yuanque.desktop.host.LISTED
import app.yuanque.desktop.host.LocalAccount
import app.yuanque.desktop.host.Shade
import app.yuanque.desktop.host.OfflineKind
import app.yuanque.desktop.host.Problem
import app.yuanque.desktop.host.Secrets
import app.yuanque.desktop.host.Terminal
import app.yuanque.desktop.host.Tongue
import app.yuanque.desktop.host.UsageLog
import app.yuanque.desktop.host.keyed
import app.yuliang.model.Account
import app.yuliang.model.Provider
import app.yuliang.model.Trouble
import app.yuliang.model.WindowKind
import app.yuliang.net.yuliangHttp
import app.yuliang.words.Wording
import com.sun.net.httpserver.HttpServer
import io.ktor.client.HttpClient
import io.ktor.client.engine.java.Java
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class HostTest {
    private val root: Path = Files.createTempDirectory("yuanque test 空格")
    private val home by lazy { Home(root.resolve(".yuanque")) }
    private val claudeDir: Path = Files.createDirectories(root.resolve(".claude"))
    private val codexDir: File = root.resolve(".codex").toFile()
    private val settings = claudeDir.resolve("settings.json")
    private val bin: File = root.resolve("bin").toFile().apply { mkdirs() }
    private val scope = CoroutineScope(SupervisorJob())

    init { Commands.front = listOf(bin.path) }

    @AfterTest fun stop() { scope.cancel(); Commands.front = emptyList(); root.toFile().deleteRecursively() }

    private fun program(name: String, script: String) = File(bin, name).apply { writeText("#!/bin/sh\n$script\n"); setExecutable(true) }
    private fun engine(notes: MutableList<String> = mutableListOf()) =
        Engine(scope, home, yuliangHttp(HttpClient(Java)), { a, _ -> notes += "${a.owner.provider} ${a.level}" }, UsageLog(claudeDir.toFile(), codexDir), CodexCollector(codexDir), ClaudeSetup(home, claudeDir))

    private fun until(what: String, check: () -> Boolean) = runBlocking { withTimeout(20.seconds) { while (!check()) delay(50) } }.let { assertTrue(check(), what) }

    /** 假的官方程序：登录状态看目录里有没有 login 文件，用别家供应商时只有跳过用户设置才问得到。 */
    private fun fakeClaude(used: Int = 40) = program("claude", """
        dir="${'$'}{CLAUDE_CONFIG_DIR:-$claudeDir}"
        echo "${'$'}* key=${'$'}ANTHROPIC_API_KEY" >> "$root/asked"
        case "${'$'}1 ${'$'}2" in
          "auth status") if [ -e "${'$'}dir/login" ]; then echo '{"loggedIn":true,"authMethod":"claude.ai","subscriptionType":"max","email":"不该读"}'; else echo '{"loggedIn":false,"authMethod":"none"}'; fi ;;
          "auth logout") rm -f "${'$'}dir/login" ;;
          *) [ -e "${'$'}dir/login" ] && echo '{"type":"result","usage_report":{"rate_limits":{"limits":[{"kind":"session","percent":$used,"resets_at":"2099-01-01T00:00:00Z"},{"kind":"weekly_all","percent":7,"resets_at":"2099-01-05T00:00:00Z"}]}}}' ;;
        esac""".trimIndent())

    @Test fun asksLessOftenWhenItKeepsFailing() {
        assertEquals(listOf(5, 5, 10, 20, 30, 30).map { it.minutes }, (0..5).map { Engine.slower(5.minutes, it) })
        assertEquals(1.hours, Engine.slower(1.hours, 9))
    }

    // ---- 存盘和升级 ----

    @Test fun versionComesFromTheOneFile() = assertEquals(File("../VERSION").readText().trim(), APP_VERSION)

    @Test fun oldFolderIsKept() {
        val user = Files.createDirectories(root.resolve("user"))
        assertEquals(user.resolve(".yuanque"), Home.choose(user))
        Files.createDirectories(user.resolve(".yuliang"))
        assertEquals(user.resolve(".yuanque"), Home.choose(user))
        Files.writeString(user.resolve(".yuliang/history.jsonl"), "")
        assertEquals(user.resolve(".yuliang"), Home.choose(user))
        Files.createDirectories(user.resolve(".yuanque"))
        assertEquals(user.resolve(".yuanque"), Home.choose(user))
    }

    /** 用“余量”1.0 真正写出来的文件。 */
    @Test fun upgradesFromYuliang() {
        home.write("config.json", """{"codex": true, "kiro": false, "server": "https://q.example.com", "alerts": false, "look": "DARK"}""")
        val now = Clock.System.now()
        home.write("history.jsonl", """{"provider":"CLAUDE_CODE","window":"FIVE_HOUR","observedAt":"${now - 9.minutes}","source":"CLAUDE_STATUS_LINE","usedPercent":41.5,"resetsAt":"${now + 2.hours}"}
            |{"provider":"KIRO","window":"MONTH","observedAt":"${now - 9.minutes}","source":"KIRO_CLI","used":590.0,"limit":1000.0,"unit":"credits"}
            |坏的一行
            |{"provider":"DEEPSEEK","window":"BALANCE","observedAt":"${now - 9.minutes}","source":"OFFICIAL_API","balance":12.0,"unit":"CNY"}
            |""".trimMargin())
        home.write("deepseek-key.secret", "sk-old")
        val engine = engine()
        val config = engine.state.value.config
        assertEquals(listOf(Shade.DARK, false, "https://q.example.com", true, Tongue.ZH), listOf(config.look, config.alerts, config.server, config.welcomed, config.language))
        assertEquals(listOf(Provider.CLAUDE_CODE, Provider.CODEX, Provider.GROK, Provider.COPILOT, Provider.DEEPSEEK), config.accounts.map { it.provider })
        assertEquals(listOf(41.5, null), engine.state.value.ledger.readings.map { it.usedPercent })
        assertEquals("sk-old", engine.secrets.key(config.of(Provider.DEEPSEEK).single()))
        // 再打开一次，编号和历史都还是那些
        val again = engine()
        assertEquals(config, again.state.value.config)
        assertEquals(engine.state.value.ledger.readings, again.state.value.ledger.readings)
    }

    /** 手机先有的那些服务，电脑版一处也不能冒出来：不自动加、不列出来，问也不会去问。 */
    @Test fun phoneOnlyServicesStayOut() {
        val before = listOf("CLAUDE_CODE", "CODEX", "GROK", "COPILOT", "KIRO", "MINIMAX", "MOONSHOT", "SILICONFLOW", "OPENROUTER", "DEEPSEEK")
        assertEquals(before, LISTED.map { it.name })
        assertEquals(before.take(5), Config.FOUND_BY_ITSELF.map { it.name })
        assertEquals(before.drop(5), LISTED.filter { it.keyed }.map { it.name })
        assertEquals(before.take(5), engine().state.value.config.accounts.map { it.provider.name })
    }

    @Test fun removedToolsDoNotComeBack() = runBlocking {
        val engine = engine()
        assertEquals(Config.FOUND_BY_ITSELF, engine.state.value.config.accounts.map { it.provider })
        engine.remove(engine.state.value.config.of(Provider.KIRO).single().id)
        assertEquals(Config.FOUND_BY_ITSELF - Provider.KIRO, engine().state.value.config.accounts.map { it.provider })
        engine.track(Provider.KIRO)
        assertEquals(1, engine().state.value.config.of(Provider.KIRO).size)
    }

    @Test fun secretsFallBackToPrivateFile() {
        val (secrets, account) = Secrets(home) to LocalAccount("abcdefghij", Provider.DEEPSEEK)
        home.write("deepseek-key.secret", "sk-old")
        assertEquals("sk-old", secrets.key(account))
        secrets.setKey(account, " sk-abc ")
        assertEquals("sk-abc", Secrets(home).key(account))
        assertFalse(Files.exists(home.file("deepseek-key.secret")))
        assertFailsWith<IllegalArgumentException> { secrets.setKey(account, "a\" b") }
        secrets.setKey(account, "")
        assertNull(Secrets(home).key(account))
        home.write("x", "y")
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(home.file("x"))))
    }

    // ---- 状态栏接入 ----

    private val setup by lazy { ClaudeSetup(home, claudeDir) }
    private val input = """{"session_id":"s","cwd":"/a b","rate_limits":{"five_hour":{"used_percentage":78.4,"resets_at":1799999999},"seven_day":{"used_percentage":39,"resets_at":1800000000}}}"""

    private fun statusLine(text: String = input): String {
        val command = Regex("\"command\": \"(.*)\"").findAll(Files.readString(settings)).last().groupValues[1].replace("\\\"", "\"")
        return Commands.exec(listOf("sh", "-c", command), 10, input = text)!!.out
    }

    @Test fun connectsWithoutExistingStatusLine() {
        Files.writeString(settings, """{"model":"opus","permissions":{"allow":["Bash(ls:*)"]}}""")
        assertEquals(ClaudeSetup.State.READY, setup.state())
        setup.connect(Wording.ZH)
        assertEquals(ClaudeSetup.State.CONNECTED to ClaudeSetup.Heard.NEVER, setup.state() to setup.heard)
        statusLine("{}")
        assertEquals(ClaudeSetup.Heard.NO_LIMITS, setup.heard)
        assertEquals("5 小时剩 22%  每周剩 61%", statusLine().trim())
        assertEquals(ClaudeSetup.Heard.WORKING, setup.heard)
        assertEquals(mapOf(WindowKind.FIVE_HOUR to 78.4, WindowKind.WEEK to 39.0), ClaudeCollector(home).poll().associate { it.window to it.usedPercent })
        setup.renew(Wording.EN)
        assertEquals("5-hour 22% left  Weekly 61% left", statusLine().trim())
        setup.disconnect()
        assertEquals("{\"model\":\"opus\",\"permissions\":{\"allow\":[\"Bash(ls:*)\"]}}", Files.readString(settings).replace(Regex("\\s"), ""))
    }

    @Test fun keepsTheUsersOwnStatusLine() {
        val own = """{"statusLine":{"type":"command","command":"read x; echo \"mine: ${'$'}{#x}\" && echo 'second'","padding":0,"refreshInterval":5},"z":1}"""
        Files.writeString(settings, own)
        setup.connect(Wording.ZH)
        setup.connect(Wording.ZH)
        assertTrue("\"refreshInterval\": 5" in Files.readString(settings))
        assertEquals("mine: ${input.length}\nsecond\n", statusLine())
        setup.disconnect()
        assertEquals(own.filterNot { it == ' ' }, Files.readString(settings).filterNot { it.isWhitespace() })
        assertFalse(Files.exists(home.file("claude-statusline.sh")))
    }

    @Test fun neverTouchesBrokenSettings() {
        Files.writeString(settings, "{ // 注释\n \"a\": 1 }")
        assertEquals(ClaudeSetup.State.BROKEN, setup.state())
        assertFailsWith<ClaudeSetup.Broken> { setup.connect(Wording.ZH) }
        assertEquals("{ // 注释\n \"a\": 1 }", Files.readString(settings))
    }

    @Test fun writesThroughSymlink() {
        val real = root.resolve("dotfiles.json")
        Files.writeString(real, "{}")
        Files.createSymbolicLink(settings, real)
        setup.connect(Wording.ZH)
        assertTrue(Files.isSymbolicLink(settings) && "claude-statusline" in Files.readString(real))
    }

    @Test fun noticesAnotherProvider() {
        assertFalse(setup.usesAnotherProvider())
        Files.writeString(settings, """{"env":{"ANTHROPIC_BASE_URL":""}}""")
        assertFalse(setup.usesAnotherProvider())
        Files.writeString(settings, """{"env":{"ANTHROPIC_BASE_URL":"https://x"}}""")
        assertTrue(setup.usesAnotherProvider())
    }

    // ---- 各家的官方程序 ----

    private val own = LocalAccount("own", Provider.CLAUDE_CODE)

    @Test fun claudeWalksThroughEveryState() {
        val cli = ClaudeCli(home)
        fakeClaude()
        cli.ask(own).let { assertEquals(Problem.SIGNED_OUT to FixKind.LOGIN, it.problem to it.fix?.kind) }
        assertTrue(cli.ask(own.copy(dir = "/tmp/a b")).fix!!.command.startsWith("CLAUDE_CONFIG_DIR='/tmp/a b' "))
        Files.writeString(claudeDir.resolve("login"), "")
        val good = cli.ask(own)
        assertEquals(Triple(null, "Max", listOf(40.0, 7.0)), Triple(good.problem, good.plan, good.readings.map { it.usedPercent }))
        program("claude", """[ "${'$'}1" = auth ] && echo '{"loggedIn":true,"authMethod":"api_key"}' || echo '{"claude_code_version":"2.1.300"}'""")
        cli.ask(own).let { assertEquals(Problem.SWITCHED to Trouble.OTHER_PROVIDER, it.problem to it.problem?.trouble) }
        program("claude", """[ "${'$'}1" = auth ] && echo '{"loggedIn":true,"authMethod":"claude.ai","subscriptionType":null}' || echo '{"claude_code_version":"2.1.300"}'""")
        assertEquals(Problem.NO_PLAN, cli.ask(own).problem)
        program("claude", """echo '{"claude_code_version":"2.1.9"}'""")
        cli.ask(own).let { assertEquals(Problem.TOO_OLD to FixKind.UPDATE, it.problem to it.fix?.kind) }
    }

    @Test fun codexAppServer() {
        val account = LocalAccount("c", Provider.CODEX)
        val collector = CodexCollector(codexDir)
        fun fake(answer: String) = program("codex", """[ "${'$'}1" = login ] && exit 1
            read a; case "${'$'}a" in *'"version":"$APP_VERSION"'*) ;; *) exit 3;; esac
            echo noise >&2; echo '{"method":"hello"}'; echo '{"id":1,"result":{}}'; read b; read c; echo '$answer'; sleep 60""".trimIndent())
        fake("""{"id":2,"result":{"rateLimits":{"planType":"plus","primary":{"usedPercent":12,"windowDurationMins":300,"resetsAt":1900000000}}}}""")
        collector.ask(account).let { assertEquals(Triple(null, "Plus", 12.0), Triple(it.problem, it.plan, it.readings.single().usedPercent)) }
        fake("""{"id":2,"error":{"message":"codex account authentication required to read rate limits"}}""")
        collector.ask(account.copy(dir = "/x")).let { assertEquals(Problem.SIGNED_OUT, it.problem); assertTrue(it.fix!!.command.startsWith("CODEX_HOME=/x ") && it.fix!!.command.endsWith("/codex' login"), it.fix!!.command) }
        assertFalse(collector.signedIn(File(bin, "codex"), account))
        program("codex", "exit 1")
        assertEquals(Problem.SILENT, collector.ask(account).problem)
    }

    @Test fun codexTakesNewestRecordAcrossSessions() {
        fun log(day: String, name: String, vararg lines: String) = File(codexDir, "sessions/2026/12/$day").apply { mkdirs() }.resolve(name).writeText(lines.joinToString("\n", postfix = "\n"))
        fun record(at: String, used: Double) =
            """{"timestamp":"$at","type":"event_msg","payload":{"type":"token_count","rate_limits":{"limit_id":"codex","primary":{"used_percent":$used,"window_minutes":300,"resets_at":1799999999},"secondary":null}}}"""
        log("30", "rollout-a.jsonl", record("2026-12-30T10:00:00Z", 10.0))
        log("31", "rollout-b.jsonl", record("2026-12-31T10:00:00Z", 20.0), record("2026-12-31T11:00:00Z", 30.0), """{"type":"other"}""")
        log("31", "rollout-c.jsonl", """{"type":"no limits here"}""")
        val (collector, account) = CodexCollector(codexDir) to LocalAccount("c", Provider.CODEX)
        assertEquals(30.0, collector.pollLogs(account).single().usedPercent)
        assertTrue(collector.pollLogs(account).isEmpty(), "没有新内容就不重复读")
        assertEquals(Problem.LOGS_ONLY, collector.ask(account).problem)
        assertEquals(Problem.MISSING, collector.ask(account.copy(dir = "$root/none")).problem)
    }

    @Test fun grokCopilotKiro() {
        assertEquals(List(3) { Problem.MISSING }, listOf(GrokCollector().ask(), CopilotCollector().ask(), KiroCollector().ask()).map { it.problem })
        // 旧版会把 usage 当提问，绝不能跑
        program("grok", """echo "${'$'}*" >> "$root/grok"; echo "grok 1.4.0"""")
        assertEquals(Problem.TOO_OLD, GrokCollector().ask().problem)
        assertEquals("--version", root.resolve("grok").toFile().readText().trim())
        program("grok", """[ "${'$'}1" = --version ] && echo "grok 2.1.0" || echo '{"status":"ok","plan":"Pro","period":"weekly","usedPercent":42.5,"resetsAt":"2099-06-08T00:00:00Z","partialFailure":null}'""")
        GrokCollector().ask().let { assertEquals("Pro" to 42.5, it.plan to it.readings.single().usedPercent) }
        program("grok", """[ "${'$'}1" = --version ] && echo "grok 2.1.0" || { echo "Not logged in" >&2; exit 1; }""")
        assertEquals(Problem.SIGNED_OUT, GrokCollector().ask().problem)

        fun copilot(body: String) = program("copilot", """dd bs=1 count=20 of=/dev/null 2>/dev/null; printf 'Content-Length: 30\r\n\r\n{"jsonrpc":"2.0","method":"x"}'; printf 'Content-Length: ${body.toByteArray().size}\r\n\r\n%s' '$body'; sleep 60""")
        copilot("""{"jsonrpc":"2.0","id":1,"result":{"quotaSnapshots":{"premium_interactions":{"entitlementRequests":300,"usedRequests":75,"remainingPercentage":75,"备注":"汉字也占字节"}}}}""")
        assertEquals(25.0, CopilotCollector().ask().readings.single().usedPercent)
        copilot("""{"jsonrpc":"2.0","id":1,"error":{"code":1,"message":"Not authenticated"}}""")
        assertEquals(Problem.SIGNED_OUT, CopilotCollector().ask().problem)

        program("kiro-cli", """[ "${'$'}1" = whoami ] && exit 1; echo "error: not logged in"; exit 1""")
        assertEquals(Problem.SIGNED_OUT, KiroCollector().ask().problem)
        program("kiro-cli", """echo "something new"""")
        assertEquals(Problem.UNREADABLE, KiroCollector().ask().problem)
    }

    // ---- 用量 ----

    @Test fun countsTokensFromLogs() {
        val now = Instant.parse("2027-01-15T06:20:00Z")
        val log = claudeDir.resolve("projects/a/s.jsonl").toFile().apply { parentFile.mkdirs() }
        fun line(id: String, out: Int, model: String = "claude-opus") = """{"type":"assistant","timestamp":"2027-01-15T05:10:00.000Z","message":{"id":"$id","model":"$model","content":"对话","usage":{"input_tokens":10,"cache_creation_input_tokens":5,"cache_read_input_tokens":90000,"output_tokens":$out}}}"""
        log.writeText(line("m1", 1) + "\n" + line("m1", 100) + "\n" + line("x", 999, "glm-5") + "\n" + """{"type":"user","output_tokens":1}""" + "\n" + line("m2", 7).take(60))
        File(log.parentFile, "copy.jsonl").writeText(line("m1", 100) + "\n")
        val usage = UsageLog(claudeDir.toFile(), codexDir)
        val hour = Instant.parse("2027-01-15T05:00:00Z")
        assertEquals(mapOf(hour to 115L), usage.read(own, now))
        log.appendText(line("m2", 7).drop(60) + "\n")
        assertEquals(mapOf(hour to 137L), usage.read(own, now))
        fun total(input: Int, cached: Int, out: Int, minute: Int) = """{"timestamp":"2027-01-15T04:0$minute:00Z","payload":{"type":"token_count","info":{"total_token_usage":{"input_tokens":$input,"cached_input_tokens":$cached,"output_tokens":$out}}}}"""
        File(codexDir, "sessions/2027/01/15/r.jsonl").apply { parentFile.mkdirs() }.writeText(listOf(total(100, 60, 10, 1), total(100, 60, 10, 2), total(300, 200, 20, 3), total(30, 0, 5, 4)).joinToString("\n", postfix = "\n"))
        assertEquals(mapOf(Instant.parse("2027-01-15T04:00:00Z") to (50L + 70 + 35)), usage.read(LocalAccount("c", Provider.CODEX), now))
        assertTrue(usage.read(own.copy(id = "new", dir = "$root/nothing"), now).isEmpty())
    }

    // ---- 整个引擎 ----

    @Test fun secondAccountLivesInItsOwnFolder() = runBlocking {
        fakeClaude()
        Files.writeString(claudeDir.resolve("login"), "")
        val engine = engine().also { it.start() }
        until("第一个账户读到了") { engine.state.value.ledger.readings.isNotEmpty() }
        // 没登录成的不留空账户
        val (never, _) = engine.prepare(Provider.CLAUDE_CODE, "白试")!!
        engine.abandon(never)
        assertFalse(File(never.dir!!).exists())
        val (account, fix) = engine.prepare(Provider.CLAUDE_CODE, " 公司 ")!!
        assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(Path.of(account.dir!!))))
        assertTrue(account.dir!! in fix.command)
        File(account.dir!!, "login").writeText("")
        assertTrue(engine.awaitLogin(account))
        val work = Account(Provider.CLAUDE_CODE, "公司")
        until("第二个账户也读到了") { engine.state.value.ledger.readings.any { it.owner == work } }
        assertEquals(listOf(Account(Provider.CLAUDE_CODE), work), engine.state.value.everything(Clock.System.now()).tools.map { it.owner })
        assertEquals("Max", engine.state.value.ledger.line(work)?.plan)
        engine.configure { it.mute(work, true) }
        engine.rename(account.id, "单位")
        val renamed = Account(Provider.CLAUDE_CODE, "单位")
        assertEquals(listOf(renamed), engine.state.value.config.muted)
        assertTrue(engine.state.value.ledger.readings.any { it.owner == renamed })
        engine.remove(account.id)
        assertFalse(File(account.dir!!).exists())
        assertTrue("auth logout" in root.resolve("asked").toFile().readText())
        assertEquals(listOf(Account(Provider.CLAUDE_CODE)), engine.state.value.ledger.readings.map { it.owner }.distinct())
        assertTrue(Files.exists(claudeDir.resolve("login")), "平时用的那个不受影响")
    }

    @Test fun adoptedFolderIsNeverDeleted() = runBlocking {
        fakeClaude()
        val dir = root.resolve(".claude-work").toFile().apply { mkdirs() }.also { File(it, "login").writeText("") }
        val engine = engine()
        engine.adopt(Provider.CLAUDE_CODE, "公司", dir.path)
        engine.remove(engine.state.value.config.accounts.last().id)
        assertTrue(File(dir, "login").exists())
    }

    @Test fun alertsOncePerAccount() {
        fakeClaude(used = 97)
        Files.writeString(claudeDir.resolve("login"), "")
        val notes = CopyOnWriteArrayList<String>()
        engine(notes).also { it.start() }
        until("提醒了") { notes.isNotEmpty() }
        assertEquals(listOf("CLAUDE_CODE 95"), notes)
    }

    /** 填地址和配对码，换到令牌，推自己的，拿别的电脑的。 */
    @Test fun pairsAndSyncs() = runBlocking {
        fakeClaude()
        Files.writeString(claudeDir.resolve("login"), "")
        val pushed = CopyOnWriteArrayList<String>()
        val now = Clock.System.now()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { x ->
                val body = String(x.requestBody.readAllBytes())
                val answer = when {
                    x.requestURI.path == "/v2/pair/claim" -> when {
                        "ABCDEFGH23" in body && "\"os\":\"linux\"" in body -> """{"token":"t","for":"computer"}""" to 200
                        "PHNEPHNE22" in body -> """{"token":"p","for":"phone"}""" to 200
                        else -> """{"error":"gone"}""" to 410
                    }
                    x.requestHeaders.getFirst("Authorization") != "Bearer t" -> null to 401
                    x.requestMethod == "POST" -> { pushed += body; """{"accepted":1}""" to 200 }
                    else -> """{"name":"s","os":"server","cursor":"1","accounts":[{"id":"zzzzzzzzzz","provider":"CODEX","from":"书房"}],"readings":[{"account":"zzzzzzzzzz","window":"WEEK","observedAt":"${now - 3.minutes}","source":"CODEX_APP_SERVER","usedPercent":36,"resetsAt":"${now + 40.hours}"}]}""" to 200
                }
                val bytes = answer.first.orEmpty().toByteArray()
                x.responseHeaders.add("Content-Type", "application/json")
                x.sendResponseHeaders(answer.second, if (bytes.isEmpty()) -1 else bytes.size.toLong())
                x.responseBody.use { it.write(bytes) }
            }
            start()
        }
        try {
            val engine = engine().also { it.start() }
            val address = "http://127.0.0.1:${server.address.port}"
            suspend fun why(code: String) = engine.saveServer(address, code).second?.kind
            assertEquals(listOf(OfflineKind.NO_CODE, OfflineKind.OLD_CODE, OfflineKind.OLD_CODE, OfflineKind.PHONE_CODE), listOf(why(""), why("wrong"), why("ABCDEFGH24"), why("PHNEPHNE22")))
            assertNotNull(engine.saveServer("http://8.8.8.8", "ABCDEFGH23").first)
            assertEquals("", engine.state.value.config.server)
            assertEquals(null to null, engine.saveServer("$address/", " abcde-fgh23 "))
            until("拿到了别的电脑的") { engine.state.value.ledger.readings.any { it.provider == Provider.CODEX } }
            assertEquals(listOf("书房"), engine.state.value.ledger.line(Account(Provider.CODEX))?.computers)
            engine.refresh()
            until("推上去了") { pushed.any { "FIVE_HOUR" in it } }
            assertNull(engine.state.value.offline)
            val text = pushed.first { "FIVE_HOUR" in it }
            assertTrue("\"os\":\"linux\"" in text && "\"plan\":\"Max\"" in text && "KIRO" !in text && "不该读" !in text, text)
            // 配过对的，地址没换就不用再填码
            assertNull(why(""))
            // 重启以后还记得别的电脑的，断开就都清掉
            assertTrue(engine().state.value.ledger.readings.any { it.provider == Provider.CODEX })
            engine.saveServer("", "")
            assertTrue(engine.state.value.ledger.readings.none { it.provider == Provider.CODEX })
        } finally { server.stop(0) }
    }

    /** 打开才听，配了自己的后端就不听，断开后端又接着听，关掉马上停。 */
    @Test fun listensOnlyWhenPhonesNeedIt() = runBlocking {
        home.write("phones.json", """{"port":0}""")
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { x ->
                val text = when (x.requestURI.path) { "/v2/pair/claim" -> """{"token":"t","for":"computer"}"""; "/v2/pair" -> """{"code":"SERVER2345","expiresAt":"2099-01-01T00:00:00Z"}"""; "/v2/push" -> """{"accepted":0}"""; else -> """{"name":"s","os":"server","cursor":"1"}""" }
                x.responseHeaders.add("Content-Type", "application/json"); x.sendResponseHeaders(200, text.length.toLong()); x.responseBody.use { it.write(text.toByteArray()) }
            }
            start()
        }
        val engine = engine().also { it.start() }
        try {
            fun port() = engine.state.value.serving.port
            assertNull(port())
            assertTrue(engine.servePhones(true))
            until("开始听") { port() != null }
            assertTrue(engine.state.value.config.phones)
            val address = "http://127.0.0.1:${server.address.port}"
            assertEquals(null to null, engine.saveServer(address, "ABCDEFGH23"))
            until("后端接手") { port() == null }
            assertEquals("SERVER2345" to listOf(address), engine.invite().first!!.let { it.code.code to it.at })
            engine.saveServer("", "")
            until("又开始听") { port() != null }
            engine.servePhones(false)
            until("停了") { port() == null }
        } finally { engine.close(); server.stop(0) }
    }

    @Test fun terminalScriptSurvivesQuotes() {
        val script = Terminal.script("echo 'a b' && false", "好了 it's done", "没成")
        val out = Commands.exec(listOf("sh", "-c", script), 10, input = "\n")!!.out
        assertTrue("$ echo 'a b' && false" in out && "\na b\n" in out && out.trimEnd().endsWith("没成"), out)
        assertTrue("it's done" in Commands.exec(listOf("sh", "-c", Terminal.script("true", "好了 it's done", "没成")), 10, input = "\n")!!.out)
    }
}
