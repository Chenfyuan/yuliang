// 把语言表（docs/words.json 这样的）变成 Kotlin 枚举，一条话一个名字：headline.runsOut.title 变成 HEADLINE_RUNS_OUT_TITLE。
// 用之前在模块里写好 extra["words"] = listOf(包名, 枚举名) 和 extra["wordFiles"] = files(…)。
// 表里删了哪条，用到它的代码就编译不过，不会悄悄漏掉。

val (wordsPackage, wordsName) = (extra["words"] as List<*>).map { it.toString() }
val wordFiles = extra["wordFiles"] as FileCollection
val target = layout.buildDirectory.dir("generated/words/kotlin")

tasks.register("generateWords") {
    val (pack, name) = wordsPackage to wordsName
    val sources = wordFiles
    val out = target
    inputs.files(sources).withPathSensitivity(PathSensitivity.NONE)
    inputs.property("names", "$pack.$name")
    outputs.dir(out)
    doLast {
        fun quote(text: Any?) = "\"" + text.toString().replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\\$").replace("\n", "\\n") + "\""
        fun constant(key: String) = key.split('.').joinToString("_") { part -> part.replace(Regex("([a-z0-9])([A-Z])"), "$1_$2").uppercase() }
        val entries = sources.files.flatMap { file -> (groovy.json.JsonSlurper().parse(file, "UTF-8") as Map<*, *>).entries.map { it.key.toString() to it.value as Map<*, *> } }
        entries.groupBy { it.first }.filter { it.value.size > 1 }.keys.let { check(it.isEmpty()) { "这几条写了两遍：$it" } }
        val lines = entries.map { (key, value) ->
            val en = value["en"]
            val (one, other) = if (en is Map<*, *>) en["one"] to en["other"] else null to en
            "    ${constant(key)}(${quote(key)}, ${quote(value["zh"])}, ${quote(other)}${if (one == null) "" else ", " + quote(one)}),"
        }
        val body = """
            |package $pack
            |
            |/** 由 ${sources.files.joinToString("、") { it.name }} 生成，别直接改。[one] 是英文的单数写法，没有就是空的。 */
            |enum class $name(override val key: String, override val zh: String, override val en: String, override val one: String? = null) : app.yuliang.words.Word {
        """.trimMargin()
        out.get().file("$name.kt").asFile.apply { parentFile.mkdirs() }.writeText(body + "\n" + lines.joinToString("\n") + "\n}\n")
    }
}
