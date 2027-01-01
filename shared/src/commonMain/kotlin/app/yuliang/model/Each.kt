package app.yuliang.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder

/**
 * 逐条认的列表：别的设备可能比这边新，认不出的服务、窗口、来源只跳过那一条，不让整批失败。
 * 整个就不是列表时照样报错。
 */
open class EachSerializer<T>(private val item: KSerializer<T>) : KSerializer<List<T>> {
    private val all = ListSerializer(item)
    override val descriptor = all.descriptor

    override fun serialize(encoder: Encoder, value: List<T>) = all.serialize(encoder, value)

    override fun deserialize(decoder: Decoder): List<T> {
        if (decoder !is JsonDecoder) return all.deserialize(decoder)
        val items = decoder.decodeJsonElement() as? JsonArray ?: throw SerializationException("应该是一个列表")
        return items.mapNotNull { runCatching { decoder.json.decodeFromJsonElement(item, it) }.getOrNull() }
    }
}
