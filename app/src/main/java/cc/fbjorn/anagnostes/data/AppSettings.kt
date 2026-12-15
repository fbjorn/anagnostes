package cc.fbjorn.anagnostes.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Light or dark app screens: fixed, or as the system has it. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    /**
     * With [ThemeMode.SYSTEM]: the reader switches to the last light reading theme when the system
     * goes light, and to the last dark one when it goes dark (day and night).
     */
    val readerFollowsSystem: Boolean = false,
) {
    val readerFollowsSystemActive: Boolean get() = themeMode == ThemeMode.SYSTEM && readerFollowsSystem
}

/** App-wide settings from the Settings tab, kept in shared preferences. */
class AppSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    fun update(transform: (AppSettings) -> AppSettings) {
        val new = transform(_settings.value)
        _settings.value = new
        prefs.edit {
            putString(KEY_THEME_MODE, new.themeMode.name)
            putBoolean(KEY_READER_FOLLOWS_SYSTEM, new.readerFollowsSystem)
        }
    }

    private fun load() = AppSettings(
        themeMode = prefs.getString(KEY_THEME_MODE, null)
            ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM,
        readerFollowsSystem = prefs.getBoolean(KEY_READER_FOLLOWS_SYSTEM, false),
    )

    private companion object {
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_READER_FOLLOWS_SYSTEM = "reader_follows_system"
    }
}
