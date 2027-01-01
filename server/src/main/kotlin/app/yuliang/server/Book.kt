package app.yuliang.server

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import java.security.MessageDigest
import java.security.SecureRandom
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.util.Base64
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** 连着这个后端的一台设备。手机只能拿，电脑还能推。 */
data class Peer(val id: Long, val name: String, val os: String, val role: String, val seenAt: Instant?)

/**
 * 同步 v2 的数据，一个 SQLite 文件，格式见 docs/同步.md。
 * 后端不认识服务、窗口和来源，原样存、原样给，所以以后多了新服务不用升级后端。
 * 单用户，读写都很少，用一把锁串行就够。
 */
class Book(path: String, private val clock: Clock = Clock.System) : AutoCloseable {
    private val db: Connection = DriverManager.getConnection("jdbc:sqlite:$path")
    private val random = SecureRandom()

    init {
        db.createStatement().use {
            it.execute("PRAGMA journal_mode=WAL")
            it.execute("PRAGMA busy_timeout=5000")
            it.execute("CREATE TABLE IF NOT EXISTS meta(key TEXT PRIMARY KEY, value TEXT NOT NULL)")
            it.execute("CREATE TABLE IF NOT EXISTS peer(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, os TEXT NOT NULL, role TEXT NOT NULL, token_hash TEXT NOT NULL UNIQUE, seen_at INTEGER)")
            it.execute("CREATE TABLE IF NOT EXISTS pair_code(code_hash TEXT PRIMARY KEY, role TEXT NOT NULL, expires_at INTEGER NOT NULL, misses INTEGER NOT NULL DEFAULT 0)")
            it.execute("CREATE TABLE IF NOT EXISTS account(id TEXT NOT NULL, peer INTEGER NOT NULL, provider TEXT NOT NULL, name TEXT, plan TEXT, trouble TEXT, place INTEGER NOT NULL, PRIMARY KEY(id, peer))")
            it.execute(
                """CREATE TABLE IF NOT EXISTS reading_v2(
                    account TEXT NOT NULL, window TEXT NOT NULL, unit TEXT NOT NULL, observed_at INTEGER NOT NULL, source TEXT NOT NULL,
                    used_percent REAL, used REAL, lim REAL, balance REAL, resets_at INTEGER, seq INTEGER NOT NULL,
                    PRIMARY KEY(account, window, unit, observed_at))""",
            )
            it.execute("CREATE INDEX IF NOT EXISTS reading_v2_seq ON reading_v2(seq)")
            it.execute("CREATE TABLE IF NOT EXISTS usage_v2(account TEXT NOT NULL, hour INTEGER NOT NULL, tokens INTEGER NOT NULL, seq INTEGER NOT NULL, PRIMARY KEY(account, hour))")
            it.execute("CREATE TABLE IF NOT EXISTS ran_out(account TEXT NOT NULL, window TEXT NOT NULL, at INTEGER NOT NULL, resets_at INTEGER, seq INTEGER NOT NULL, PRIMARY KEY(account, window, at))")
        }
        // 换过数据库的话，以前的游标对不上，要让人重新拿全部
        if (meta("id") == null) setMeta("id", letters("abcdefghijklmnopqrstuvwxyz0123456789", 8))
    }

    // ---- 数据 ----

    /** 内容不是这个格式时返回 null，否则是收下了几条新的。 */
    @Synchronized
    fun push(from: Peer, body: JsonObject): Int? {
        val device = body["device"] as? JsonObject ?: return null
        val accounts = (body["accounts"] as? JsonArray ?: return null).mapNotNull(::accountOf)
        val now = clock.now().toEpochMilliseconds()
        return inOneGo {
            run("UPDATE peer SET name=?, os=? WHERE id=?", device.text("name") ?: from.name, device.text("os") ?: from.os, from.id)
            val gone = query("SELECT id FROM account WHERE peer=?", from.id) { getString(1) } - accounts.map { it.id }.toSet()
            run("DELETE FROM account WHERE peer=?", from.id)
            accounts.forEachIndexed { i, a -> run("INSERT OR REPLACE INTO account VALUES(?,?,?,?,?,?,?)", a.id, from.id, a.provider, a.name, a.plan, a.trouble, i) }
            forget(gone)

            val mine = accounts.map { it.id }.toSet()
            val seq = (meta("seq")?.toLong() ?: 0) + 1
            var accepted = 0
            for (r in body.list("readings")) accepted += addReading(r, mine, now, seq)
            for (u in body.list("usage")) {
                val (account, hour, tokens) = Triple(u.text("account"), u.time("hour"), u.long("tokens"))
                if (account == null || account !in mine || hour == null || tokens == null || tokens < 0 || hour > now + LATE) continue
                // 数字没变的不算改过，免得每次都发给手机
                accepted += run("INSERT INTO usage_v2 VALUES(?,?,?,?) ON CONFLICT(account, hour) DO UPDATE SET tokens=excluded.tokens, seq=excluded.seq WHERE tokens<>excluded.tokens", account, hour, tokens, seq)
            }
            for (o in body.list("ranOut")) {
                val (account, window, at) = Triple(o.text("account"), o.text("window"), o.time("at"))
                if (account == null || account !in mine || window == null || at == null || at > now + LATE) continue
                accepted += run("INSERT OR IGNORE INTO ran_out VALUES(?,?,?,?,?)", account, window, at, o.time("resetsAt"), seq)
            }
            if (accepted > 0) setMeta("seq", seq.toString())
            accepted
        }
    }

    private fun addReading(r: JsonObject, mine: Set<String>, now: Long, seq: Long): Int {
        val account = r.text("account")?.takeIf { it in mine } ?: return 0
        val window = r.text("window") ?: return 0
        val at = r.time("observedAt")?.takeIf { it <= now + LATE && it >= now - KEEP } ?: return 0
        val source = r.text("source")?.takeIf { it != "SAMPLE" } ?: return 0
        val unit = r.text("unit").orEmpty()
        val values = listOf(r.number("usedPercent"), r.number("used"), r.number("limit"), r.number("balance"))
        if (values.all { it == null }) return 0
        val resets = r.time("resetsAt")
        // 数字一直没变的，只留头尾，中间至少每 10 分钟一个点，和各平台自己存的一样
        val last = query(
            "SELECT observed_at, used_percent, used, lim, balance, resets_at FROM reading_v2 WHERE account=? AND window=? AND unit=? ORDER BY observed_at DESC LIMIT 2", account, window, unit,
        ) { Point(getLong(1), listOf(real(2), real(3), real(4), real(5)), whole(6)) }
        val next = Point(at, values, resets)
        if (last.size == 2 && at > last[0].at && last[0].same(next) && last[1].same(last[0]) && at - last[1].at < SAME_WINDOW)
            run("DELETE FROM reading_v2 WHERE account=? AND window=? AND unit=? AND observed_at=?", account, window, unit, last[0].at)
        return run("INSERT OR IGNORE INTO reading_v2 VALUES(?,?,?,?,?,?,?,?,?,?,?)", account, window, unit, at, source, values[0], values[1], values[2], values[3], resets, seq)
    }

    /** 给手机和别的电脑的一份。[after] 是上次的游标，认不出就给全部。 */
    @Synchronized
    fun state(name: String, after: String?): JsonObject {
        val base = meta("id")!!
        val since = after?.split(":")?.takeIf { it.size == 2 && it[0] == base }?.get(1)?.toLongOrNull() ?: 0
        val known = query("SELECT a.id, a.provider, a.name, a.plan, a.trouble, p.name FROM account a JOIN peer p ON p.id=a.peer ORDER BY p.id, a.place") {
            item("id" to getString(1), "provider" to getString(2), "name" to getString(3), "plan" to getString(4), "trouble" to getString(5), "from" to getString(6))
        }
        return buildJsonObject {
            put("name", JsonPrimitive(name))
            put("os", JsonPrimitive("server"))
            put("cursor", JsonPrimitive("$base:${meta("seq") ?: 0}"))
            put("devices", JsonArray(peers().filter { it.role == COMPUTER && it.seenAt != null }.map { item("name" to it.name, "os" to it.os, "seenAt" to it.seenAt.toString()) }))
            put("accounts", JsonArray(known))
            put("readings", JsonArray(query("SELECT account, window, unit, observed_at, source, used_percent, used, lim, balance, resets_at FROM reading_v2 WHERE seq>? ORDER BY observed_at", since) {
                item(
                    "account" to getString(1), "window" to getString(2), "observedAt" to time(4), "source" to getString(5), "usedPercent" to real(6), "used" to real(7), "limit" to real(8),
                    "balance" to real(9), "unit" to getString(3).ifEmpty { null }, "resetsAt" to time(10),
                )
            }))
            put("usage", JsonArray(query("SELECT account, hour, tokens FROM usage_v2 WHERE seq>? ORDER BY hour", since) { item("account" to getString(1), "hour" to time(2), "tokens" to getLong(3)) }))
            put("ranOut", JsonArray(query("SELECT account, window, at, resets_at FROM ran_out WHERE seq>? ORDER BY at", since) { item("account" to getString(1), "window" to getString(2), "at" to time(3), "resetsAt" to time(4)) }))
        }
    }

    /** 太旧的删掉，每条额度最后一个读数一直留着。 */
    @Synchronized
    fun prune() {
        val now = clock.now().toEpochMilliseconds()
        run("DELETE FROM reading_v2 WHERE observed_at < ? AND observed_at < (SELECT max(observed_at) FROM reading_v2 r WHERE r.account=reading_v2.account AND r.window=reading_v2.window AND r.unit=reading_v2.unit)", now - KEEP)
        run("DELETE FROM usage_v2 WHERE hour < ?", now - KEEP_USAGE)
        run("DELETE FROM ran_out WHERE at < ?", now - KEEP_USAGE)
        run("DELETE FROM pair_code WHERE expires_at < ?", now)
    }

    /** 没有哪台电脑还在跟踪的，数据全删。 */
    private fun forget(accounts: Collection<String>) {
        for (id in accounts) {
            if (query("SELECT 1 FROM account WHERE id=?", id) { 1 }.isNotEmpty()) continue
            for (table in listOf("reading_v2", "usage_v2", "ran_out")) run("DELETE FROM $table WHERE account=?", id)
        }
    }

    // ---- 设备和配对 ----

    @Synchronized
    fun peers(): List<Peer> = query("SELECT id, name, os, role, seen_at FROM peer ORDER BY id") { peer() }

    /** 令牌对应的设备，顺便记下它刚来过。 */
    @Synchronized
    fun peerOf(token: String): Peer? {
        val found = query("SELECT id, name, os, role, seen_at FROM peer WHERE token_hash=?", hash(token)) { peer() }.firstOrNull() ?: return null
        run("UPDATE peer SET seen_at=? WHERE id=?", clock.now().toEpochMilliseconds(), found.id)
        return found
    }

    /** 断开一台设备，它报的账户也一起撤掉。 */
    @Synchronized
    fun remove(id: Long): Boolean = inOneGo {
        val gone = query("SELECT id FROM account WHERE peer=?", id) { getString(1) }
        run("DELETE FROM account WHERE peer=?", id)
        forget(gone)
        run("DELETE FROM peer WHERE id=?", id) > 0
    }

    /** 后端自己查余额时用的身份。 */
    @Synchronized
    fun self(name: String): Peer {
        val id = meta("self")?.toLong() ?: enroll(name, "server", COMPUTER).let { (id, _) -> id.also { setMeta("self", it.toString()) } }
        run("UPDATE peer SET name=?, seen_at=? WHERE id=?", name, clock.now().toEpochMilliseconds(), id)
        return Peer(id, name, "server", COMPUTER, clock.now())
    }

    /** 后端自己查的余额也要有个不变的编号。 */
    @Synchronized
    fun ownAccount(provider: String): String = meta("own:$provider") ?: letters("abcdefghijklmnopqrstuvwxyz0123456789", 10).also { setMeta("own:$provider", it) }

    /** 新的配对码，10 分钟内有效，用一次就没了。 */
    @Synchronized
    fun pairCode(role: String): Pair<String, Instant> {
        val code = letters(ALPHABET, 10)
        val until = clock.now() + 10.minutes
        run("DELETE FROM pair_code WHERE expires_at < ?", clock.now().toEpochMilliseconds())
        run("INSERT INTO pair_code(code_hash, role, expires_at) VALUES(?,?,?)", hash(code), role, until.toEpochMilliseconds())
        return code to until
    }

    /** 用配对码换令牌。码不对、过期或者用过了返回 null；一个码旁边猜错 5 次，它也作废。 */
    @Synchronized
    fun claim(code: String, name: String, os: String): Pair<String, String>? = inOneGo {
        val now = clock.now().toEpochMilliseconds()
        val clean = code.filter { it.isLetterOrDigit() }.uppercase()
        val role = query("SELECT role FROM pair_code WHERE code_hash=? AND expires_at>=?", hash(clean), now) { getString(1) }.firstOrNull()
        if (role == null) {
            run("UPDATE pair_code SET misses=misses+1")
            run("DELETE FROM pair_code WHERE misses>=5 OR expires_at<?", now)
            return@inOneGo null
        }
        run("DELETE FROM pair_code WHERE code_hash=?", hash(clean))
        enroll(name, os, role).second to role
    }

    /** 库里只存令牌的哈希，明文只在这里返回一次。 */
    private fun enroll(name: String, os: String, role: String): Pair<Long, String> {
        val token = "yq_" + Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32).also(random::nextBytes))
        run("INSERT INTO peer(name, os, role, token_hash) VALUES(?,?,?,?)", name, os, role, hash(token))
        return query("SELECT last_insert_rowid()") { getLong(1) }.first() to token
    }

    // ---- SQLite ----

    private fun meta(key: String): String? = query("SELECT value FROM meta WHERE key=?", key) { getString(1) }.firstOrNull()

    private fun setMeta(key: String, value: String) { run("INSERT OR REPLACE INTO meta VALUES(?,?)", key, value) }

    private fun run(sql: String, vararg args: Any?): Int = db.prepareStatement(sql).use { it.fill(args); it.executeUpdate() }

    private fun <T> query(sql: String, vararg args: Any?, row: ResultSet.() -> T): List<T> =
        db.prepareStatement(sql).use { s -> s.fill(args); s.executeQuery().use { r -> buildList { while (r.next()) add(r.row()) } } }

    private fun PreparedStatement.fill(args: Array<out Any?>) = args.forEachIndexed { i, a -> setObject(i + 1, a) }

    private fun <T> inOneGo(work: () -> T): T {
        if (!db.autoCommit) return work()
        db.autoCommit = false
        try { return work().also { db.commit() } } catch (e: Exception) { db.rollback(); throw e } finally { db.autoCommit = true }
    }

    private fun ResultSet.peer() = Peer(getLong(1), getString(2), getString(3), getString(4), whole(5)?.let(Instant::fromEpochMilliseconds))

    private fun letters(from: String, n: Int) = String(CharArray(n) { from[random.nextInt(from.length)] })

    private fun hash(text: String): String = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    override fun close() = db.close()

    private data class Point(val at: Long, val values: List<Double?>, val resets: Long?) {
        fun same(other: Point) = values == other.values && (resets == other.resets || (resets != null && other.resets != null && kotlin.math.abs(resets - other.resets) < 90_000))
    }

    private class AccountLine(val id: String, val provider: String, val name: String?, val plan: String?, val trouble: String?)

    private fun accountOf(e: JsonElement): AccountLine? {
        val o = e as? JsonObject ?: return null
        return AccountLine(o.text("id") ?: return null, o.text("provider") ?: return null, o.text("name"), o.text("plan"), o.text("trouble"))
    }

    companion object {
        const val PHONE = "phone"
        const val COMPUTER = "computer"
        private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        private val LATE = 5.minutes.inWholeMilliseconds
        private val KEEP = 9.days.inWholeMilliseconds
        private val KEEP_USAGE = 40.days.inWholeMilliseconds
        private val SAME_WINDOW = 10.minutes.inWholeMilliseconds
    }
}

private fun ResultSet.real(i: Int): Double? = (getObject(i) as? Number)?.toDouble()
private fun ResultSet.whole(i: Int): Long? = (getObject(i) as? Number)?.toLong()
private fun ResultSet.time(i: Int): String? = whole(i)?.let { Instant.fromEpochMilliseconds(it).toString() }

private fun item(vararg fields: Pair<String, Any?>) = JsonObject(
    fields.filter { it.second != null }.associate { (k, v) ->
        k to when (v) {
            // 整数写成 73，不写成 73.0
            is Double -> if (v == Math.rint(v) && kotlin.math.abs(v) < 1e15) JsonPrimitive(v.toLong()) else JsonPrimitive(v)
            is Number -> JsonPrimitive(v)
            else -> JsonPrimitive(v.toString())
        }
    },
)

/** 太长的不要，免得把不相干的东西存进来。 */
private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull && it.isString }?.content?.takeIf { it.isNotBlank() && it.length <= 200 }
private fun JsonObject.number(key: String): Double? = (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull?.takeIf { it.isFinite() }
private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull
private fun JsonObject.time(key: String): Long? = text(key)?.let { runCatching { Instant.parse(it).toEpochMilliseconds() }.getOrNull() }
private fun JsonObject.list(key: String): List<JsonObject> = (this[key] as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
