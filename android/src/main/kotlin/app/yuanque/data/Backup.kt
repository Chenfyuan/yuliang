package app.yuanque.data

import app.yuliang.model.TrackedReading
import app.yuliang.net.wireJson
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.SecureRandom
import java.text.Normalizer
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.experimental.xor
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable

/** 备份里的一个账户：怎么查、Key，和手头这几天的走势。 */
@Serializable
data class Packed(val account: KeyAccount, val key: String, val readings: List<TrackedReading> = emptyList(), val spent: Map<String, Map<LocalDate, Double>> = emptyMap())

/** 换手机要带走的东西。网页登录的、连着的电脑不在里面：那些令牌只认原来那台手机。 */
@Serializable
data class Parcel(val settings: Settings, val accounts: List<Packed>, /** 更早的走势，照 [Past] 存的样子。 */ val past: String = "")

/** 备份打不开的原因。 */
enum class Sealed { /** 不是圆缺的备份。 */ STRANGE, /** 新版本的圆缺做的，这个版本看不懂。 */ NEWER, /** 密码不对，或者文件坏了，这两样分不出来。 */ LOCKED }

class SealedException(val why: Sealed) : Exception(why.name)

/**
 * 加密的备份文件。里面有能花钱的 Key，所以没有“不加密”这个选项。
 * 密码用 PBKDF2-HMAC-SHA256 算 [ROUNDS] 遍变成钥匙，再用 AES-256-GCM 加密，改动一个字节就打不开。
 * 外面那层只写怎么解，不写里面有几个账户、是哪几家。
 */
object Backup {
    private const val MARK = "yuanque-backup"
    const val VERSION = 1
    const val ROUNDS = 600_000
    /** 文件里写的遍数可以比现在的多，但不能多到让手机算上几分钟。 */
    private const val MOST = 5_000_000
    const val SHORTEST = 10
    const val LARGEST = 20L * 1024 * 1024
    private val random = SecureRandom()

    @Serializable
    private data class Envelope(val format: String, val version: Int, val kdf: String, val rounds: Int, val salt: String, val iv: String, val data: String)

    fun seal(parcel: Parcel, password: String, rounds: Int = ROUNDS): String {
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        val plain = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(wireJson.encodeToString(Parcel.serializer(), parcel).toByteArray()) } }.toByteArray()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key(password, salt, rounds), GCMParameterSpec(128, iv)); updateAAD(header(VERSION, rounds)) }
        return wireJson.encodeToString(Envelope.serializer(), Envelope(MARK, VERSION, KDF, rounds, salt.text(), iv.text(), cipher.doFinal(plain).text()))
    }

    /** 先看看是不是圆缺的备份，不用密码。 */
    fun check(text: String) { envelope(text) }

    fun open(text: String, password: String): Parcel {
        val e = envelope(text)
        val plain = try {
            Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(password, e.salt.bytes(), e.rounds), GCMParameterSpec(128, e.iv.bytes())); updateAAD(header(e.version, e.rounds)) }.doFinal(e.data.bytes())
        } catch (_: AEADBadTagException) { throw SealedException(Sealed.LOCKED) } catch (_: IllegalArgumentException) { throw SealedException(Sealed.STRANGE) }
        // 解得开就是自己做的，不过还是防着解压出一大堆
        val json = try { GZIPInputStream(ByteArrayInputStream(plain)).use { it.readNBytesMost(LARGEST * 5) } } catch (_: IOException) { throw SealedException(Sealed.STRANGE) }
        return runCatching { wireJson.decodeFromString(Parcel.serializer(), json) }.getOrElse { throw SealedException(Sealed.STRANGE) }
    }

    private fun envelope(text: String): Envelope {
        val e = runCatching { wireJson.decodeFromString(Envelope.serializer(), text) }.getOrNull()?.takeIf { it.format == MARK } ?: throw SealedException(Sealed.STRANGE)
        if (e.version > VERSION || e.kdf != KDF || e.rounds > MOST) throw SealedException(Sealed.NEWER)
        if (e.rounds < 1) throw SealedException(Sealed.STRANGE)
        return e
    }

    /** 密码能不能用，能用是空的。太短、只有数字的，拿到文件的人一个个试就试出来了。 */
    fun weak(password: String): Weak? = clean(password).let { p ->
        when {
            p.length < SHORTEST -> Weak.SHORT
            p.all { it.isDigit() } || p.toSet().size < 4 -> Weak.PLAIN
            else -> null
        }
    }

    enum class Weak { SHORT, PLAIN }

    /** 帮用户想一个：四组，每组四个，没有容易看错的 0 o 1 l i。差不多 80 位，试不出来。 */
    fun suggest(): String = List(4) { String(CharArray(4) { LETTERS[random.nextInt(LETTERS.length)] }) }.joinToString("-")

    private const val LETTERS = "abcdefghjkmnpqrstuvwxyz23456789"
    private const val KDF = "PBKDF2-HMAC-SHA256"

    /** 两台手机的输入法打出来的同一个字，写法可能不一样，先统一。两头的空格多半是复制时带上的。 */
    private fun clean(password: String) = Normalizer.normalize(password.trim(), Normalizer.Form.NFKC)

    /**
     * PBKDF2 只要 32 个字节，正好是 HMAC-SHA256 的一块，所以就是下面这几行。系统自带的那个结果一样，
     * 但是每一遍都要多绕几次原生代码，老手机上要等好几秒；这样写快一半以上。测试里和自带的对过。
     */
    internal fun key(password: String, salt: ByteArray, rounds: Int): SecretKeySpec {
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(clean(password).toByteArray(), "HmacSHA256")) }
        mac.update(salt)
        var one = mac.doFinal(byteArrayOf(0, 0, 0, 1))
        val out = one.copyOf()
        repeat(rounds - 1) { one = mac.doFinal(one); for (i in out.indices) out[i] = out[i] xor one[i] }
        return SecretKeySpec(out, "AES").also { out.fill(0) }
    }

    /** 外面那层写的版本和遍数也算进去，被人改小了就打不开。 */
    private fun header(version: Int, rounds: Int) = "$MARK/$version/$KDF/$rounds".toByteArray()

    private fun ByteArray.text() = Base64.getEncoder().encodeToString(this)
    private fun String.bytes() = Base64.getDecoder().decode(this)

    private fun java.io.InputStream.readNBytesMost(most: Long): String {
        val out = ByteArrayOutputStream()
        val some = ByteArray(1 shl 16)
        while (true) { val n = read(some); if (n < 0) break; out.write(some, 0, n); if (out.size() > most) throw IOException("太大") }
        return out.toString("UTF-8")
    }
}
