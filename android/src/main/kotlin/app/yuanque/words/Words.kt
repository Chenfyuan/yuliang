package app.yuanque.words

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import app.yuliang.model.Format
import app.yuliang.words.Language
import app.yuliang.words.Word
import app.yuliang.words.Wording

/** 界面正在用的语言。各平台共用的话在 docs/words.json，安卓自己的在 android/words.json，编译时变成 W 和 A。 */
val LocalWording = staticCompositionLocalOf { Wording.ZH }

@Composable
fun say(word: Word, vararg fill: Pair<String, Any>): String = LocalWording.current.get(word, *fill)

/** 带数量的句子，英文要分单复数。 */
@Composable
fun sayCount(word: Word, n: Int): String = LocalWording.current.count(word, n)

/** 该用的语言。页面、通知、小组件和快捷设置都从这里拿。 */
fun wordingOf(context: Context): Wording = Wording.of(Language.of(Tongue.tag(context)))

/** 单独放一行时，英文的第一个字母大写；中文不变。 */
fun String.up(): String = replaceFirstChar { it.uppercaseChar() }

/** 接在半句后面时，英文的第一个字母小写；中文不变。 */
fun String.down(): String = replaceFirstChar { it.lowercaseChar() }

/** 句子里给英文名留的空格，碰上“智谱”“小米”这样的中文名就不要了：打开智谱 GLM。 */
fun String.tight(): String = replace(Regex("(?<=\\p{IsHan}) (?=\\p{IsHan})"), "")

/** 还有几天：今天、明天、3 天后。 */
fun Wording.inDays(n: Int): String = when (n) { 0 -> mid(A.DAY_TODAY); 1 -> mid(A.DAY_TOMORROW); else -> count(A.DAY_LATER, n).down() }

/** 余额怎么写。Poe 给的是点数；阶跃星辰没说是什么钱，只写数字。 */
fun Wording.amount(amount: Double, unit: String): String = when (unit) {
    "" -> Format.money(amount, "").trim()
    "points" -> this[A.POINTS, "n" to Format.grouped(amount.toLong())]
    else -> Format.money(amount, unit)
}
