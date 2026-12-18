package cc.fbjorn.anagnostes

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Bundle
import cc.fbjorn.anagnostes.data.AppSettingsStore
import cc.fbjorn.anagnostes.data.LockedOrientation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.WeakHashMap

/**
 * Screen rotation lock (Settings, and the reader's menu): while on, every screen of the app stays in
 * the orientation it was locked in. Android 16+ ignores this on large screens (600 dp and wider).
 */
object OrientationLock {

    /** Applies the lock to every activity as it is created, and again whenever the setting changes. */
    fun install(app: Application, store: AppSettingsStore, scope: CoroutineScope) {
        val activities = WeakHashMap<Activity, Unit>()
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                activities[activity] = Unit
                apply(activity, store.settings.value.orientationLock)
            }
            override fun onActivityDestroyed(activity: Activity) { activities.remove(activity) }
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
        })
        scope.launch(Dispatchers.Main) {
            store.settings.map { it.orientationLock }.distinctUntilChanged().collect { lock ->
                activities.keys.toList().forEach { apply(it, lock) }
            }
        }
    }

    /** Locks rotation in the orientation the screen is in now, or unlocks it. */
    fun toggle(context: Context, store: AppSettingsStore) {
        val now = current(context)
        store.update { it.copy(orientationLock = if (it.orientationLock == null) now else null) }
    }

    private fun current(context: Context): LockedOrientation =
        if (context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) LockedOrientation.LANDSCAPE
        else LockedOrientation.PORTRAIT

    private fun apply(activity: Activity, lock: LockedOrientation?) {
        activity.requestedOrientation = when {
            lock == null -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            // Already in it: keep the exact rotation, so a screen held upside down isn't flipped.
            current(activity) == lock -> ActivityInfo.SCREEN_ORIENTATION_LOCKED
            lock == LockedOrientation.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            else -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }
}
