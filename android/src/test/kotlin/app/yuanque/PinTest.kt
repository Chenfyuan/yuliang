package app.yuanque

import app.yuanque.data.only
import app.yuanque.data.printOf
import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.security.KeyStore
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext

/** 电脑自己签的证书：指纹对得上才连，对不上一个字都不发。 */
class PinTest {
    private val dir = Files.createTempDirectory("pin").toFile()

    /** 现做一张证书，开一个加密的端。返回地址、指纹和关掉它的办法。 */
    private fun computer(name: String, block: (String, String) -> Unit) {
        val file = File(dir, "$name.p12")
        val made = ProcessBuilder(
            File(System.getProperty("java.home"), "bin/keytool").path, "-genkeypair", "-alias", "a", "-keyalg", "EC", "-groupname", "secp256r1", "-dname", "CN=$name",
            "-validity", "30", "-storetype", "PKCS12", "-keystore", file.path, "-storepass", "test-only",
        ).redirectErrorStream(true).start()
        val said = made.inputStream.reader().readText()
        check(made.waitFor() == 0) { said }
        val store = KeyStore.getInstance("PKCS12").apply { file.inputStream().use { load(it, "test-only".toCharArray()) } }
        val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, "test-only".toCharArray()) }
        val server = HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.httpsConfigurator = HttpsConfigurator(SSLContext.getInstance("TLS").apply { init(keys.keyManagers, null, null) })
        server.createContext("/healthz") { it.sendResponseHeaders(200, 2); it.responseBody.use { b -> b.write("ok".toByteArray()) } }
        server.start()
        try { block("https://127.0.0.1:${server.address.port}", printOf(store.getCertificate("a").encoded)) } finally { server.stop(0) }
    }

    @Test fun onlyTheScannedComputer() = try {
        computer("mine") { at, print ->
            runBlocking {
                assertEquals("ok", only(print).get("$at/healthz").bodyAsText())
                computer("other") { elsewhere, _ -> assertTrue(runCatching { runBlocking { only(print).get("$elsewhere/healthz") } }.isFailure) }
            }
        }
    } finally { dir.deleteRecursively() }
}
