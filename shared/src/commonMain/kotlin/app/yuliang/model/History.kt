package app.yuliang.model

import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** 读数的流水。同一份规则用在电脑、后端和手机上，所以几边算出来的结果一致。 */
class History(initial: List<Reading> = emptyList()) {
    private val byKey = LinkedHashMap<Key, MutableList<Reading>>()

    private data class Key(val provider: Provider, val window: WindowKind, val unit: String?)

    init {
        initial.sortedBy { it.observedAt }.forEach { add(it) }
    }

    val all: List<Reading> get() = byKey.values.flatten()
    val latest: List<Reading> get() = byKey.values.mapNotNull { it.lastOrNull() }

    /** 返回 true 表示收下了，false 表示是重复或过时的读数。 */
    fun add(incoming: Reading): Boolean {
        // 后端按毫秒存，这里先对齐，同一条读数转一圈回来才认得出
        val reading = incoming.copy(observedAt = Instant.fromEpochMilliseconds(incoming.observedAt.toEpochMilliseconds()))
        val list = byKey.getOrPut(Key(reading.provider, reading.window, reading.unit)) { mutableListOf() }
        val last = list.lastOrNull()
        if (last != null) {
            if (reading.observedAt <= last.observedAt) return insertOlder(list, reading)
            if (isLeftover(last, reading)) return false
            // 数字没变就只把上一条的时间往后挪，流水不会越攒越长；中间至少每 10 分钟留一个点
            val before = list.getOrNull(list.size - 2)
            if (sameValue(last, reading) && before != null && sameValue(before, last) && reading.observedAt - before.observedAt < 10.minutes) {
                list[list.size - 1] = reading
                return true
            }
        }
        list += reading
        return true
    }

    fun clear() = byKey.clear()

    fun prune(now: Instant) {
        byKey.values.forEach { list ->
            val last = list.lastOrNull()
            list.removeAll { it !== last && now - it.observedAt > KEEP }
        }
    }

    /** 从后端补来的旧读数插回原位。 */
    private fun insertOlder(list: MutableList<Reading>, reading: Reading): Boolean {
        val at = list.binarySearchBy(reading.observedAt) { it.observedAt }
        if (at >= 0) return false
        val place = -at - 1
        // 比它更早的读数反而用得更多，说明它是某个闲置会话报的旧数字
        if (place > 0 && isLeftover(list[place - 1], reading)) return false
        list.add(place, reading)
        return true
    }

    /**
     * 同时开着几个 Claude Code 会话时，闲着的那个会把几小时前的旧数字再报一遍。
     * 同一个窗口里用量只增不减，所以变小了就是旧数字；重置时间往回退也是。
     * Codex 日志同理。直接问来的读数（app-server、官方接口）以最新为准。
     */
    private fun isLeftover(last: Reading, next: Reading): Boolean {
        if (next.source != Source.CLAUDE_STATUS_LINE && next.source != Source.CODEX_LOG) return false
        val a = last.resetsAt ?: return false
        val b = next.resetsAt ?: return false
        if (b < a - 10.minutes) return true
        if (b > a + 10.minutes) return false
        return (next.usedShare ?: 0.0) < (last.usedShare ?: 0.0) - 0.01
    }

    private fun sameValue(a: Reading, b: Reading): Boolean =
        a.usedPercent == b.usedPercent && a.used == b.used && a.limit == b.limit && a.balance == b.balance &&
            (a.resetsAt == b.resetsAt || (a.resetsAt != null && b.resetsAt != null && (a.resetsAt - b.resetsAt).absoluteValue < 90.seconds))

    companion object {
        val KEEP = 9.days
    }
}
