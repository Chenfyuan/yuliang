package app.yuanque.data

import android.annotation.SuppressLint
import app.yuanque.BuildConfig
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.UserAgent
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Base64
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/** 每个请求都如实写自己是圆缺，不带手机的任何信息。连了谁都记在 [visits] 里给用户看。 */
fun HttpClientConfig<*>.named(visits: Visits? = null) {
    install(UserAgent) { agent = "Yuanque/${BuildConfig.VERSION_NAME}" }
    if (visits != null) install(watcher(visits))
}

/**
 * 只认一张证书的连接。电脑的证书是它自己签的，系统不认识，所以拿二维码里的指纹来对：
 * 指纹是整张证书的 SHA-256，写成 43 个字的 base64url。对上了就是扫码的那台电脑，地址换了也没关系；对不上就不连。
 */
fun only(print: String, visits: Visits? = null): HttpClient {
    val trust = OnlyThis(print)
    val tls = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
    return HttpClient(OkHttp) {
        named(visits)
        engine { config { sslSocketFactory(tls.socketFactory, trust); hostnameVerifier { _, session -> session.peerCertificates.firstOrNull()?.let { printOf(it.encoded) } == print } } }
    }
}

fun printOf(certificate: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(certificate))

@SuppressLint("CustomX509TrustManager")
private class OnlyThis(private val print: String) : X509TrustManager {
    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) { if (chain.isEmpty() || printOf(chain[0].encoded) != print) throw CertificateException("不是扫码的那台电脑") }
    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = throw CertificateException("不收别人的证书")
    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}
