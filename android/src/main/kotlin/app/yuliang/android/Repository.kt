package app.yuliang.android

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import app.yuliang.forecast.Alert
import app.yuliang.forecast.AlertEngine
import app.yuliang.forecast.AlertMemory
import app.yuliang.forecast.Overview
import app.yuliang.model.History
import app.yuliang.model.Reading
import app.yuliang.net.ApiException
import app.yuliang.net.YuliangApi
import app.yuliang.net.wireJson
import app.yuliang.net.yuliangHttp
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

data class PhoneState(
    val server: String = "",
    val readings: List<Reading> = emptyList(),
    val syncedAt: Instant? = null,
    val problem: String? = null,
    val alerts: Boolean = true,
)

/** 手机端只从自己的后端取数，不接触任何工具的账号。 */
class Repository(context: Context, private val vault: Vault = KeystoreVault) {
    private val prefs = context.getSharedPreferences("yuliang", Context.MODE_PRIVATE)
    private val file = File(context.filesDir, "history.json")
    private val http by lazy { yuliangHttp(HttpClient(OkHttp)) }
    private val lock = Mutex()
    private val history = History(
        runCatching { wireJson.decodeFromString(ListSerializer(Reading.serializer()), file.readText()) }.getOrDefault(emptyList()),
    )

    private val _state = MutableStateFlow(
        PhoneState(
            server = prefs.getString("server", "").orEmpty(),
            readings = history.all,
            syncedAt = prefs.getLong("synced", 0).takeIf { it > 0 }?.let(Instant::fromEpochMilliseconds),
            alerts = prefs.getBoolean("alerts", true),
        ),
    )
    val state: StateFlow<PhoneState> = _state

    fun setAlerts(on: Boolean) {
        prefs.edit().putBoolean("alerts", on).apply()
        _state.update { it.copy(alerts = on) }
    }

    /** 先试通再保存。返回错误说明，null 表示成功。 */
    suspend fun connect(address: String, token: String): String? = withContext(Dispatchers.IO) {
        YuliangApi.problemWith(address)?.let { return@withContext it }
        val secret = token.trim().ifEmpty { vault.open(prefs.getString("token", null)) ?: return@withContext "还没填令牌" }
        val all = runCatching { YuliangApi(http, address, secret).readings() }.getOrElse { return@withContext explain(it) }
        val sealed = runCatching { vault.seal(secret) }.getOrElse { return@withContext "系统密钥库用不了，令牌没法安全保存" }
        if (address.trim().trimEnd('/') != _state.value.server) lock.withLock { history.clear() }
        prefs.edit().putString("server", address.trim().trimEnd('/')).putString("token", sealed).apply()
        _state.update { it.copy(server = address.trim().trimEnd('/')) }
        store(all, Clock.System.now())
        null
    }

    suspend fun disconnect() = withContext(Dispatchers.IO) {
        lock.withLock { history.clear(); file.delete() }
        prefs.edit().remove("server").remove("token").remove("synced").remove("alertMemory").apply()
        _state.update { it.copy(server = "", readings = emptyList(), syncedAt = null, problem = null) }
    }

    /** 返回这次该弹的提醒。没配后端或连不上时返回空。 */
    suspend fun sync(): List<Alert> = withContext(Dispatchers.IO) {
        val address = _state.value.server.ifEmpty { return@withContext emptyList() }
        val token = vault.open(prefs.getString("token", null))
        if (token == null) {
            _state.update { it.copy(problem = "令牌读不出来，重新填一次") }
            return@withContext emptyList()
        }
        val started = Clock.System.now()
        runCatching { YuliangApi(http, address, token).readings(_state.value.syncedAt?.minus(30.minutes)) }
            .fold({ store(it, started) }, { e -> _state.update { it.copy(problem = explain(e)) }; alertsNow() })
    }

    private suspend fun store(readings: List<Reading>, at: Instant): List<Alert> {
        val all = lock.withLock {
            readings.sortedBy { it.observedAt }.forEach(history::add)
            history.prune(at)
            val temp = File(file.path + ".tmp")
            temp.writeText(wireJson.encodeToString(ListSerializer(Reading.serializer()), history.all))
            temp.renameTo(file)
            history.all
        }
        prefs.edit().putLong("synced", at.toEpochMilliseconds()).apply()
        _state.update { it.copy(readings = all, syncedAt = at, problem = null) }
        return alertsNow()
    }

    private suspend fun alertsNow(): List<Alert> = lock.withLock {
        val memory = prefs.getString("alertMemory", null)?.let { runCatching { wireJson.decodeFromString(AlertMemory.serializer(), it) }.getOrNull() } ?: AlertMemory()
        val (next, fired) = AlertEngine.evaluate(memory, history.latest, Clock.System.now())
        if (next != memory) prefs.edit().putString("alertMemory", wireJson.encodeToString(AlertMemory.serializer(), next)).apply()
        if (_state.value.alerts) fired else emptyList()
    }

    fun overview(now: Instant): Overview = Overview.from(_state.value.readings, now)

    private fun explain(e: Throwable): String = when (e) {
        is ApiException -> e.message.orEmpty()
        is java.net.UnknownHostException -> "找不到这个地址"
        is java.net.ConnectException -> "连不上后端"
        is javax.net.ssl.SSLException -> "证书有问题"
        else -> if ("Timeout" in e::class.simpleName.orEmpty()) "连接超时" else "连接失败"
    }
}

interface Vault {
    fun seal(text: String): String
    fun open(sealed: String?): String?
}

/** 后端令牌用 Android Keystore 里的密钥加密后再存。 */
object KeystoreVault : Vault {
    private const val ALIAS = "yuliang-token"

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build(),
            )
            generateKey()
        }
    }

    override fun seal(text: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(cipher.iv + cipher.doFinal(text.toByteArray()), Base64.NO_WRAP)
    }

    override fun open(sealed: String?): String? = sealed?.let {
        runCatching {
            val bytes = Base64.decode(it, Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12)) }
            String(cipher.doFinal(bytes, 12, bytes.size - 12))
        }.getOrNull()
    }
}
