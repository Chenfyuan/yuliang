package app.yuanque.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.yuanque.desktop.host.AppState
import app.yuanque.desktop.host.Config
import app.yuanque.desktop.host.Engine
import app.yuanque.desktop.host.Fix
import app.yuanque.desktop.host.FixKind
import app.yuanque.desktop.host.Home
import app.yuanque.desktop.host.Link
import app.yuanque.desktop.host.Lan
import app.yuanque.desktop.host.LocalAccount
import app.yuanque.desktop.host.Phone
import app.yuanque.desktop.host.Problem
import app.yuanque.desktop.host.Serving
import app.yuanque.desktop.ui.Board
import app.yuanque.desktop.ui.Chassis
import app.yuanque.desktop.ui.Chrome
import app.yuanque.desktop.ui.Desk
import app.yuanque.desktop.ui.Edge
import app.yuanque.desktop.ui.Frame
import app.yuanque.desktop.ui.Joining
import app.yuanque.desktop.ui.Page
import app.yuanque.desktop.ui.Sheet
import app.yuanque.desktop.ui.Themed
import app.yuanque.desktop.ui.TrayPanel
import app.yuanque.desktop.ui.Ui
import app.yuliang.model.Account
import app.yuliang.model.Ledger
import app.yuliang.model.Line
import app.yuliang.model.Provider
import app.yuliang.model.Reading
import app.yuliang.model.SampleData
import app.yuliang.model.Source
import app.yuliang.model.Trouble
import app.yuliang.model.WindowKind
import app.yuliang.words.Wording
import io.ktor.client.HttpClient
import io.ktor.client.engine.java.Java
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** 把每一页画成图片，看界面用：YUANQUE_SHOTS=文件夹 ./gradlew :desktop:test --tests '*ShotsTest'。 */
@EnabledIfEnvironmentVariable(named = "YUANQUE_SHOTS", matches = ".+")
class ShotsTest {
    private val out = File(System.getenv("YUANQUE_SHOTS")).apply { mkdirs() }
    private val only = System.getenv("YUANQUE_SHOT")?.split(',')
    private val now = Instant.parse("2027-01-01T08:38:00Z")
    private val engine = Engine(CoroutineScope(Dispatchers.Default), Home(Files.createTempDirectory("shots")), HttpClient(Java), { _, _ -> })

    init { java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Singapore")) }

    private val desk = object : Desk {
        override val hasTray = false
        override val startup: Boolean = true
        override fun setStartup(on: Boolean) {}
        override fun run(fix: Fix) = false
        override fun copy(text: String) {}
        override fun browse(address: String) {}
        override fun openFolder() {}
        override fun quit() {}
    }
    private val chassis = object : Chassis {
        override val buttons = emptyList<Chrome>() to listOf(Chrome.CLOSE)
        override val flat = false
        override val margin = 24
        override fun press(button: Chrome) {}
        override fun move() {}
        override fun resize(edge: Edge) {}
    }

    private fun draw(name: String, width: Int = 1152, height: Int = 780, content: @Composable (Wording) -> Unit) {
        for (words in listOf(Wording.ZH, Wording.EN)) for (dark in listOf(false, true)) {
            val file = "$name-${words.language.name.lowercase()}-${if (dark) "dark" else "light"}"
            if (only != null && only.none { file.startsWith(it) || file.endsWith(it) && "-" in it }) continue
            val scene = ImageComposeScene(width, height, Density(1f)) {
                val wall = if (dark) listOf(Color(0xFF14283C), Color(0xFF282B4A), Color(0xFF3F2C40)) else listOf(Color(0xFF8FB6DA), Color(0xFFB7BEE2), Color(0xFFE0C6D6))
                Themed(dark, words) { Box(Modifier.fillMaxSize().background(Brush.linearGradient(wall))) { content(words) } }
            }
            try {
                scene.render(0); scene.render(200_000_000)
                File(out, "$file.png").writeBytes(scene.render(2_000_000_000).encodeToData(EncodedImageFormat.PNG)!!.bytes)
            } finally { scene.close() }
        }
    }

    private fun page(name: String, state: AppState, width: Int = 1152, height: Int = 780, at: Instant = now, set: Ui.() -> Unit = {}) = draw(name, width, height) { words ->
        val ui = Ui(engine, desk, CoroutineScope(Dispatchers.Default)).apply(set)
        Frame(ui, state, Board.of(state, at, words), at, chassis)
    }

    private val sample = Ui.sample(now, Config(welcomed = true)).let { s -> s.copy(links = s.config.accounts.associate { a -> a.id to Link(okAt = now, plan = SampleData.plans[a.account]) }, setup = app.yuanque.desktop.host.ClaudeSetup.State.READY) }

    /** 几个账户，还有各种读不到的。 */
    private val busy: AppState by lazy {
        fun of(p: Provider, name: String? = null, region: app.yuliang.parse.Region? = null, dir: String? = null) = LocalAccount("${p.name}-$name", p, name, dir, dir != null, region)
        val accounts = listOf(of(Provider.CLAUDE_CODE), of(Provider.CLAUDE_CODE, "公司", dir = "/x"), of(Provider.CODEX), of(Provider.CODEX, "客户那边的账号", dir = "/y"), of(Provider.GROK), of(Provider.COPILOT), of(Provider.MINIMAX, region = app.yuliang.parse.Region.CHINA), of(Provider.MOONSHOT, region = app.yuliang.parse.Region.GLOBAL), of(Provider.SILICONFLOW), of(Provider.OPENROUTER), of(Provider.DEEPSEEK))
        fun used(a: LocalAccount, w: WindowKind, percent: Double, hours: Int, ago: Int = 1) = Reading(a.provider, w, now - ago.minutes, Source.OFFICIAL_API, usedPercent = percent, resetsAt = now + hours.hours, account = a.name)
        fun money(a: LocalAccount, n: Double, unit: String) = Reading(a.provider, WindowKind.BALANCE, now - 6.minutes, Source.OFFICIAL_API, balance = n, unit = unit)
        val readings = SampleData.history(now).filter { it.provider == Provider.CLAUDE_CODE || it.provider == Provider.CODEX } + listOf(
            used(accounts[1], WindowKind.FIVE_HOUR, 12.0, 3), used(accounts[1], WindowKind.WEEK, 97.0, 50), used(accounts[3], WindowKind.WEEK, 100.0, 30), used(accounts[5], WindowKind.MONTH, 25.0, 500).copy(used = 75.0, limit = 300.0),
            used(accounts[6], WindowKind.FIVE_HOUR, 40.0, 2, 300), used(accounts[6], WindowKind.WEEK, 12.0, 90, 300), money(accounts[7], 1049.58, "USD"), money(accounts[8], -3.5, "CNY"), money(accounts[9], 12.4, "USD"),
        )
        AppState(
            Config(accounts, welcomed = true, server = "https://q.example.com"),
            Ledger(accounts.map { a -> Line(a.account, listOf(a.id), when (a.provider) { Provider.CLAUDE_CODE -> if (a.name == null) "Max" else "Team"; Provider.CODEX -> "Plus"; Provider.COPILOT -> "Pro+"; else -> null }, if (a.provider == Provider.MINIMAX) Trouble.BAD_KEY else null, null, if (a.name == "公司") listOf("书房电脑") else emptyList()) }, readings, SampleData.usage(now) + SampleData.usage(now).filter { it.provider == Provider.CODEX }.map { it.copy(provider = Provider.CLAUDE_CODE, account = "公司", tokens = it.tokens / 2) }, SampleData.ranOut(now)),
            links = accounts.associate { a -> a.id to when (a.provider) {
                Provider.GROK -> Link(Problem.SIGNED_OUT, fix = Fix(FixKind.LOGIN, Provider.GROK, "grok login"))
                Provider.MINIMAX -> Link(Problem.BAD_KEY, fix = Fix(FixKind.KEY, Provider.MINIMAX))
                Provider.DEEPSEEK -> Link(Problem.OFFLINE)
                else -> Link(okAt = now, plan = null)
            } },
            syncedAt = now - 3.minutes,
        )
    }

    private val switched = sample.copy(
        links = sample.links + ("sample-CLAUDE_CODE" to Link(Problem.SWITCHED)),
        ledger = sample.ledger.let { Ledger(it.lines.map { l -> if (l.account.provider == Provider.CLAUDE_CODE) l.copy(trouble = Trouble.OTHER_PROVIDER) else l }, it.readings.map { r -> if (r.provider == Provider.CLAUDE_CODE) r.copy(observedAt = r.observedAt - 26.minutes) else r }, it.usage, it.ranOut) },
    )

    private val first = AppState(
        Config(Config.FOUND_BY_ITSELF.map { LocalAccount(it.name, it) }),
        Ledger(listOf(Line(Account(Provider.CODEX), listOf("CODEX"), "Plus", null, null)), SampleData.history(now).filter { it.provider == Provider.CODEX }, emptyList(), emptyList()),
        links = mapOf("CODEX" to Link(okAt = now), "CLAUDE_CODE" to Link(Problem.SIGNED_OUT, fix = Fix(FixKind.LOGIN, Provider.CLAUDE_CODE, "claude auth login")), "GROK" to Link(Problem.MISSING), "COPILOT" to Link(Problem.MISSING), "KIRO" to Link(Problem.MISSING)),
    )

    /** 配对码是真的去要的，网卡用假的。 */
    @Test fun phones() {
        Lan.found = { listOf(Lan.Card("wlan0", listOf("192.168.1.5"), true, 0)) }
        kotlinx.coroutines.runBlocking { engine.servePhones(true) }
        try {
            val on = sample.copy(config = sample.config.copy(phones = true))
            val some = Serving(8787, listOf(Phone("a", "我的手机", "android", "", now - 2.minutes), Phone("b", "iPhone", "ios", "", now - 30.hours)))
            page("08-phones", on.copy(serving = some), height = 960) { sheet = Sheet.Phones }
            page("08-phones-none", on.copy(serving = Serving(8787))) { sheet = Sheet.Phones }
            page("08-phones-narrow", on.copy(serving = Serving(8787)), 420, 900) { sheet = Sheet.Phones }
            page("08-phones-off", sample) { sheet = Sheet.Phones }
            page("08-phones-remove", on) { sheet = Sheet.Unpair(some.phones[0]) }
        } finally { engine.close(); Lan.found = { emptyList() } }
    }

    @Test fun everyPage() {
        page("01-overview", sample)
        page("02-detail", sample) { go(Page.Of(Account(Provider.CLAUDE_CODE))) }
        page("03-usage", sample) { go(Page.Usage) }
        page("04-add", sample, height = 1000) { go(Page.Add) }
        page("05-prefs", sample) { sheet = Sheet.Preferences }
        page("06-first", first)
        page("07-switched", switched)
        page("11-busy", busy, height = 1300)
        page("12-busy-usage", busy, height = 900) { go(Page.Usage) }
        page("13-busy-detail", busy) { go(Page.Of(Account(Provider.CLAUDE_CODE, "公司"))) }
        page("14-busy-add", busy, height = 1200) { go(Page.Add); joining = Joining.Waiting(LocalAccount("x", Provider.CLAUDE_CODE, "公司")) }
        page("15-narrow", sample, 428, 900, now + 32.minutes)
        page("16-narrow-usage", sample, 468, 1100) { go(Page.Usage) }
        page("17-key", busy) { sheet = Sheet.Key(Provider.MINIMAX) }
        page("18-login", busy) { sheet = Sheet.Repair(Fix(FixKind.LOGIN, Provider.CLAUDE_CODE, "CLAUDE_CONFIG_DIR=/home/me/.yuanque/claude/abcdefghij /home/me/.local/bin/claude auth login"), LocalAccount("x", Provider.CLAUDE_CODE, "公司")) }
        page("19-server", busy) { sheet = Sheet.Server }
        page("20-join", busy) { sheet = Sheet.Join(Provider.CLAUDE_CODE) }
        page("21-remove", busy) { sheet = Sheet.Remove(busy.config.accounts[1]) }
        page("22-sample", sample) { showSample(true) }
        draw("08-panel", 440, 560) { words -> Box(Modifier.padding(40.dp)) { TrayPanel(Ui(engine, desk, CoroutineScope(Dispatchers.Default)), Board.of(sample, now, words), onOpen = {}, onPrefs = {}) } }
        draw("23-panel-busy", 440, 760) { words -> Box(Modifier.padding(40.dp)) { TrayPanel(Ui(engine, desk, CoroutineScope(Dispatchers.Default)), Board.of(busy, now, words), onOpen = {}, onPrefs = {}) } }
    }
}
