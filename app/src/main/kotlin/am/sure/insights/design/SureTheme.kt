package am.sure.insights.design

import am.sure.insights.R
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.sp

val LocalPrivate = compositionLocalOf { false }
val LocalWide = compositionLocalOf { false }
val LocalDark = compositionLocalOf { false }

object Ink {
    val text @Composable get() = MaterialTheme.colorScheme.onSurface
    val muted @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
    val card @Composable get() = MaterialTheme.colorScheme.surface
    val ground @Composable get() = MaterialTheme.colorScheme.background
    val raised @Composable get() = MaterialTheme.colorScheme.surfaceVariant
    val line @Composable get() = MaterialTheme.colorScheme.outlineVariant
    val track @Composable get() = if (LocalDark.current) Color(0xff2b2b2b) else Color(0xffdde1e6)
    val comparison @Composable get() = if (LocalDark.current) Color(0xff858f9d) else Color(0xff7a8593)
    val positive @Composable get() = if (LocalDark.current) Color(0xff3fc07a) else Color(0xff2f7a45)
    val negative @Composable get() = MaterialTheme.colorScheme.error
    val chat @Composable get() = if (LocalDark.current) Color(0xff74c455) else Color(0xff2c5420)
    val onChat @Composable get() = if (LocalDark.current) Color(0xff10200b) else Color.White
    val reply @Composable get() = if (LocalDark.current) Color(0xff16210f) else Color(0xffeaf4e4)
    val accent = Color(0xff60a944)
}

@OptIn(ExperimentalTextApi::class)
private val manrope = FontFamily(
    *listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map { weight ->
        Font(R.font.manrope, weight = weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))
    }.toTypedArray()
)

fun type(size: Int, weight: FontWeight = FontWeight.Normal, tracking: Double = 0.0) = TextStyle(
    fontFamily = manrope, fontSize = size.sp, fontWeight = weight, lineHeight = (size * 1.32).sp,
    letterSpacing = tracking.sp,
)

private val fonts = Typography(
    headlineLarge = type(34, FontWeight.SemiBold, -1.1), headlineMedium = type(28, FontWeight.SemiBold, -0.8),
    headlineSmall = type(24, FontWeight.SemiBold, -0.5), titleLarge = type(20, FontWeight.Medium, -0.35),
    titleMedium = type(16, FontWeight.SemiBold), bodyLarge = type(16), bodyMedium = type(14), bodySmall = type(12),
    labelLarge = type(16, FontWeight.SemiBold), labelMedium = type(14, FontWeight.SemiBold),
    labelSmall = type(12, FontWeight.SemiBold),
)

private val light = lightColorScheme(
    primary = Color(0xff1b1d1f), onPrimary = Color.White, background = Color(0xfff3f5f7),
    surface = Color.White, surfaceVariant = Color(0xffeef1f4), onSurface = Color(0xff1b1d1f),
    onBackground = Color(0xff1b1d1f), onSurfaceVariant = Color(0xff5c6064), outlineVariant = Color(0xffeef0f2),
    error = Color(0xffc41c29), secondaryContainer = Color(0xffe7ebef), onSecondaryContainer = Color(0xff1b1d1f),
    surfaceContainer = Color.White, surfaceContainerLow = Color.White, surfaceContainerHigh = Color.White,
)

private val dark = darkColorScheme(
    primary = Color.White, onPrimary = Color.Black, background = Color.Black, surface = Color(0xff111111),
    surfaceVariant = Color(0xff222222), onSurface = Color.White, onBackground = Color.White,
    onSurfaceVariant = Color(0xffb4b4b4), outlineVariant = Color(0xff1e1e1e), error = Color(0xffef6875),
    secondaryContainer = Color(0xff303030), onSecondaryContainer = Color.White, surfaceContainer = Color(0xff111111),
    surfaceContainerLow = Color(0xff1c1c1c), surfaceContainerHigh = Color(0xff242424),
)

@Composable
fun SureTheme(isDark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalDark provides isDark) {
        MaterialTheme(colorScheme = if (isDark) dark else light, typography = fonts, content = content)
    }
}
