package app.yuanque.desktop.host

import app.yuliang.model.Provider

/**
 * 后端令牌和 API Key。优先放系统密钥环（GNOME 密钥环、KDE 钱包都认），写进去后会读回来核对；
 * 系统没有密钥环或者核对不上时，退回到只有本人能读的文件，界面上要说清楚放在哪。
 */
class Secrets(private val home: Home) {
    private val cache = mutableMapOf<String, String?>()

    /** 密钥环里的名字沿用“余量”时的，升级上来的人不用重新填。 */
    companion object {
        const val SERVER = "server-token"

        fun keyOf(account: LocalAccount) = "key-${account.id}"

        private fun old(provider: Provider) = when (provider) {
            Provider.OPENROUTER -> "openrouter-key"
            Provider.DEEPSEEK -> "deepseek-key"
            else -> null
        }
    }

    fun key(account: LocalAccount): String? = get(keyOf(account)) ?: account.takeIf { it.name == null }?.let { old(it.provider) }?.let(::get)

    fun hasOldKey(provider: Provider): Boolean = old(provider)?.let(::get) != null

    fun setKey(account: LocalAccount, value: String) {
        set(keyOf(account), value)
        old(account.provider)?.takeIf { account.name == null && get(it) != null }?.let { set(it, "") }
    }

    @Synchronized
    fun get(name: String): String? = cache.getOrPut(name) { (home.read("$name.secret") ?: load(name))?.trim()?.ifEmpty { null } }

    /** 空文字表示删除。 */
    @Synchronized
    fun set(name: String, value: String) {
        val text = value.trim()
        require(text.none { it.isWhitespace() || it == '"' || it == '\\' || it == '\'' }) { "不能有空格或引号" }
        home.delete("$name.secret")
        if (text.isEmpty()) tool("clear", "app", "yuliang", "name", name)
        else if (tool("store", "--label=Yuanque $name", "app", "yuliang", "name", name, input = text)?.code != 0 || load(name)?.trim() != text) home.write("$name.secret", text)
        cache[name] = text.ifEmpty { null }
    }

    /** 有没有哪一条是存在文件里的。 */
    private val inFiles: Boolean get() = home.dir.toFile().list().orEmpty().any { it.endsWith(".secret") }

    @Volatile private var keyring = Commands.find("secret-tool") != null

    /** 看看密钥环服务在不在。没有这个服务时它会在错误输出里说，找不到那一条时什么都不说。 */
    fun look() { keyring = tool("lookup", "app", "yuliang", "name", "probe")?.err?.isBlank() == true }

    /** Key 存在系统的密钥环里，是加密的。没有密钥环时存在文件里，界面上要照实说。 */
    val encrypted: Boolean get() = keyring && !inFiles

    private fun load(name: String): String? = tool("lookup", "app", "yuliang", "name", name)?.takeIf { it.code == 0 }?.out

    // Key 经标准输入传过去，不出现在进程参数里
    private fun tool(vararg args: String, input: String? = null) = Commands.find("secret-tool")?.let { Commands.exec(listOf(it.path) + args, 15, input = input) }
}
