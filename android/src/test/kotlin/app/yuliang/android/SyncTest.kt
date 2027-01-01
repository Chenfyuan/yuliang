package app.yuliang.android

import app.yuliang.forecast.AdviceKind
import app.yuliang.model.Provider
import app.yuliang.model.Reading
import app.yuliang.model.SampleData
import app.yuliang.model.Source
import app.yuliang.model.WindowKind
import app.yuliang.server.Store
import app.yuliang.server.yuliang
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.nio.file.Files
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes

/** 手机端的取数代码对着真正的后端跑一遍。 */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [35])
class SyncTest {
    private val plain = object : Vault {
        override fun seal(text: String) = text.reversed()
        override fun open(sealed: String?) = sealed?.reversed()
    }

    @Test fun connectSyncAlertAndSurviveRestart() = runBlocking {
        val store = Store(Files.createTempDirectory("s").resolve("t.db").toString())
        val engine = embeddedServer(CIO, port = 0, host = "127.0.0.1") { yuliang(store) }.start()
        val port = engine.engine.resolvedConnectors().first().port
        val address = "http://127.0.0.1:$port/"
        try {
            val now = Clock.System.now()
            store.add(SampleData.history(now).map { it.copy(source = Source.CODEX_APP_SERVER) })
            val token = store.addDevice("phone")
            val context = RuntimeEnvironment.getApplication()
            val phone = Repository(context, plain)

            assertTrue(phone.sync().isEmpty())
            assertEquals("令牌不对，或者已经被吊销", phone.connect(address, "wrong"))
            assertEquals("公网地址要用 https，不然令牌会明文传输", phone.connect("http://example.com", token))
            assertNull(phone.connect(address, token))
            assertEquals(AdviceKind.SWITCH_SOON, phone.overview(Clock.System.now()).advice.kind)

            store.add(listOf(Reading(Provider.CLAUDE_CODE, WindowKind.FIVE_HOUR, Clock.System.now(), Source.CLAUDE_STATUS_LINE, usedPercent = 96.0, resetsAt = now + 86.minutes)))
            assertEquals(listOf(95), phone.sync().map { it.level })
            assertTrue("同一档不重复提醒", phone.sync().isEmpty())

            engine.stop(0, 0)
            val restarted = Repository(context, plain)
            assertEquals(96.0, restarted.overview(Clock.System.now()).tools.first().windows.first().leftPercent!!.let { 100 - it }, 0.01)
            restarted.sync()
            assertEquals("连不上后端", restarted.state.value.problem)
        } finally {
            engine.stop(0, 0)
        }
    }
}
