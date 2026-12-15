package cc.fbjorn.anagnostes.reader.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import cc.fbjorn.anagnostes.reader.ReaderColors

/**
 * Menus, panels and sheets over a book take their colours from the reading theme: the page's
 * background and text and shades between them, never the system's wallpaper colours, which
 * can be loud and clash with the page.
 */
@Composable
fun ReaderTheme(colors: ReaderColors, content: @Composable () -> Unit) {
    val scheme = remember(colors) { readerColorScheme(colors) }
    MaterialTheme(colorScheme = scheme, content = content)
}

private fun readerColorScheme(colors: ReaderColors): ColorScheme {
    val page = Color(colors.background)
    val ink = Color(colors.text)
    /** [t] of the way from the page colour to the text colour. */
    fun shade(t: Float) = lerp(page, ink, t)
    val base = if (colors.isDark) darkColorScheme() else lightColorScheme()
    return base.copy(
        // Monochrome accents, like ink on paper: switches, sliders and the selected option.
        primary = ink,
        onPrimary = page,
        primaryContainer = shade(0.2f),
        onPrimaryContainer = ink,
        inversePrimary = page,
        secondary = shade(0.7f),
        onSecondary = page,
        secondaryContainer = shade(0.14f),
        onSecondaryContainer = ink,
        tertiary = shade(0.7f),
        onTertiary = page,
        tertiaryContainer = shade(0.14f),
        onTertiaryContainer = ink,
        background = page,
        onBackground = ink,
        surface = page,
        onSurface = ink,
        surfaceVariant = shade(0.1f),
        onSurfaceVariant = shade(0.65f),
        surfaceTint = ink,
        surfaceBright = page,
        surfaceDim = shade(0.06f),
        surfaceContainerLowest = page,
        surfaceContainerLow = shade(0.04f),
        surfaceContainer = shade(0.06f),
        surfaceContainerHigh = shade(0.09f),
        surfaceContainerHighest = shade(0.12f),
        outline = shade(0.45f),
        outlineVariant = shade(0.2f),
        inverseSurface = ink,
        inverseOnSurface = page,
        scrim = Color.Black,
    )
}
