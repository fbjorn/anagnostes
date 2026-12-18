package cc.fbjorn.anagnostes.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Light or dark app screens: fixed, or as the system has it. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** The orientation screens are held in while rotation is locked. */
enum class LockedOrientation { PORTRAIT, LANDSCAPE }

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    /**
     * With [ThemeMode.SYSTEM]: the reader switches to the last light reading theme when the system
     * goes light, and to the last dark one when it goes dark (day and night).
     */
    val readerFollowsSystem: Boolean = false,
    /** Books in a row on the shelf on a phone, 1..3; wider screens fit more of the same size. */
    val shelfColumns: Int = 3,
    /** Screen rotation locked to this orientation in all screens, or null to follow the device. */
    val orientationLock: LockedOrientation? = null,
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
            putInt(KEY_SHELF_COLUMNS, new.shelfColumns)
            putString(KEY_ORIENTATION_LOCK, new.orientationLock?.name)
        }
    }

    private fun load() = AppSettings(
        themeMode = prefs.getString(KEY_THEME_MODE, null)
            ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM,
        readerFollowsSystem = prefs.getBoolean(KEY_READER_FOLLOWS_SYSTEM, false),
        shelfColumns = prefs.getInt(KEY_SHELF_COLUMNS, 3).coerceIn(1, 3),
        orientationLock = prefs.getString(KEY_ORIENTATION_LOCK, null)
            ?.let { runCatching { LockedOrientation.valueOf(it) }.getOrNull() },
    )

    private companion object {
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_READER_FOLLOWS_SYSTEM = "reader_follows_system"
        const val KEY_SHELF_COLUMNS = "shelf_columns"
        const val KEY_ORIENTATION_LOCK = "orientation_lock"
    }
}
