package app.yuanque.words

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import app.yuliang.words.W
import app.yuliang.words.Word
import java.util.Locale

/**
 * 用哪种语言。安卓 13 起系统自己有“单个 App 的语言”，就存在系统那里，两边改的是同一个；
 * 更早的系统存在圆缺自己这里。没选过就跟随系统：首选语言是中文（不管简繁）用简体中文，别的都用英文。
 */
enum class Tongue(val title: Word, internal val tag: String) {
    SYSTEM(W.SETTINGS_LANGUAGE_SYSTEM, ""),
    CHINESE(W.SETTINGS_LANGUAGE_ZH, "zh-Hans-CN"),
    ENGLISH(W.SETTINGS_LANGUAGE_EN, "en");

    companion object {
        private fun saved(context: Context) = context.getSharedPreferences("language", Context.MODE_PRIVATE)

        fun chosen(context: Context): Tongue {
            val tag = if (Build.VERSION.SDK_INT >= 33) context.getSystemService(LocaleManager::class.java).applicationLocales.toLanguageTags() else saved(context).getString("tag", "").orEmpty()
            return if (tag.isEmpty()) SYSTEM else if (isChinese(tag)) CHINESE else ENGLISH
        }

        /** 返回要不要自己重开页面：安卓 13 起系统会替我们重开。 */
        fun choose(context: Context, tongue: Tongue): Boolean {
            if (Build.VERSION.SDK_INT >= 33) {
                context.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(tongue.tag)
                return false
            }
            saved(context).edit().putString("tag", tongue.tag).apply()
            return true
        }

        fun tag(context: Context): String {
            val tongue = chosen(context)
            return if (tongue != SYSTEM) tongue.tag else if (isChinese(system(context).toLanguageTag())) CHINESE.tag else ENGLISH.tag
        }

        /** 系统控件里的字、读屏的发音和汉字的写法也跟着同一种语言。 */
        fun wrap(context: Context): Context =
            context.createConfigurationContext(Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag(tag(context))) })

        private fun system(context: Context): Locale =
            if (Build.VERSION.SDK_INT >= 33) context.getSystemService(LocaleManager::class.java).systemLocales[0] else Resources.getSystem().configuration.locales[0]

        private fun isChinese(tag: String) = tag.startsWith("zh", true)
    }
}
