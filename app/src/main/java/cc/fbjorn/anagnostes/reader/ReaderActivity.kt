@file:OptIn(ExperimentalReadiumApi::class)

package cc.fbjorn.anagnostes.reader

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.readium.r2.navigator.Decoration
import org.readium.r2.navigator.HyperlinkNavigator
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.css.ColCount
import org.readium.r2.navigator.epub.css.Length
import org.readium.r2.navigator.epub.css.RsProperties
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.navigator.util.DirectionalNavigationAdapter
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.util.AbsoluteUrl

/**
 * EPUB reader: Readium's navigator fragment with a Compose overlay on top.
 *
 * The text is shown full screen (system bars hidden); tapping the middle of the page opens the
 * menu, tapping the left/right edges turns pages, swiping up or down along them sets the brightness.
 */
class ReaderActivity : FragmentActivity() {

    private val vm: ReaderViewModel by viewModels {
        val bookId = intent.getLongExtra(EXTRA_BOOK_ID, -1)
        viewModelFactory {
            initializer {
                val c = (application as AnagnostesApp).container
                ReaderViewModel(
                    bookId, c.database.books(), c.database.bookmarks(), InlineHeadingsStore(c.database.inlineHeadings()),
                    c.publications, c.readerSettings, c.appScope,
                )
            }
        }
    }

    private lateinit var root: BrightnessSwipeLayout
    private lateinit var navigatorContainer: FragmentContainerView
    private var navigator: EpubNavigatorFragment? = null
    private var locatorJob: Job? = null

    /** Whether the navigator was laid out as a two-page spread (see [wantsTwoColumns]). */
    private var twoColumns = false

    private val insetsController: WindowInsetsControllerCompat
        get() = WindowCompat.getInsetsController(window, window.decorView)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        // The navigator fragment can't be restored by the system: it needs the opened publication.
        // Always start from scratch; the reading position is in the view model or the database.
        super.onCreate(null)

        root = BrightnessSwipeLayout(this).apply {
            isGestureEnabled = {
                vm.settings.value.brightnessSwipe && vm.panel.value == Panel.NONE && vm.footnote.value == null
            }
            currentLevel = { vm.settings.value.brightness }
            onLevelChanged = vm::onBrightnessSwipe
        }
        navigatorContainer = FragmentContainerView(this).apply { id = R.id.reader_navigator }
        root.addView(navigatorContainer, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        root.addView(
            ComposeView(this).apply {
                setContent { ReaderScreen(vm, onClose = ::finish) }
            },
            FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT),
        )
        setContentView(root)

        // Leave room for the page counter below the text, and keep the text clear of display
        // cutouts. The status / navigation bars are hidden while reading.
        val strip = resources.getDimensionPixelSize(R.dimen.reader_strip_height)
        val cutoutGap = resources.getDimensionPixelSize(R.dimen.reader_cutout_gap)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            val top = if (cutout.top > 0) cutout.top + cutoutGap else 0
            navigatorContainer.setPadding(cutout.left, top, cutout.right, cutout.bottom + strip)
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
                    combine(vm.settings, vm.brightnessDrag) { settings, drag -> drag ?: settings.brightness }
                        .distinctUntilChanged()
                        .collect(::applyBrightness)
                }
                launch {
                    vm.panel.collect { panel -> showSystemBars(panel != Panel.NONE) }
                }
                launch {
                    vm.commands.collect { command ->
                        when (command) {
                            is ReaderCommand.GoTo -> go(command)
                            is ReaderCommand.Follow -> navigator?.go(command.link, animated = false)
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

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // The column layout is fixed when the navigator is created (Readium CSS properties), so
        // rebuild it at the current position when folding/unfolding or rotating changes it.
        val session = (vm.state.value as? ReaderState.Ready)?.session ?: return
        if (navigator != null && wantsTwoColumns(newConfig) != twoColumns) {
            locatorJob?.cancel()
            navigator?.let { old -> supportFragmentManager.commitNow { remove(old) } }
            navigator = null
            createNavigator(session)
        }
    }

    /** Two pages side by side, like an open book, on large screens in landscape (e.g. an unfolded foldable). */
    private fun wantsTwoColumns(config: Configuration = resources.configuration): Boolean =
        config.orientation == Configuration.ORIENTATION_LANDSCAPE && config.smallestScreenWidthDp >= 600

    private fun createNavigator(session: ReaderSession) {
        twoColumns = wantsTwoColumns()
        supportFragmentManager.fragmentFactory = session.navigatorFactory.createFragmentFactory(
            initialLocator = vm.restoreLocator,
            initialPreferences = vm.settings.value.epub,
            listener = navigatorListener,
            // Insets are handled by the container padding above.
            configuration = EpubNavigatorFragment.Configuration {
                shouldApplyInsetsPadding = false
                if (twoColumns) readiumCssRsProperties = TWO_COLUMNS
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

        locatorJob = lifecycleScope.launch {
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

    private fun applyBrightness(level: Float) {
        window.attributes = window.attributes.apply {
            screenBrightness = if (level < 0f) WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE else level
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
        // Links inside the book: the view model shows notes in a sheet and sends anything else back
        // as ReaderCommand.Follow.
        override fun shouldFollowInternalLink(link: Link, context: HyperlinkNavigator.LinkContext?): Boolean {
            vm.onInternalLink(link, (context as? HyperlinkNavigator.FootnoteContext)?.noteContent)
            return false
        }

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

        /**
         * Readium CSS only splits pages into columns on screens 960dp and wider, which leaves out
         * unfolded foldables; force it. Each column gets the page gutter on both sides, so the gap
         * between the two columns is twice the outer margin, as in a printed book. The margins
         * setting scales both.
         */
        private val TWO_COLUMNS = RsProperties(
            colCount = ColCount.TWO,
            pageGutter = Length.Px(32.0),
            overrides = mapOf("--RS__colWidth" to "auto"),
        )

        fun intent(context: Context, bookId: Long): Intent =
            Intent(context, ReaderActivity::class.java).putExtra(EXTRA_BOOK_ID, bookId)
    }
}
