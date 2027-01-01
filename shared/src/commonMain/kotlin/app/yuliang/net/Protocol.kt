package app.yuliang.net

import app.yuliang.model.Reading
import kotlinx.serialization.Serializable

/** 电脑推给后端的内容：只有数字，没有登录令牌、会话内容或文件路径。 */
@Serializable
data class PushRequest(val readings: List<Reading>)

@Serializable
data class PushResponse(val accepted: Int)
