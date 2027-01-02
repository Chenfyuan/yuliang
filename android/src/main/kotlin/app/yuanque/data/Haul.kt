package app.yuanque.data

/** 导出、恢复走到哪一步了。放在 App 里，转屏、切出去选文件都不断。密码不在里面。 */
sealed interface Haul {
    data object Idle : Haul
    /** 正在加密或者解密，要算一两秒。 */
    data object Busy : Haul
    /** 加密好了，等用户选存到哪。 */
    data object Packed : Haul
    data object Saved : Haul
    /** 选好了要恢复的文件，等用户填密码。 */
    data class Picked(val file: String) : Haul
    data class Back(val result: Restored) : Haul
    data class Failed(val why: Lapse, /** 文件还在，改了密码能再试。 */ val file: String? = null) : Haul
}

/** 没成的原因。 */
enum class Lapse { /** 没存成。 */ UNSAVED, /** 文件读不出来。 */ UNREAD, STRANGE, NEWER, LOCKED, /** 手机的安全存储坏了。 */ VAULT }
