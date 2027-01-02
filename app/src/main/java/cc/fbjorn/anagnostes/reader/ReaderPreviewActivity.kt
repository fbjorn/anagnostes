@file:OptIn(ExperimentalReadiumApi::class)

package cc.fbjorn.anagnostes.reader

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentContainerView
import androidx.fragment.app.commitNow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import cc.fbjorn.anagnostes.AnagnostesApp
import cc.fbjorn.anagnostes.R
import cc.fbjorn.anagnostes.reader.ui.ReaderTheme
import cc.fbjorn.anagnostes.reader.ui.SettingsPanel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.AbsoluteUrl

/**
 * Reading settings from the Settings tab: the same panel as in a book, over a made-up chapter
 * ([SampleBook]) shown by the same Readium navigator, so every change can be seen as it is made.
 */
class ReaderPreviewActivity : FragmentActivity() {

    private val container get() = (application as AnagnostesApp).container
    private val store get() = container.readerSettings

    private lateinit var root: FrameLayout
    private lateinit var navigatorContainer: FragmentContainerView
    private lateinit var pageSnapper: PageSnapper
    private lateinit var paperTexture: PaperTextureView
    private var navigator: EpubNavigatorFragment? = null
    private var publication: Publication? = null

    /** The panel can be closed to see the whole page; a tap on the text or the button brings it back. */
    private val panelShown = MutableStateFlow(true)

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        // The navigator fragment can't be restored by the system: it needs the opened publication.
        super.onCreate(null)

        root = FrameLayout(this)
        navigatorContainer = FragmentContainerView(this).apply { id = R.id.reader_navigator }
        pageSnapper = PageSnapper(navigatorContainer) { PageSnapper.isPaged(navigator, publication) }
        paperTexture = PaperTextureView(this).apply { visibility = View.GONE }
        root.addView(navigatorContainer, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        root.addView(paperTexture, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        root.addView(
            ComposeView(this).apply {
                setContent {
                    val settings by store.settings.collectAsStateWithLifecycle()
                    val shown by panelShown.collectAsStateWithLifecycle()
                    val colors = settings.colors
                    ReaderTheme(colors) {
                        BackHandler(enabled = shown) { panelShown.value = false }
                        Box(Modifier.fillMaxSize()) {
                            // The bar over the panel's scrim, so "back" can be tapped while the panel is open.
                            if (shown) {
                                SettingsPanel(store, onDismiss = { panelShown.value = false })
                            } else {
                                FloatingActionButton(
                                    onClick = { panelShown.value = true },
                                    modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(16.dp),
                                ) { Icon(Icons.Outlined.FormatSize, stringResource(R.string.reader_settings)) }
                            }
                            TopAppBar(
                                title = { Text(stringResource(R.string.settings_reading)) },
                                navigationIcon = {
                                    IconButton(onClick = ::finish) {
                                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                                    }
                                },
                                colors = TopAppBarDefaults.topAppBarColors(
                                    containerColor = Color(colors.background),
                                    titleContentColor = Color(colors.text),
                                    navigationIconContentColor = Color(colors.text),
                                ),
                            )
                        }
                    }
                }
            },
            FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT),
        )
        setContentView(root)

        // The text starts under the top bar and ends above the navigation bar.
        val topBar = (64 * resources.displayMetrics.density).toInt()
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            navigatorContainer.setPadding(bars.left, bars.top + topBar, bars.right, bars.bottom)
            insets
        }

        lifecycleScope.launch {
            val opened = container.publications.open(SampleBook.file(this@ReaderPreviewActivity)).getOrNull() ?: run {
                finish()
                return@launch
            }
            publication = opened
            createNavigator(opened)
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                store.settings.collect { settings ->
                    navigator?.submitPreferences(settings.epub)
                    root.setBackgroundColor(settings.colors.background)
                    paperTexture.visibility = if (settings.paperTexture) View.VISIBLE else View.GONE
                    val controller = WindowCompat.getInsetsController(window, window.decorView)
                    controller.isAppearanceLightStatusBars = !settings.colors.isDark
                    controller.isAppearanceLightNavigationBars = !settings.colors.isDark
                }
            }
        }
    }

    private fun createNavigator(publication: Publication) {
        supportFragmentManager.fragmentFactory = EpubNavigatorFactory(publication).createFragmentFactory(
            initialLocator = null,
            initialPreferences = store.settings.value.epub,
            listener = object : EpubNavigatorFragment.Listener {
                override fun onExternalLinkActivated(url: AbsoluteUrl) {}
            },
            configuration = EpubNavigatorFragment.Configuration {
                // Insets are handled by the container padding; fonts as in ReaderActivity.
                shouldApplyInsetsPadding = false
                addBundledFonts()
            },
        )
        supportFragmentManager.commitNow {
            setReorderingAllowed(true)
            add(R.id.reader_navigator, EpubNavigatorFragment::class.java, Bundle(), NAVIGATOR_TAG)
        }
        val nav = supportFragmentManager.findFragmentByTag(NAVIGATOR_TAG) as EpubNavigatorFragment
        nav.addInputListener(object : InputListener {
            override fun onTap(event: TapEvent): Boolean {
                panelShown.value = !panelShown.value
                return true
            }
        })
        navigator = nav
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        pageSnapper.onTouch(ev)
        return super.dispatchTouchEvent(ev)
    }

    override fun onDestroy() {
        super.onDestroy()
        publication?.close()
    }

    companion object {
        private const val NAVIGATOR_TAG = "preview_navigator"

        fun intent(context: Context): Intent = Intent(context, ReaderPreviewActivity::class.java)
    }
}
