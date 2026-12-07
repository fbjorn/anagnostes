package cc.fbjorn.anagnostes

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.content.IntentCompat
import cc.fbjorn.anagnostes.ui.AnagnostesRoot
import cc.fbjorn.anagnostes.ui.theme.AnagnostesTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Not on recreation: the intent was already handled.
        if (savedInstanceState == null) handleIncomingBooks(intent)
        setContent {
            AnagnostesTheme {
                AnagnostesRoot()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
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
}
