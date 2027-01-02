package app.yuanque.data

import app.yuliang.model.Provider

/**
 * 粘贴一个 Key，只看它长什么样，猜是哪家的。全在手机上算，不拿去各家试：拿错的试，等于把 Key 发给了别人。
 * 只有开头独一份的才算认准了；很多家都用 sk- 开头，那种列出来让用户选。
 *
 * 开头都照官方文档：docs.github.com（github_pat_）、openrouter.ai/docs（sk-or-v1-）、kimi.com/code/docs（sk-kimi-）、
 * platform.minimax.cn/docs/token-plan（sk-cp-、sk-api-）、mimo.mi.com（tp-）、docs.nano-gpt.com（sk-nano-mgmt-）、
 * vercel.com/changelog/new-token-formats-and-secret-scanning（vck_）、docs.firecrawl.dev/authentication（fc-）。
 */
class Guess(val key: String, /** 像是哪几家的，最像的在前。空的就是认不出。 */ val some: List<Provider>, /** 认准了，就是 [some] 里那一家。 */ val sure: Boolean = false, /** 认得，但圆缺查不了的那一家。 */ val other: String? = null) {
    companion object {
        private val marks = listOf(
            "github_pat_" to Provider.COPILOT, "sk-or-" to Provider.OPENROUTER, "sk-kimi-" to Provider.KIMI_CODE, "sk-cp-" to Provider.MINIMAX, "sk-api-" to Provider.MINIMAX,
            "tp-" to Provider.MIMO, "sk-nano-" to Provider.NANO_GPT, "vck_" to Provider.VERCEL, "fc-" to Provider.FIRECRAWL,
        )
        private val others = listOf("sk-ant-" to "Anthropic", "sk-proj-" to "OpenAI", "sk-svcacct-" to "OpenAI", "xai-" to "xAI", "AIza" to "Google Gemini", "gsk_" to "Groq")

        /** 连着变量名一起复制的，变量名就说明了是哪家：DEEPSEEK_API_KEY=sk-… */
        private val names = listOf(
            "deepseek" to Provider.DEEPSEEK, "openrouter" to Provider.OPENROUTER, "moonshot" to Provider.MOONSHOT, "siliconflow" to Provider.SILICONFLOW, "stepfun" to Provider.STEPFUN, "ppio" to Provider.PPIO,
            "novita" to Provider.NOVITA, "ai_gateway" to Provider.VERCEL, "deepinfra" to Provider.DEEPINFRA, "poe_api" to Provider.POE, "apiyi" to Provider.APIYI, "firecrawl" to Provider.FIRECRAWL, "ollama" to Provider.OLLAMA,
            "minimax" to Provider.MINIMAX, "zhipu" to Provider.GLM, "bigmodel" to Provider.GLM, "zai_api" to Provider.GLM, "mimo" to Provider.MIMO, "nanogpt" to Provider.NANO_GPT, "new_api" to Provider.NEW_API,
        )

        /** [text] 是剪贴板里的字，里面没有像 Key 的就是空的。 */
        fun of(text: String): Guess? {
            if (text.length > 4000) return null
            val parts = text.split(Regex("[\\s=\"'`,;<>()]+|: ")).filter { it.isNotEmpty() }
            val key = parts.firstOrNull { p -> (marks + others).any { p.startsWith(it.first) } && p.length > 12 } ?: parts.filter { it.length >= 20 && it.all { c -> c.isLetterOrDigit() && c.code < 128 || c in "-_." } }.maxByOrNull { it.length } ?: return null
            others.firstOrNull { key.startsWith(it.first) }?.let { return Guess(key, emptyList(), other = it.second) }
            marks.firstOrNull { key.startsWith(it.first) }?.let { return Guess(key, listOf(it.second), sure = true) }
            val rest = text.replace(key, "").lowercase()
            names.filter { it.first in rest }.map { it.second }.distinct().singleOrNull()?.let { return Guess(key, listOf(it), sure = true) }
            return Guess(key, like(key))
        }

        /** 样子差不多的几家。按长短和用到的字排个先后，猜错了也只是多看一眼。 */
        private fun like(key: String): List<Provider> {
            val body = key.removePrefix("sk-")
            return when {
                key.startsWith("sk_") -> listOf(Provider.PPIO, Provider.NOVITA)
                key.startsWith("sk-") -> listOf(Provider.DEEPSEEK, Provider.MOONSHOT, Provider.SILICONFLOW, Provider.NEW_API).sortedByDescending {
                    when (it) {
                        Provider.DEEPSEEK -> body.length == 32 && body.all { c -> c in "0123456789abcdef" }
                        Provider.SILICONFLOW -> body.length == 48 && body.all { c -> c in 'a'..'z' }
                        Provider.MOONSHOT -> body.length == 48 && body.any { c -> c in 'A'..'Z' }
                        else -> false
                    }
                }
                // 智谱和 Ollama 都是中间一个点
                Regex("[0-9a-f]{32}\\.[A-Za-z0-9_-]{10,}").matches(key) -> if (key.substringAfter('.').length == 16) listOf(Provider.GLM, Provider.OLLAMA) else listOf(Provider.OLLAMA, Provider.GLM)
                else -> emptyList()
            }
        }
    }
}
