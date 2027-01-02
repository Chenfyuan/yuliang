package app.yuanque

import app.yuanque.data.named
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.File

/**
 * 没有真 Key 时也能从头走一遍：files/pretend.json 里写着哪个网址回什么，就照着回，没写的照常联网。
 * {"api.deepseek.com/user/balance": {"code": 200, "body": "…", "key": "sk-right"}}，填的不是 key 就回 401。
 */
class DebugApp : App() {
    override fun http(strict: Boolean): HttpClient = HttpClient(OkHttp) {
        named(visits)
        once(strict)
        engine {
            addInterceptor { chain ->
                val request = chain.request()
                val answer = File(filesDir, "pretend.json").takeIf { it.exists() }?.let { Json.parseToJsonElement(it.readText()).jsonObject[request.url.host + request.url.encodedPath] as? JsonObject }
                    ?: return@addInterceptor chain.proceed(request)
                val right = answer["key"]?.jsonPrimitive?.content?.let { request.header("Authorization") == "Bearer $it" } ?: true
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("")
                    .code(if (right) answer.getValue("code").jsonPrimitive.int else 401).body((if (right) answer.getValue("body").jsonPrimitive.content else "").toResponseBody()).build()
            }
        }
    }
}
