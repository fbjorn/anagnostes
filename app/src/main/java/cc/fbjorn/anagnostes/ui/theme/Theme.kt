package cc.fbjorn.anagnostes.ui.theme

import android.content.res.AssetManager
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight

// "Paper and ink": warm paper surfaces with near-black ink as the accent, the same in both themes rather than colors
// taken from the wallpaper. The reader has its own theme (reader/ui/ReaderTheme.kt).

private val PaperColors = lightColorScheme(
    primary = Color(0xFF2B2620),
    onPrimary = Color(0xFFF6EFE3),
    primaryContainer = Color(0xFFE2D8C8),
    onPrimaryContainer = Color(0xFF1C1714),
    inversePrimary = Color(0xFFECE0D2),
    secondary = Color(0xFF5E5750),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE6DDD0),
    onSecondaryContainer = Color(0xFF221D18),
    tertiary = Color(0xFF52643F),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFD5E8BE),
    onTertiaryContainer = Color(0xFF121F04),
    background = Color(0xFFF6EFE3),
    onBackground = Color(0xFF2E2219),
    surface = Color(0xFFF6EFE3),
    onSurface = Color(0xFF2E2219),
    surfaceVariant = Color(0xFFE7DCCA),
    onSurfaceVariant = Color(0xFF6E5A48),
    surfaceTint = Color(0xFF2B2620),
    inverseSurface = Color(0xFF2B2620),
    inverseOnSurface = Color(0xFFF6EFE3),
    outline = Color(0xFF8C7A68),
    outlineVariant = Color(0xFFD6C8B5),
    surfaceBright = Color(0xFFFBF6EE),
    surfaceDim = Color(0xFFE3D8C7),
    surfaceContainerLowest = Color(0xFFFFFBF5),
    surfaceContainerLow = Color(0xFFF2EADD),
    surfaceContainer = Color(0xFFEDE3D3),
    surfaceContainerHigh = Color(0xFFE8DDCB),
    surfaceContainerHighest = Color(0xFFE2D5C1),
)

private val InkColors = darkColorScheme(
    primary = Color(0xFFECE0D2),
    onPrimary = Color(0xFF1C1714),
    primaryContainer = Color(0xFF4A4038),
    onPrimaryContainer = Color(0xFFF6EBDD),
    inversePrimary = Color(0xFF2B2620),
    secondary = Color(0xFFCFC5B8),
    onSecondary = Color(0xFF2E2821),
    secondaryContainer = Color(0xFF433B34),
    onSecondaryContainer = Color(0xFFEDE3D6),
    tertiary = Color(0xFFB8CD9F),
    onTertiary = Color(0xFF253514),
    tertiaryContainer = Color(0xFF3B4C29),
    onTertiaryContainer = Color(0xFFD4E9BA),
    background = Color(0xFF1C1714),
    onBackground = Color(0xFFECE0D2),
    surface = Color(0xFF1C1714),
    onSurface = Color(0xFFECE0D2),
    surfaceVariant = Color(0xFF3D342D),
    onSurfaceVariant = Color(0xFFC9B8A6),
    surfaceTint = Color(0xFFECE0D2),
    inverseSurface = Color(0xFFECE0D2),
    inverseOnSurface = Color(0xFF2E2219),
    outline = Color(0xFF9C8B7A),
    outlineVariant = Color(0xFF4F443A),
    surfaceBright = Color(0xFF433932),
    surfaceDim = Color(0xFF1C1714),
    surfaceContainerLowest = Color(0xFF161210),
    surfaceContainerLow = Color(0xFF241E1A),
    surfaceContainer = Color(0xFF28211C),
    surfaceContainerHigh = Color(0xFF332B25),
    surfaceContainerHighest = Color(0xFF3E352E),
)

/** Literata from the reader's bundled fonts (assets/fonts/literata), one instance per weight used. */
@OptIn(ExperimentalTextApi::class)
private fun literata(assets: AssetManager): FontFamily = FontFamily(
    listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map { weight ->
        Font(
            path = "fonts/literata/Literata-Variable.ttf",
            assetManager = assets,
            weight = weight,
            variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
        )
    },
)

private val LocalBookFont = staticCompositionLocalOf<FontFamily> { FontFamily.Serif }

/** Book face: titles of screens, dialogs and books. Body text and controls stay sans. */
val BookFont: FontFamily
    @Composable @ReadOnlyComposable get() = LocalBookFont.current

private fun TextStyle.book(font: FontFamily) = copy(fontFamily = font, fontWeight = FontWeight.Medium)

private fun appTypography(font: FontFamily) = Typography().run {
    copy(
        displayLarge = displayLarge.book(font),
        displayMedium = displayMedium.book(font),
        displaySmall = displaySmall.book(font),
        headlineLarge = headlineLarge.book(font),
        headlineMedium = headlineMedium.book(font),
        headlineSmall = headlineSmall.book(font),
        titleLarge = titleLarge.book(font),
    )
}

@Composable
fun AnagnostesTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val assets = LocalContext.current.assets
    val bookFont = remember(assets) { literata(assets) }
    val typography = remember(bookFont) { appTypography(bookFont) }
    CompositionLocalProvider(LocalBookFont provides bookFont) {
        MaterialTheme(
            colorScheme = if (darkTheme) InkColors else PaperColors,
            typography = typography,
            content = content,
        )
    }
}
