package cc.fbjorn.anagnostes

import android.app.Activity
import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.fbjorn.anagnostes.data.ThemeMode
import cc.fbjorn.anagnostes.ui.AnagnostesRoot
import cc.fbjorn.anagnostes.ui.theme.AnagnostesTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    /** Set when the shelf was asked for (see [openShelf]), until it shows. */
    private var shelfRequested by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Not on recreation: the intent was already handled.
        if (savedInstanceState == null) handleIncomingBooks(intent)
        val appSettings = (application as AnagnostesApp).container.appSettings
        setContent {
            val settings by appSettings.settings.collectAsStateWithLifecycle()
            val dark = when (settings.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            // Bar icons follow the chosen theme, not the system's.
            DisposableEffect(dark) {
                // Same scrims as enableEdgeToEdge's defaults (seen with three-button navigation).
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                    navigationBarStyle = SystemBarStyle.auto(
                        Color.argb(0xe6, 0xF6, 0xEF, 0xE3), Color.argb(0x80, 0x1C, 0x17, 0x14),
                    ) { dark },
                )
                onDispose {}
            }
            AnagnostesTheme(darkTheme = dark) {
                AnagnostesRoot(shelfRequested, onShelfShown = { shelfRequested = false })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_SHELF, false)) shelfRequested = true
        handleIncomingBooks(intent)
    }

    /** Books shared to the app ("Share → Anagnostes") or opened with it from a file manager. */
    private fun handleIncomingBooks(intent: Intent?) {
        val uris: List<Uri> = when (intent?.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            Intent.ACTION_VIEW -> listOfNotNull(intent.data)
            else -> emptyList()
        }
        if (uris.isEmpty()) return
        importBooks(uris)
    }

    fun importBooks(uris: List<Uri>) {
        val container = (application as AnagnostesApp).container
        // App scope: the copy finishes even if the user leaves the screen. The read permission
        // granted with the intent stays valid while this activity exists, and copying starts at once.
        container.appScope.launch {
            val results = container.importer.import(uris)
            val message = container.importer.summarize(results)
            withContext(Dispatchers.Main) {
                Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show()
            }
        }
    }

    companion object {
        private const val EXTRA_SHELF = "shelf"

        /** The same intent as the launcher's: brings the app back as it was, or starts it. */
        fun launchIntent(context: Context): Intent = Intent.makeMainActivity(ComponentName(context, MainActivity::class.java))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        /** Leaves [from] for the shelf itself, not the tab or book page last seen, and closes everything above it. */
        fun openShelf(from: Activity) {
            val launch = launchIntent(from)
            val task = from.getSystemService(ActivityManager::class.java).appTasks.firstOrNull { it.taskInfo?.taskId == from.taskId }
            if (task == null || task.taskInfo?.baseIntent?.filterEquals(launch) == true) {
                from.startActivity(
                    launch.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(EXTRA_SHELF, true),
                )
                from.finish()
            } else {
                // A task not started by [launchIntent] (e.g. by the widget in older versions) would get
                // another copy of the app on every tap on the widget: replace it with a proper one.
                from.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK))
                task.finishAndRemoveTask()
            }
        }
    }
}
