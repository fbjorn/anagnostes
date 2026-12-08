package cc.fbjorn.anagnostes.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** How the shelf is shown, kept between launches. */
class ShelfPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("shelf", Context.MODE_PRIVATE)

    private val _hideFinished = MutableStateFlow(prefs.getBoolean(KEY_HIDE_FINISHED, false))
    /** Books marked as read are left off the shelf. */
    val hideFinished: StateFlow<Boolean> = _hideFinished.asStateFlow()

    fun setHideFinished(hide: Boolean) {
        _hideFinished.value = hide
        prefs.edit { putBoolean(KEY_HIDE_FINISHED, hide) }
    }

    private companion object {
        const val KEY_HIDE_FINISHED = "hide_finished"
    }
}
