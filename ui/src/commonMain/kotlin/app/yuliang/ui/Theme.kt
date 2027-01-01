package app.yuliang.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import app.yuliang.ui.res.Res
import app.yuliang.ui.res.geist
import org.jetbrains.compose.resources.Font

/** 素线：只有黑白灰，唯一的颜色留给“快用完了”。 */
@Immutable
data class Palette(
    val paper: Color,
    val ink: Color,
    val mute: Color,
    val line: Color,
    val tick: Color,
    val press: Color,
    val alert: Color,
    val dark: Boolean,
)

val LightPalette = Palette(Color.White, Color(0xFF09090B), Color(0xFF6B6B74), Color(0xFFE4E4E7), Color(0xFFDCDCE0), Color(0xFFF1F1F3), Color(0xFFD9381E), false)
val DarkPalette = Palette(Color(0xFF0B0B0D), Color(0xFFFAFAFA), Color(0xFF93939D), Color(0xFF232327), Color(0xFF303036), Color(0xFF1A1A1E), Color(0xFFFF6A4D), true)

val LocalPalette = staticCompositionLocalOf { LightPalette }
internal val LocalGeist = staticCompositionLocalOf<FontFamily> { FontFamily.Default }

/** 桌面端的字体回退不认字重，中文要点名用系统里的黑体；安卓返回 null，用系统默认。 */
internal expect val cjkFamily: FontFamily?

val palette: Palette
    @Composable get() = LocalPalette.current

@Composable
fun YuliangTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val geist = FontFamily(
        listOf(400, 500, 600).map { w ->
            Font(Res.font.geist, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
        },
    )
    CompositionLocalProvider(
        LocalPalette provides if (dark) DarkPalette else LightPalette,
        LocalGeist provides geist,
        content = content,
    )
}

@Composable
fun Txt(
    text: String,
    size: TextUnit,
    modifier: Modifier = Modifier,
    color: Color = palette.ink,
    weight: Int = 400,
    tracking: Float = 0f,
    line: Float = 1.4f,
    align: TextAlign = TextAlign.Start,
    maxLines: Int = Int.MAX_VALUE,
) {
    val styled = remember(text) {
        buildAnnotatedString {
            append(text)
            val family = cjkFamily ?: return@buildAnnotatedString
            var i = 0
            while (i < text.length) {
                val from = i
                while (i < text.length && text[i].code >= 0x2E80) i++
                if (i > from) addStyle(SpanStyle(fontFamily = family), from, i) else i++
            }
        }
    }
    BasicText(
        styled,
        modifier,
        TextStyle(
            color = color,
            fontSize = size,
            fontWeight = FontWeight(weight),
            fontFamily = LocalGeist.current,
            letterSpacing = tracking.em,
            lineHeight = line.em,
            textAlign = align,
            fontFeatureSettings = "tnum",
        ),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}
