package app.yuanque
import app.yuanque.data.*
import app.yuanque.pair.PairLink
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.time.Clock
class TmpWindowsTest {
    private object Plain : Vault { override fun seal(text: String) = "x$text"; override fun open(sealed: String?) = sealed?.drop(1) }
    @Test fun talk(): Unit = runBlocking {
        val t = File("/tmp/inter")
        suspend fun wait(n: String) { repeat(600) { if (File(t, n).exists()) return; kotlinx.coroutines.delay(100) } }
        wait("link"); kotlinx.coroutines.delay(300)
        try {
            val text = File(t, "link").readText()
            println("LINK " + text.replace(Regex("code=[^&]*"), "code=…"))
            val link = PairLink.parse(text)!!
            val phone = object : Phone { override val name = "我的手机"; override val online = true; override fun allows(address: String) = true }
            val hub = Hub(Store(Files.createTempDirectory("hub").toFile(), Plain), HttpClient(OkHttp), phone) { Clock.System.now() }
            hub.ready()
            println("CONNECT " + hub.connect(link))
            fun show(w: String) = hub.state.value!!.let { s -> println("$w ends=${s.settings.ends.map { Triple(it.name, it.os, it.fault) }} lines=${s.ledger.lines.map { "${it.account} ${it.trouble}" }} tools=${s.overview(Clock.System.now())}".take(1500)) }
            show("FIRST")
            hub.sync(); show("AGAIN")
            println("RECONNECT " + hub.connect(link))
            File(t, "cut").writeText(""); wait("gone"); println("PHONE " + File(t, "phone").readText())
            hub.sync(); show("CUT")
        } finally { File(t, "end").writeText("") }
    }
}
