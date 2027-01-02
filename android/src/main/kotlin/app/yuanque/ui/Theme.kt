package app.yuanque.ui

import android.content.Context
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import app.yuanque.view.Mood

/** 设计稿里的颜色。底色和主色跟着 Material 的配色走，琥珀色和红色固定，免得壁纸把“快用完了”染没了。 */
@Immutable
data class Tones(
    val dark: Boolean,
    val page: Color,
    val card: Color,
    val nav: Color,
    val control: Color,
    val text: Color,
    val text2: Color,
    val text3: Color,
    val accent: Color,
    val onAccent: Color,
    val tonal: Color,
    val onTonal: Color,
    val divider: Color,
    val track: Color,
    val caution: Color,
    val critical: Color,
    val notice: Color,
    /** 都好好的那张大卡片、用完了的卡片的底色。 */
    val calm: Color,
    val alarm: Color,
    /** 用量图里两种工具的颜色，深浅色下都和底色分得开。 */
    val series: List<Color>,
)

private val FixedLight = lightColorScheme(
    primary = Color(0xFF36618E), onPrimary = Color.White, primaryContainer = Color(0xFFD1E4FF), onPrimaryContainer = Color(0xFF194975),
    secondary = Color(0xFF535F70), onSecondary = Color.White, secondaryContainer = Color(0xFFD7E3F8), onSecondaryContainer = Color(0xFF101C2B),
    surface = Color(0xFFF8F9FF), onSurface = Color(0xFF191C20), onSurfaceVariant = Color(0xFF43474E), outline = Color(0xFF73777F), outlineVariant = Color(0xFFC3C7CF),
    surfaceContainerLowest = Color(0xFFFDFCFF), surfaceContainerLow = Color(0xFFF1F3FA), surfaceContainer = Color(0xFFECEEF6), surfaceContainerHigh = Color(0xFFE6EAF3), surfaceContainerHighest = Color(0xFFE1E5EE),
    error = Color(0xFFBA1A1A), onError = Color.White,
)
private val FixedDark = darkColorScheme(
    primary = Color(0xFFA0CAFD), onPrimary = Color(0xFF003258), primaryContainer = Color(0xFF194975), onPrimaryContainer = Color(0xFFD1E4FF),
    secondary = Color(0xFFBBC7DB), onSecondary = Color(0xFF253140), secondaryContainer = Color(0xFF3B4858), onSecondaryContainer = Color(0xFFD7E3F8),
    surface = Color(0xFF111418), onSurface = Color(0xFFE1E2E8), onSurfaceVariant = Color(0xFFC3C7CF), outline = Color(0xFF8D9199), outlineVariant = Color(0xFF43474E),
    surfaceContainerLowest = Color(0xFF0B0E13), surfaceContainerLow = Color(0xFF191C20), surfaceContainer = Color(0xFF1F2328), surfaceContainerHigh = Color(0xFF272A2F), surfaceContainerHighest = Color(0xFF2C3138),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
)

fun schemeOf(context: Context, dark: Boolean, wallpaper: Boolean): ColorScheme = when {
    !wallpaper || Build.VERSION.SDK_INT < 31 -> if (dark) FixedDark else FixedLight
    dark -> dynamicDarkColorScheme(context)
    else -> dynamicLightColorScheme(context)
}

fun tonesOf(s: ColorScheme, dark: Boolean) = Tones(
    dark = dark,
    page = if (dark) s.surface else s.surfaceContainerLow,
    card = if (dark) s.surfaceContainer else s.surfaceContainerLowest,
    nav = if (dark) s.surfaceContainer else s.surfaceContainerHigh,
    control = s.surfaceContainerHighest,
    text = s.onSurface, text2 = s.onSurfaceVariant, text3 = s.outline,
    accent = s.primary, onAccent = s.onPrimary,
    tonal = s.secondaryContainer, onTonal = s.onSecondaryContainer,
    divider = if (dark) s.onSurfaceVariant.copy(alpha = .16f) else s.onSurfaceVariant.copy(alpha = .16f),
    track = s.onSurfaceVariant.copy(alpha = if (dark) .24f else .18f),
    caution = if (dark) Color(0xFFFFB86E) else Color(0xFF8A5100),
    critical = if (dark) Color(0xFFFFB4AB) else Color(0xFFBA1A1A),
    notice = if (dark) Color(0xFF382A14) else Color(0xFFFFEFD6),
    calm = lerp(if (dark) s.surfaceContainer else s.surfaceContainerLowest, s.primaryContainer, if (dark) .62f else .68f),
    alarm = if (dark) Color(0xFF3B2220) else Color(0xFFFFE9E6),
    series = if (dark) listOf(Color(0xFF338CED), Color(0xFFE76624), Color(0xFF2FA084), Color(0xFFB07CE0)) else listOf(Color(0xFF257DE0), Color(0xFFF47230), Color(0xFF1E8E74), Color(0xFF9A5FD0)),
)

val LocalTones = staticCompositionLocalOf { tonesOf(FixedLight, false) }
val tones: Tones @Composable get() = LocalTones.current

@Composable
fun Mood.color(): Color = when (this) { Mood.OK -> tones.accent; Mood.LOW -> tones.caution; Mood.OUT -> tones.critical }

@Composable
fun YuanqueTheme(dark: Boolean = isSystemInDarkTheme(), wallpaper: Boolean = true, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val scheme = remember(dark, wallpaper, context) { schemeOf(context, dark, wallpaper) }
    MaterialTheme(scheme) { CompositionLocalProvider(LocalTones provides remember(scheme) { tonesOf(scheme, dark) }, content = content) }
}
