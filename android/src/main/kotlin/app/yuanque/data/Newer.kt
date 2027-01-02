package app.yuanque.data

import app.yuliang.net.wireJson
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 有没有新版：只去公开仓库看一个版本号，不带任何用户数据。查不到、还没公开发布过，都当作没有，不出声。
 * 网址写死在这里，不从回复里取；也不自己下载、不自己装。
 */
class Newer(http: HttpClient) {
    private val http = http.config { followRedirects = false; expectSuccess = false }

    suspend fun latest(): String? = try {
        var response = http.get(LATEST)
        // 仓库改名以后 GitHub 会指到新地址，只跟一次，只跟它自己的
        if (response.status.value in 301..308) response.onward()?.let { response = http.get(it) }
        if (response.status.value != 200) null
        else wireJson.decodeFromString(Release.serializer(), response.bodyAsText()).takeIf { !it.draft && !it.early }?.tag?.removePrefix("v")?.takeIf { parts(it) != null }
    } catch (e: CancellationException) { throw e } catch (_: Exception) { null }

    private fun HttpResponse.onward(): String? = headers[HttpHeaders.Location]?.takeIf { it.startsWith("https://$HOST/") }

    @Serializable
    private data class Release(@SerialName("tag_name") val tag: String, val draft: Boolean = false, @SerialName("prerelease") val early: Boolean = false)

    companion object {
        const val HOST = "api.github.com"
        private const val LATEST = "https://$HOST/repos/Chenfyuan/yuliang/releases/latest"
        /** 下载页，用系统浏览器打开。 */
        const val PAGE = "https://github.com/Chenfyuan/yuliang/releases/latest"

        /** 2.1.0 这样的三段数字。看不懂的返回空，当作没有。 */
        private fun parts(version: String): List<Int>? = version.split('.').takeIf { it.size in 2..4 }?.map { it.toIntOrNull()?.takeIf { n -> n in 0..99_999 } ?: return null }

        /** [other] 比 [mine] 新。 */
        fun newer(other: String?, mine: String): Boolean {
            val a = other?.let(::parts) ?: return false
            val b = parts(mine.substringBefore('-')) ?: return false
            for (i in 0 until maxOf(a.size, b.size)) { val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }; if (x != y) return x > y }
            return false
        }
    }
}
