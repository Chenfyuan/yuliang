package app.yuanque

import app.yuanque.data.Guess
import app.yuliang.model.Provider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 粘贴的 Key 像是哪家的。只有开头独一份的才算认准。 */
class GuessTest {
    private val hex = "0123456789abcdef0123456789abcdef"

    @Test fun sure() {
        val some = mapOf(
            "github_pat_11ABCDEFG0123456789_abcdef" to Provider.COPILOT, "sk-or-v1-$hex$hex" to Provider.OPENROUTER, "sk-kimi-AbCdEf0123456789" to Provider.KIMI_CODE, "sk-cp-AbCdEf0123456789" to Provider.MINIMAX,
            "tp-AbCdEf0123456789" to Provider.MIMO, "sk-nano-mgmt-AbCdEf0123456789" to Provider.NANO_GPT, "vck_AbCdEf0123456789" to Provider.VERCEL, "fc-$hex" to Provider.FIRECRAWL,
        )
        for ((key, provider) in some) Guess.of("  $key\n")!!.let { assertEquals(key to listOf(provider), it.key to it.some); assertTrue(it.sure) }
    }

    /** 很多家都是 sk- 开头，不替用户定，只排个先后。 */
    @Test fun unsure() {
        fun of(key: String) = Guess.of(key)!!.also { assertTrue(!it.sure) }.some
        assertEquals(Provider.DEEPSEEK, of("sk-$hex").first())
        assertEquals(Provider.SILICONFLOW, of("sk-" + "abcdefghijkl".repeat(4)).first())
        assertEquals(Provider.MOONSHOT, of("sk-" + "abcDEF012345".repeat(4)).first())
        assertEquals(4, of("sk-AbC_0123456789012345").size)
        assertEquals(listOf(Provider.GLM, Provider.OLLAMA), of("$hex.AbCdEf0123456789"))
        assertEquals(listOf(Provider.PPIO, Provider.NOVITA), of("sk_0123456789abcdefghijklmn"))
        assertEquals(emptyList<Provider>(), of("AbCdEf0123456789AbCdEf0123456789"))
    }

    /** 连着变量名一起复制的，变量名说明了是哪家。 */
    @Test fun withName() {
        Guess.of("export DEEPSEEK_API_KEY=\"sk-$hex\"")!!.let { assertEquals("sk-$hex" to listOf(Provider.DEEPSEEK), it.key to it.some); assertTrue(it.sure) }
        Guess.of("MOONSHOT_API_KEY: sk-$hex")!!.let { assertEquals("sk-$hex" to true, it.key to it.sure) }
        // 两家的名字都在，就不当真
        assertTrue(!Guess.of("# deepseek or moonshot\nKEY=sk-$hex")!!.sure)
    }

    @Test fun neither() {
        assertEquals("Anthropic", Guess.of("sk-ant-api03-AbCdEf0123456789")!!.other)
        assertEquals("OpenAI", Guess.of("sk-proj-AbCdEf0123456789")!!.other)
        for (text in listOf("", "你好，明天见", "https://openrouter.ai/keys", "short", "x".repeat(5000))) assertNull(text, Guess.of(text))
    }
}
