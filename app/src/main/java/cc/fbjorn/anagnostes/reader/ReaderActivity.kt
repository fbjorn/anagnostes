@file:OptIn(ExperimentalReadiumApi::class)

package cc.fbjorn.anagnostes.reader

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.ui.platform.ComposeView
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentContainerView
import androidx.fragment.app.commitNow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import cc.fbjorn.anagnostes.AnagnostesApp
import cc.fbjorn.anagnostes.R
import cc.fbjorn.anagnostes.reader.ui.ReaderScreen
import kotlinx.coroutines.launch
import org.readium.r2.navigator.Decoration
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.navigator.util.DirectionalNavigationAdapter
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.util.AbsoluteUrl

/**
 * EPUB reader: Readium's navigator fragment with a Compose overlay on top.
 *
 * The text is shown full screen (system bars hidden); tapping the middle of the page opens the
 * menu, tapping the left/right edges turns pages.
 */
class ReaderActivity : FragmentActivity() {

    private val vm: ReaderViewModel by viewModels {
        val bookId = intent.getLongExtra(EXTRA_BOOK_ID, -1)
        viewModelFactory {
            initializer {
                val c = (application as AnagnostesApp).container
                ReaderViewModel(bookId, c.database.books(), c.database.bookmarks(), c.publications, c.readerSettings, c.appScope)
            }
        }
    }

    private lateinit var root: FrameLayout
    private lateinit var navigatorContainer: FragmentContainerView
    private var navigator: EpubNavigatorFragment? = null

    private val insetsController: WindowInsetsControllerCompat
        get() = WindowCompat.getInsetsController(window, window.decorView)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        // The navigator fragment can't be restored by the system: it needs the opened publication.
        // Always start from scratch; the reading position is in the view model or the database.
        super.onCreate(null)

        root = FrameLayout(this)
        navigatorContainer = FragmentContainerView(this).apply { id = R.id.reader_navigator }
        root.addView(navigatorContainer, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        root.addView(
            ComposeView(this).apply {
                setContent { ReaderScreen(vm, onClose = ::finish) }
            },
            FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT),
        )
        setContentView(root)

        // Leave room for the chapter title above the text and the page counter below it, and keep
        // the text clear of display cutouts. The status / navigation bars are hidden while reading.
        val strip = resources.getDimensionPixelSize(R.dimen.reader_strip_height)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            navigatorContainer.setPadding(cutout.left, cutout.top + strip, cutout.right, cutout.bottom + strip)
            insets
        }
        insetsController.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    vm.state.collect { state ->
                        if (state is ReaderState.Ready && navigator == null) createNavigator(state.session)
                    }
                }
                launch {
                    vm.settings.collect { settings ->
                        navigator?.submitPreferences(settings.epub)
                        root.setBackgroundColor(settings.colors.background)
                        if (settings.keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        // Bar icons follow the reading theme, which can change from the settings panel.
                        if (vm.panel.value != Panel.NONE) showSystemBars(true)
                    }
                }
                launch {
                    vm.panel.collect { panel -> showSystemBars(panel != Panel.NONE) }
                }
                launch {
                    vm.commands.collect { command ->
                        when (command) {
                            is ReaderCommand.GoTo -> go(command)
                        }
                    }
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        vm.flushProgress()
    }

    private fun createNavigator(session: ReaderSession) {
        supportFragmentManager.fragmentFactory = session.navigatorFactory.createFragmentFactory(
            initialLocator = vm.restoreLocator,
            initialPreferences = vm.settings.value.epub,
            listener = navigatorListener,
            // Insets are handled by the container padding above.
            configuration = EpubNavigatorFragment.Configuration {
                shouldApplyInsetsPadding = false
                addBundledFonts()
            },
        )
        supportFragmentManager.commitNow {
            setReorderingAllowed(true)
            add(R.id.reader_navigator, EpubNavigatorFragment::class.java, Bundle(), NAVIGATOR_TAG)
        }
        val nav = supportFragmentManager.findFragmentByTag(NAVIGATOR_TAG) as EpubNavigatorFragment
        navigator = nav

        // Edges turn pages (also arrow keys); the middle toggles the menu.
        nav.addInputListener(DirectionalNavigationAdapter(nav, animatedTransition = true))
        nav.addInputListener(object : InputListener {
            override fun onTap(event: TapEvent): Boolean {
                val width = nav.publicationView.width
                if (vm.panel.value != Panel.NONE || event.point.x in (width * 0.25f)..(width * 0.75f)) {
                    vm.toggleMenu()
                    return true
                }
                return false
            }
        })

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                nav.currentLocator.collect { vm.onLocatorChanged(it) }
            }
        }
    }

    private fun go(command: ReaderCommand.GoTo) {
        val nav = navigator ?: return
        nav.go(command.locator, animated = false)
        lifecycleScope.launch {
            val decorations = if (command.highlight) {
                listOf(Decoration(id = "search", locator = command.locator, style = Decoration.Style.Highlight(tint = SEARCH_TINT)))
            } else emptyList()
            nav.applyDecorations(decorations, group = "search")
        }
    }

    private fun showSystemBars(show: Boolean) {
        val controller = insetsController
        if (show) {
            // The menus use a dark scheme on dark reading themes (see ReaderScreen).
            val dark = vm.settings.value.colors.isDark
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
            controller.show(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    private val navigatorListener = object : EpubNavigatorFragment.Listener {
        override fun onExternalLinkActivated(url: AbsoluteUrl) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, url.toString().toUri()))
            } catch (_: ActivityNotFoundException) {
            }
        }
    }

    companion object {
        private const val EXTRA_BOOK_ID = "book_id"
        private const val NAVIGATOR_TAG = "navigator"
        private const val SEARCH_TINT = 0xFFFFD54F.toInt()

        fun intent(context: Context, bookId: Long): Intent =
            Intent(context, ReaderActivity::class.java).putExtra(EXTRA_BOOK_ID, bookId)
    }
}
