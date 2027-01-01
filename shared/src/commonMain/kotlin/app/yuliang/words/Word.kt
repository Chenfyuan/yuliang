package app.yuliang.words

/** 语言表里的一条话，{花括号} 里是要填进去的。枚举由 gradle/words.gradle.kts 从 JSON 生成。 */
interface Word {
    val key: String
    val zh: String
    val en: String
    /** 英文的单数写法，没有就是空的。 */
    val one: String?
}

/** 界面用哪种语言。[tag] 是给系统控件用的语言代号。 */
enum class Language(val tag: String) {
    ZH("zh-CN"), EN("en");

    companion object {
        /** 系统的首选语言是中文就用中文，不管简体繁体；别的都用英文。[tag] 是 zh-CN、en_US.UTF-8 这样的。 */
        fun of(tag: String): Language = if (tag.startsWith("zh", ignoreCase = true)) ZH else EN
    }
}
