package app.yuliang.server

import app.yuliang.model.History
import app.yuliang.model.Provider
import app.yuliang.model.Reading
import app.yuliang.model.Source
import app.yuliang.model.WindowKind
import java.security.MessageDigest
import java.security.SecureRandom
import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet
import java.util.Base64
import kotlin.time.Clock
import kotlin.time.Instant

/** 一个 SQLite 文件。单用户，读写都很少，用一把锁串行就够。 */
class Store(path: String) : AutoCloseable {
    private val db: Connection = DriverManager.getConnection("jdbc:sqlite:$path")
    private val history: History

    init {
        db.createStatement().use {
            it.execute("PRAGMA journal_mode=WAL")
            it.execute("PRAGMA busy_timeout=5000")
            it.execute(
                """CREATE TABLE IF NOT EXISTS reading(
                    provider TEXT NOT NULL, window TEXT NOT NULL, observed_at INTEGER NOT NULL, source TEXT NOT NULL,
                    used_percent REAL, used REAL, lim REAL, balance REAL, unit TEXT NOT NULL DEFAULT '', resets_at INTEGER,
                    PRIMARY KEY(provider, window, unit, observed_at))""",
            )
            it.execute("CREATE TABLE IF NOT EXISTS device(name TEXT PRIMARY KEY, token_hash TEXT NOT NULL UNIQUE, created_at INTEGER NOT NULL)")
        }
        history = History(load(Clock.System.now() - History.KEEP))
    }

    @Synchronized
    fun add(readings: List<Reading>, now: Instant = Clock.System.now()): Int {
        // 时钟不准的电脑可能报来未来的时间，超过 5 分钟的不收，否则会一直占着“最新”
        val fresh = readings.filter { it.observedAt.toEpochMilliseconds() <= now.toEpochMilliseconds() + 300_000 && it.source != Source.SAMPLE && history.add(it) }
        if (fresh.isEmpty()) return 0
        db.autoCommit = false
        try {
            db.prepareStatement("INSERT OR REPLACE INTO reading VALUES(?,?,?,?,?,?,?,?,?,?)").use { s ->
                for (r in fresh) {
                    s.setString(1, r.provider.name); s.setString(2, r.window.name); s.setLong(3, r.observedAt.toEpochMilliseconds()); s.setString(4, r.source.name)
                    s.setObject(5, r.usedPercent); s.setObject(6, r.used); s.setObject(7, r.limit); s.setObject(8, r.balance)
                    s.setString(9, r.unit.orEmpty()); s.setObject(10, r.resetsAt?.toEpochMilliseconds())
                    s.addBatch()
                }
                s.executeBatch()
            }
            db.commit()
        } catch (e: Exception) {
            db.rollback(); throw e
        } finally {
            db.autoCommit = true
        }
        return fresh.size
    }

    @Synchronized
    fun readings(since: Instant?): List<Reading> = history.all.filter { since == null || it.observedAt > since }.sortedBy { it.observedAt }

    @Synchronized
    fun prune(now: Instant = Clock.System.now()) {
        history.prune(now)
        db.prepareStatement("DELETE FROM reading WHERE observed_at < ? AND observed_at < (SELECT max(observed_at) FROM reading r WHERE r.provider=reading.provider AND r.window=reading.window AND r.unit=reading.unit)")
            .use { it.setLong(1, (now - History.KEEP).toEpochMilliseconds()); it.executeUpdate() }
    }

    private fun load(from: Instant): List<Reading> = db.prepareStatement(
        """SELECT * FROM reading WHERE observed_at >= ? OR observed_at = (SELECT max(observed_at) FROM reading r
            WHERE r.provider=reading.provider AND r.window=reading.window AND r.unit=reading.unit)""",
    ).use { s ->
        s.setLong(1, from.toEpochMilliseconds())
        s.executeQuery().use { rows -> buildList { while (rows.next()) rows.reading()?.let(::add) } }
    }

    private fun ResultSet.reading(): Reading? = runCatching {
        fun real(c: String) = (getObject(c) as? Number)?.toDouble()
        Reading(
            Provider.valueOf(getString("provider")), WindowKind.valueOf(getString("window")),
            Instant.fromEpochMilliseconds(getLong("observed_at")), Source.valueOf(getString("source")),
            real("used_percent"), real("used"), real("lim"), real("balance"), getString("unit").ifEmpty { null },
            (getObject("resets_at") as? Number)?.let { Instant.fromEpochMilliseconds(it.toLong()) },
        )
    }.getOrNull()

    /** 新建一台设备的令牌。库里只存哈希，明文只在这里返回一次。 */
    @Synchronized
    fun addDevice(name: String): String {
        val token = "yl_" + Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32).also(SecureRandom()::nextBytes))
        db.prepareStatement("INSERT INTO device VALUES(?,?,?)").use {
            it.setString(1, name); it.setString(2, hash(token)); it.setLong(3, System.currentTimeMillis()); it.executeUpdate()
        }
        return token
    }

    @Synchronized
    fun removeDevice(name: String): Boolean =
        db.prepareStatement("DELETE FROM device WHERE name=?").use { it.setString(1, name); it.executeUpdate() > 0 }

    @Synchronized
    fun devices(): List<String> = db.createStatement().use { s ->
        s.executeQuery("SELECT name FROM device ORDER BY created_at").use { r -> buildList { while (r.next()) add(r.getString(1)) } }
    }

    @Synchronized
    fun deviceOf(token: String): String? = db.prepareStatement("SELECT name FROM device WHERE token_hash=?").use { s ->
        s.setString(1, hash(token))
        s.executeQuery().use { if (it.next()) it.getString(1) else null }
    }

    private fun hash(token: String): String =
        MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).joinToString("") { "%02x".format(it) }

    override fun close() = db.close()
}
