package cc.fbjorn.anagnostes

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import cc.fbjorn.anagnostes.ui.AnagnostesRoot
import cc.fbjorn.anagnostes.ui.theme.AnagnostesTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            AnagnostesTheme {
                AnagnostesRoot()
            }
        }
    }
}
