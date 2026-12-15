@file:OptIn(ExperimentalReadiumApi::class)

package cc.fbjorn.anagnostes.reader

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.epub.EpubPreferencesSerializer
import org.readium.r2.navigator.preferences.Color
import org.readium.r2.navigator.preferences.Theme
import org.readium.r2.shared.ExperimentalReadiumApi

/** Reader settings shared by every book. */
data class ReaderSettings(
    /** Everything Readium renders: fonts, colours, margins, pagination… */
    val epub: EpubPreferences = EpubPreferences(),
    val keepScreenOn: Boolean = false,
    /** Vertical swipes along the left/right edge change [brightness]. */
    val brightnessSwipe: Boolean = true,
    /** Screen brightness while reading, 0..1, or [BrightnessSwipeLayout.SYSTEM] to leave it to the system. */
    val brightness: Float = BrightnessSwipeLayout.SYSTEM,
    /** A faint paper-like grain over the page, whatever the colours ([PaperTextureView]). */
    val paperTexture: Boolean = false,
    /** The light and the dark preset last chosen, to switch back to between day and night. */
    val lastLight: ReaderColors = ReaderColors.LIGHT,
    val lastDark: ReaderColors = ReaderColors.DARK,
) {
    val colors: ReaderColors get() = ReaderColors.of(epub)
}

/** Colour presets offered in the settings panel. Dark presets use Readium's dark theme (image filters etc.). */
enum class ReaderColors(val theme: Theme, val background: Int, val text: Int) {
    LIGHT(Theme.LIGHT, 0xFFFFFFFF.toInt(), 0xFF1B1B1B.toInt()),
    SEPIA(Theme.SEPIA, 0xFFF4ECD8.toInt(), 0xFF3B2F20.toInt()),
    PAPER(Theme.LIGHT, 0xFFE9E6DF.toInt(), 0xFF2A2A2A.toInt()),
    DUSK(Theme.DARK, 0xFF3A3A3C.toInt(), 0xFFE4E4E4.toInt()),
    DARK(Theme.DARK, 0xFF1C1C1E.toInt(), 0xFFD6D6D6.toInt()),
    BLACK(Theme.DARK, 0xFF000000.toInt(), 0xFFB4B4B4.toInt());

    val isDark: Boolean get() = theme == Theme.DARK

    fun applyTo(prefs: EpubPreferences): EpubPreferences =
        prefs.copy(theme = theme, backgroundColor = Color(background), textColor = Color(text))

    companion object {
        fun of(prefs: EpubPreferences): ReaderColors =
            entries.firstOrNull { it.background == prefs.backgroundColor?.int }
                ?: when (prefs.theme) {
                    Theme.DARK -> DARK
                    Theme.SEPIA -> SEPIA
                    else -> LIGHT
                }
    }
}

/** Persists [ReaderSettings] in shared preferences; Readium preferences are kept as their own JSON. */
class ReaderSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("reader_settings", Context.MODE_PRIVATE)
    private val serializer = EpubPreferencesSerializer()

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<ReaderSettings> = _settings.asStateFlow()

    fun update(transform: (ReaderSettings) -> ReaderSettings) {
        val new = transform(_settings.value).let { s ->
            // Whatever preset is on now is the one to come back to at this time of day.
            val c = s.colors
            if (c.isDark) s.copy(lastDark = c) else s.copy(lastLight = c)
        }
        _settings.value = new
        prefs.edit {
            putString(KEY_EPUB, serializer.serialize(new.epub))
            putBoolean(KEY_KEEP_SCREEN_ON, new.keepScreenOn)
            putBoolean(KEY_BRIGHTNESS_SWIPE, new.brightnessSwipe)
            putFloat(KEY_BRIGHTNESS, new.brightness)
            putBoolean(KEY_PAPER_TEXTURE, new.paperTexture)
            putString(KEY_LAST_LIGHT, new.lastLight.name)
            putString(KEY_LAST_DARK, new.lastDark.name)
        }
    }

    fun reset() = update { ReaderSettings() }

    /** Puts on the last light or dark preset ([ReaderSettings.lastLight], [ReaderSettings.lastDark]) unless one is on already. */
    fun matchDayNight(dark: Boolean) {
        val current = _settings.value
        if (current.colors.isDark == dark) return
        val target = if (dark) current.lastDark else current.lastLight
        update { it.copy(epub = target.applyTo(it.epub)) }
    }

    private fun load(): ReaderSettings {
        val epub = prefs.getString(KEY_EPUB, null)
            ?.let { runCatching { serializer.deserialize(it) }.getOrNull() }
            ?: EpubPreferences()
        return ReaderSettings(
            epub = epub,
            keepScreenOn = prefs.getBoolean(KEY_KEEP_SCREEN_ON, false),
            brightnessSwipe = prefs.getBoolean(KEY_BRIGHTNESS_SWIPE, true),
            brightness = prefs.getFloat(KEY_BRIGHTNESS, BrightnessSwipeLayout.SYSTEM),
            paperTexture = prefs.getBoolean(KEY_PAPER_TEXTURE, false),
            lastLight = colorsOf(prefs.getString(KEY_LAST_LIGHT, null))?.takeIf { !it.isDark } ?: ReaderColors.LIGHT,
            lastDark = colorsOf(prefs.getString(KEY_LAST_DARK, null))?.takeIf { it.isDark } ?: ReaderColors.DARK,
        ).let { s ->
            // The preset in use is the last one of its kind (also for settings saved before these were kept).
            val c = s.colors
            if (c.isDark) s.copy(lastDark = c) else s.copy(lastLight = c)
        }
    }

    private fun colorsOf(name: String?): ReaderColors? = name?.let { runCatching { ReaderColors.valueOf(it) }.getOrNull() }

    private companion object {
        const val KEY_EPUB = "epub_preferences"
        const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
        const val KEY_BRIGHTNESS_SWIPE = "brightness_swipe"
        const val KEY_BRIGHTNESS = "brightness"
        const val KEY_PAPER_TEXTURE = "paper_texture"
        const val KEY_LAST_LIGHT = "last_light_colors"
        const val KEY_LAST_DARK = "last_dark_colors"
    }
}
