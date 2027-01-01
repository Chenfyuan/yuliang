package app.yuliang.server

import app.yuliang.forecast.AdviceKind
import app.yuliang.forecast.Overview
import app.yuliang.model.Provider
import app.yuliang.model.Reading
import app.yuliang.model.SampleData
import app.yuliang.model.Source
import app.yuliang.model.WindowKind
import app.yuliang.net.ApiException
import app.yuliang.net.YuliangApi
import app.yuliang.net.yuliangHttp
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class ServerTest {
    private val path = Files.createTempDirectory("yuliang").resolve("t.db").toString()
    private val now = Instant.fromEpochMilliseconds(Clock.System.now().toEpochMilliseconds())
    private val sample = SampleData.history(now).map { it.copy(source = Source.CODEX_APP_SERVER) }

    @Test fun pushedReadingsComeBackTheSame() = testApplication {
        val store = Store(path)
        application { yuliang(store) }
        val token = store.addDevice("mac")
        val api = YuliangApi(yuliangHttp(client), "", token)
        assertEquals(sample.size, api.push(sample))
        assertEquals(0, api.push(sample), "重复推送不重复入库")
        assertEquals(sample.toSet(), api.readings().toSet())
        assertEquals(1, api.readings(now - 2.minutes).count { it.provider == Provider.CLAUDE_CODE && it.window == WindowKind.FIVE_HOUR })
        assertEquals(AdviceKind.SWITCH_SOON, Overview.from(api.readings(), now).advice.kind)
    }

    @Test fun survivesRestart() {
        Store(path).use { it.add(sample); it.addDevice("mac") }
        Store(path).use {
            assertEquals(sample.toSet(), it.readings(null).toSet())
            assertEquals(listOf("mac"), it.devices())
        }
    }

    @Test fun rejectsStrangersAndRevokedDevices() = testApplication {
        val store = Store(path)
        application { yuliang(store) }
        assertEquals(HttpStatusCode.Unauthorized, client.get("/v1/readings").status)
        val token = store.addDevice("phone")
        assertEquals(HttpStatusCode.OK, client.get("/v1/readings") { bearerAuth(token) }.status)
        assertTrue(store.removeDevice("phone"))
        val error = assertFailsWith<ApiException> { YuliangApi(yuliangHttp(client), "", token).readings() }
        assertEquals(401, error.status)
        assertEquals(HttpStatusCode.OK, client.get("/healthz").status)
    }

    @Test fun badBodyIs400() = testApplication {
        val store = Store(path)
        application { yuliang(store) }
        val token = store.addDevice("x")
        val r = client.post("/v1/readings") { bearerAuth(token); contentType(ContentType.Application.Json); setBody("{oops") }
        assertEquals(HttpStatusCode.BadRequest, r.status)
    }

    @Test fun futureAndSampleReadingsAreDropped() = Store(path).use { store ->
        val r = Reading(Provider.CODEX, WindowKind.WEEK, now + 1.hours, Source.CODEX_LOG, usedPercent = 1.0)
        assertEquals(0, store.add(listOf(r, r.copy(observedAt = now, source = Source.SAMPLE))))
    }

    @Test fun tokenIsNotStoredInPlainText() {
        val token = Store(path).use { it.addDevice("mac") }
        assertTrue(Files.readAllBytes(java.nio.file.Path.of(path)).toString(Charsets.ISO_8859_1).contains(token).not())
        Store(path).use { assertEquals("mac", it.deviceOf(token)); assertNull(it.deviceOf("nope")) }
    }
}
