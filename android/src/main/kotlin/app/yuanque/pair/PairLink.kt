package app.yuanque.pair

import java.net.URI
import java.net.URLDecoder

/** 电脑二维码里的内容：地址可能有几个，配对码只能用一次。[print] 是电脑自己那张证书的指纹，有了就只走加密的地址。格式见 docs/同步.md。 */
data class PairLink(val code: String, val name: String?, val at: List<String>, val print: String? = null) {
    companion object {
        private const val LETTERS = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ"

        /** 认得出是圆缺的二维码就返回，不是就返回 null。 */
        fun parse(text: String): PairLink? {
            val uri = runCatching { URI(text.trim()) }.getOrNull() ?: return null
            if (!uri.scheme.equals("yuanque", true) || !uri.host.equals("pair", true)) return null
            val query = uri.rawQuery.orEmpty().split('&').filter { '=' in it }
                .map { part -> part.substringBefore('=') to runCatching { URLDecoder.decode(part.substringAfter('='), "UTF-8") }.getOrDefault("") }
            fun all(name: String) = query.filter { it.first == name }.map { it.second.trim() }.filter { it.isNotEmpty() }
            val code = code(all("code").firstOrNull().orEmpty()) ?: return null
            val at = all("at").map { it.trimEnd('/') }.distinct().take(8)
            val name = all("name").firstOrNull()?.take(40)
            val print = query.firstOrNull { it.first == "fp" }?.second?.trim() ?: return if (at.isEmpty()) null else PairLink(code, name, at)
            // 带了指纹就不许再走没加密的地址；指纹写坏了当成认不出，不悄悄退回去
            val safe = at.filter { it.startsWith("https://", true) }
            return if (safe.isEmpty() || !Regex("[A-Za-z0-9_-]{43}").matches(print)) null else PairLink(code, name, safe, print)
        }

        /** 配对码 10 位，不含容易看错的 0、1、I、O。 */
        fun code(text: String): String? = text.uppercase().filter { it.isLetterOrDigit() }.takeIf { it.length == 10 && it.all(LETTERS::contains) }
    }
}
