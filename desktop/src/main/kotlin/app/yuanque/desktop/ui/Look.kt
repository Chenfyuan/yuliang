@file:OptIn(ExperimentalTextApi::class)

package app.yuanque.desktop.ui

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.yuliang.words.Wording

/** GNOME 的 Adwaita 样式，取值照设计图。 */
class Look(
    val dark: Boolean,
    val layer: Color, val side: Color, val card: Color, val cardLine: Color,
    val text: Color, val text2: Color, val text3: Color,
    val accent: Color, val caution: Color, val critical: Color,
    val control: Color, val track: Color, val divider: Color, val select: Color, val hover: Color,
    val banner: Color, val popover: Color, val edge: Color,
    /** 图表上给每个账户的颜色，按先后取。 */
    val lines: List<Color>,
) {
    /** 主按钮和打开的开关，深浅两套一样。 */
    val primary = Color(0xFF3584E4)
    val onPrimary = Color.White

    fun of(level: Level): Color = when (level) { Level.OK -> accent; Level.LOW -> caution; Level.OUT -> critical; Level.OLD -> text3 }

    companion object {
        val LIGHT = Look(
            false, Color(0xFFFAFAFB), Color(0xFFEBEBED), Color.White, Color(0x12000006), Color(0xCC000006), Color(0x94000006), Color(0x66000006),
            Color(0xFF0461BE), Color(0xFF905400), Color(0xFFC30000), Color(0x14000006), Color(0x33000006), Color(0x12000006), Color(0x14000006), Color(0x0A000006),
            Color(0xFFFFF4CE), Color.White, Color(0x1F000000),
            listOf(Color(0xFF257DE0), Color(0xFFF47230), Color(0xFF2BA287), Color(0xFF9A5FD0), Color(0xFFC99A1A), Color(0xFFD9558F)),
        )
        val DARK = Look(
            true, Color(0xFF222226), Color(0xFF2E2E32), Color(0xFF343438), Color(0x08FFFFFF), Color.White, Color(0x99FFFFFF), Color(0x66FFFFFF),
            Color(0xFF81D0FF), Color(0xFFFFC252), Color(0xFFFF938C), Color(0x1AFFFFFF), Color(0x40FFFFFF), Color(0x1AFFFFFF), Color(0x1AFFFFFF), Color(0x0FFFFFFF),
            Color(0xFF433519), Color(0xFF36363A), Color(0x1FFFFFFF),
            listOf(Color(0xFF338CED), Color(0xFFE76624), Color(0xFF26A086), Color(0xFF9D6BD6), Color(0xFFB98D1B), Color(0xFFD25A8D)),
        )
    }
}

val LocalLook = staticCompositionLocalOf { Look.LIGHT }
val LocalWords = staticCompositionLocalOf { Wording.ZH }

val look: Look @Composable get() = LocalLook.current
val words: Wording @Composable get() = LocalWords.current

@Composable
fun Themed(dark: Boolean, wording: Wording, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalLook provides if (dark) Look.DARK else Look.LIGHT, LocalWords provides wording, content = content)

private fun family(file: String) = FontFamily(listOf(400, 500, 600, 700).map { Font("fonts/$file", weight = FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it))) })

private val latin = family("Inter.ttf")
private val chinese = family("NotoSansSC.ttf")

/** 西文和数字用 Inter，中文用思源黑体，两套都带在程序里。生僻字用系统的。 */
fun styled(text: String): AnnotatedString = buildAnnotatedString {
    append(text)
    var i = 0
    while (i < text.length) {
        val from = i
        while (i < text.length && text[i].code >= 0x2E80) i++
        if (i > from) addStyle(SpanStyle(fontFamily = chinese), from, i) else i++
    }
}

fun textStyle(size: TextUnit, color: Color, weight: Int = 400, line: Float = 1.4f, align: TextAlign = TextAlign.Start) = TextStyle(
    color = color, fontSize = size, fontWeight = FontWeight(weight), fontFamily = latin, lineHeight = line.em, textAlign = align, fontFeatureSettings = "tnum",
)

@Composable
fun T(
    text: String, size: TextUnit = 14.sp, color: Color = look.text, weight: Int = 400, m: Modifier = Modifier,
    align: TextAlign = TextAlign.Start, line: Float = 1.4f, lines: Int = Int.MAX_VALUE,
) = BasicText(remember(text) { styled(text) }, m, textStyle(size, color, weight, line, align), maxLines = lines, overflow = TextOverflow.Ellipsis, softWrap = lines > 1)
