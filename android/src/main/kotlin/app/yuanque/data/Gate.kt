package app.yuanque.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 开了“打开要验指纹”以后，现在能不能看。只记在内存里：圆缺被系统关掉再打开，就要重新验。
 * [clock] 用开机以来的毫秒数，改手机的时间骗不了它。
 */
class Gate(private val clock: () -> Long) {
    private val passed = MutableStateFlow(false)
    /** 验过了，还没离开太久。 */
    val open: StateFlow<Boolean> get() = passed
    private var leftAt: Long? = null

    fun pass() { passed.value = true }

    /** 离开圆缺：切到别的 App、熄屏。 */
    fun leave() { leftAt = clock() }

    /** 回来。离开一分钟以内的不用重新验：去网页上复制一个 Key 再回来，不该被拦。 */
    fun back() {
        if (leftAt?.let { clock() - it > GRACE } == true) passed.value = false
        leftAt = null
    }

    companion object { const val GRACE = 60_000L }
}
