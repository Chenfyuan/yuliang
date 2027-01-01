package app.yuanque.pair

import java.net.URI
import java.net.URLDecoder

/** 电脑二维码里的内容：地址可能有几个，配对码只能用一次。格式见 docs/同步.md。 */
data class PairLink(val code: String, val name: String?, val at: List<String>) {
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
            return if (at.isEmpty()) null else PairLink(code, all("name").firstOrNull()?.take(40), at)
        }

        /** 手填时容易带空格、横线和小写。 */
        fun code(text: String): String? = text.uppercase().filter { it.isLetterOrDigit() }.takeIf { it.length == 10 && it.all(LETTERS::contains) }

        /** 手填的地址可以不写 http：局域网地址补 http，别的补 https。 */
        fun address(text: String): String {
            val plain = text.trim().trimEnd('/')
            if (plain.isEmpty() || "://" in plain) return plain
            val host = plain.substringBefore('/').substringBefore(':')
            val near = host == "localhost" || host.endsWith(".local") || host.endsWith(".ts.net") || Regex("""\d+(\.\d+){3}""").matches(host)
            return (if (near) "http://" else "https://") + plain
        }
    }
}
