package app.yuliang.desktop

import java.nio.file.Files

/**
 * 后端令牌和 API Key。优先放系统钥匙串，写进去后会读回来核对；
 * 系统没有钥匙串或核对不上时，退回到只有本人能读的文件。
 */
class Secrets(private val home: Home) {
    enum class Name(val id: String) { SERVER("server-token"), OPENROUTER("openrouter-key"), DEEPSEEK("deepseek-key") }

    private val cache = mutableMapOf<Name, String?>()

    @Synchronized
    fun get(name: Name): String? = cache.getOrPut(name) { (fromFile(name) ?: runCatching { load(name) }.getOrNull())?.takeIf { it.isNotBlank() } }

    @Synchronized
    fun set(name: Name, value: String) {
        val text = value.trim()
        require(text.none { it.isWhitespace() || it == '"' || it == '\\' || it == '\'' }) { "不能有空格或引号" }
        Files.deleteIfExists(home.file("${name.id}.secret"))
        if (text.isEmpty()) {
            runCatching { remove(name) }
        } else if (runCatching { store(name, text); load(name) }.getOrNull() != text) {
            home.write("${name.id}.secret", text)
        }
        cache[name] = text.ifEmpty { null }
    }

    private fun fromFile(name: Name) = home.read("${name.id}.secret")

    private fun store(name: Name, value: String) {
        when (Os.current) {
            // 经标准输入传给 security，不出现在进程参数里
            Os.MAC -> Commands.exec(listOf("/usr/bin/security", "-i"), 10, input = "add-generic-password -U -a yuliang -s app.yuliang.${name.id} -w \"$value\"\n")
            Os.LINUX -> Commands.exec(listOf("secret-tool", "store", "--label=余量 ${name.id}", "app", "yuliang", "name", name.id), 10, input = value)
            Os.WINDOWS -> {
                val script = "\$s=[Console]::In.ReadLine(); ConvertTo-SecureString \$s -AsPlainText -Force | ConvertFrom-SecureString"
                val sealed = Commands.exec(listOf("powershell", "-NoProfile", "-Command", script), 20, input = value + "\n")?.takeIf { it.code == 0 }?.out?.trim()
                if (!sealed.isNullOrEmpty()) home.write("${name.id}.dpapi", sealed)
            }
        }
    }

    private fun load(name: Name): String? = when (Os.current) {
        Os.MAC -> Commands.exec(listOf("/usr/bin/security", "find-generic-password", "-a", "yuliang", "-s", "app.yuliang.${name.id}", "-w"), 10)
        Os.LINUX -> Commands.exec(listOf("secret-tool", "lookup", "app", "yuliang", "name", name.id), 10)
        Os.WINDOWS -> home.read("${name.id}.dpapi")?.let {
            val script = "\$s=[Console]::In.ReadLine() | ConvertTo-SecureString; [Runtime.InteropServices.Marshal]::PtrToStringBSTR([Runtime.InteropServices.Marshal]::SecureStringToBSTR(\$s))"
            Commands.exec(listOf("powershell", "-NoProfile", "-Command", script), 20, input = it + "\n")
        }
    }?.takeIf { it.code == 0 }?.out?.trim()

    private fun remove(name: Name) {
        when (Os.current) {
            Os.MAC -> Commands.exec(listOf("/usr/bin/security", "delete-generic-password", "-a", "yuliang", "-s", "app.yuliang.${name.id}"), 10)
            Os.LINUX -> Commands.exec(listOf("secret-tool", "clear", "app", "yuliang", "name", name.id), 10)
            Os.WINDOWS -> Files.deleteIfExists(home.file("${name.id}.dpapi"))
        }
    }
}
