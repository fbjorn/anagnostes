@file:OptIn(ExperimentalReadiumApi::class, FlowPreview::class)

package cc.fbjorn.anagnostes.reader

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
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
import cc.fbjorn.anagnostes.MainActivity
import cc.fbjorn.anagnostes.R
import cc.fbjorn.anagnostes.reader.ui.ReaderScreen
import kotlinx.coroutines.Job
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filterNotNull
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
import java.io.File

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
                    bookId, c.database.books(), c.database.bookmarks(), c.database.readingSessions(), InlineHeadingsStore(c.database.inlineHeadings()),
                    c.publications, c.readerSettings, c.appScope,
                )
            }
        }
    }

    private lateinit var root: BrightnessSwipeLayout
    private lateinit var navigatorContainer: FragmentContainerView
    private lateinit var pageSnapper: PageSnapper
    /** Holds the hidden navigator that counts screen pages, laid out exactly like [navigatorContainer]. */
    private lateinit var counterContainer: FragmentContainerView
    private lateinit var paginator: ScreenPaginator
    private lateinit var paperTexture: PaperTextureView

    /** Size of the text area and text settings, which the number of screen pages depends on. */
    private val pageLayout = MutableStateFlow<PageLayout?>(null)
    private var navigator: EpubNavigatorFragment? = null
    private var locatorJob: Job? = null

    /** Whether the navigator was laid out as a two-page spread (see [wantsTwoColumns]). */
    private var twoColumns = false

    /** Whether the system is in dark mode, as last seen. */
    private var systemNight = false

    private val Configuration.isNight: Boolean
        get() = uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    /**
     * Day and night reading (Settings → Reading theme by time of day): on opening a book and when the
     * system turns dark or light, the last dark or light preset goes on. Picking another one by hand
     * in between is left alone until the next switch.
     */
    private fun followSystemNight() {
        val container = (application as AnagnostesApp).container
        if (container.appSettings.settings.value.readerFollowsSystemActive) container.readerSettings.matchDayNight(systemNight)
    }

    private val insetsController: WindowInsetsControllerCompat
        get() = WindowCompat.getInsetsController(window, window.decorView)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        // The navigator fragment can't be restored by the system: it needs the opened publication.
        // Always start from scratch; the reading position is in the view model or the database.
        super.onCreate(null)
        systemNight = resources.configuration.isNight
        followSystemNight()

        root = BrightnessSwipeLayout(this).apply {
            isGestureEnabled = {
                vm.settings.value.brightnessSwipe && vm.panel.value == Panel.NONE && vm.footnote.value == null
            }
            currentLevel = { vm.settings.value.brightness }
            onLevelChanged = vm::onBrightnessSwipe
        }
        navigatorContainer = FragmentContainerView(this).apply { id = R.id.reader_navigator }
        pageSnapper = PageSnapper(navigatorContainer) {
            PageSnapper.isPaged(navigator, (vm.state.value as? ReaderState.Ready)?.session?.publication)
        }
        // Under the real navigator and never drawn (alpha 0 rather than invisible, so its WebView
        // still lays pages out); nothing in it can be touched, focused or read out.
        counterContainer = FragmentContainerView(this).apply {
            id = R.id.reader_page_counter
            alpha = 0f
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        paginator = ScreenPaginator(this, counterContainer, ScreenPagesCache(File(cacheDir, "screen_pages")))
        root.addView(counterContainer, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        root.addView(navigatorContainer, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        // Over the text and the page counter strip, under the menus.
        paperTexture = PaperTextureView(this).apply { visibility = View.GONE }
        root.addView(paperTexture, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        root.addView(
            ComposeView(this).apply {
                setContent { ReaderScreen(vm, onClose = ::openShelf) }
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
            // Some screens (e.g. a Fold's inner display with its under-display camera) report no
            // cutout at all, so also keep clear of where the hidden status bar would be.
            val statusBar = insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.statusBars())
            val topInset = maxOf(cutout.top, statusBar.top)
            val top = if (topInset > 0) topInset + cutoutGap else 0
            navigatorContainer.setPadding(cutout.left, top, cutout.right, cutout.bottom + strip)
            counterContainer.setPadding(cutout.left, top, cutout.right, cutout.bottom + strip)
            insets
        }
        navigatorContainer.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updatePageLayout() }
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
                        updatePageLayout()
                        root.setBackgroundColor(settings.colors.background)
                        paperTexture.visibility = if (settings.paperTexture) View.VISIBLE else View.GONE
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
                launch { countScreenPages() }
                launch {
                    vm.commands.collect { command ->
                        when (command) {
                            is ReaderCommand.GoTo -> go(command)
                            is ReaderCommand.Follow -> navigator?.go(command.link, animated = false)
                            ReaderCommand.ClearHighlight -> navigator?.applyDecorations(emptyList(), group = "search")
                        }
                    }
                }
            }
        }
    }

    /** Opened again, by the widget, with a book already open: the same one just stays where it is. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getLongExtra(EXTRA_BOOK_ID, -1) == this.intent.getLongExtra(EXTRA_BOOK_ID, -1)) return
        finish()
        startActivity(intent)
    }

    /** Leaves for the shelf, whatever tab or book page the reader was opened over. */
    private fun openShelf() = MainActivity.openShelf(this)

    override fun onResume() {
        super.onResume()
        vm.onReaderShown()
    }

    override fun onPause() {
        vm.onReaderHidden()
        super.onPause()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        pageSnapper.onTouch(ev)
        return super.dispatchTouchEvent(ev)
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        vm.onUserActive()
    }

    override fun onStop() {
        super.onStop()
        vm.flushProgress()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (newConfig.isNight != systemNight) {
            systemNight = newConfig.isNight
            followSystemNight()
        }
        // The display size can change without the text area's size in pixels changing.
        updatePageLayout()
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

    /** Keeps [pageLayout] in step with the text area and settings; counting waits until they stop changing. */
    private fun updatePageLayout() {
        val c = navigatorContainer
        val width = c.width - c.paddingLeft - c.paddingRight
        val height = c.height - c.paddingTop - c.paddingBottom
        if (width <= 0 || height <= 0 || navigator == null) return
        val config = resources.configuration
        pageLayout.value = PageLayout(
            width, height, config.densityDpi, config.fontScale, twoColumns, vm.settings.value.epub,
        )
    }

    /**
     * Counts screen pages for every new layout (screen size, font, text size, margins…): from the
     * cache, or by going through the book in the hidden navigator. A change while counting restarts it.
     */
    private suspend fun countScreenPages() {
        pageLayout.filterNotNull().debounce(PAGE_LAYOUT_DEBOUNCE_MS).distinctUntilChanged().collectLatest { layout ->
            val session = (vm.state.value as? ReaderState.Ready)?.session ?: return@collectLatest
            if (layout.scroll) {
                vm.onScreenPages(null)
                return@collectLatest
            }
            vm.onScreenPages(
                paginator.count(session, vm.awaitScan(), layout, navigatorConfiguration(layout.twoColumns), vm::onCountingPages),
            )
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
            configuration = navigatorConfiguration(twoColumns),
        )
        supportFragmentManager.commitNow {
            setReorderingAllowed(true)
            add(R.id.reader_navigator, EpubNavigatorFragment::class.java, Bundle(), NAVIGATOR_TAG)
        }
        val nav = supportFragmentManager.findFragmentByTag(NAVIGATOR_TAG) as EpubNavigatorFragment
        navigator = nav

        // Edges turn pages (also arrow keys); the middle toggles the menu.
        // No animation: Readium's, inside a resource, is slow and stutters on big screens.
        nav.addInputListener(DirectionalNavigationAdapter(nav, animatedTransition = false))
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

        updatePageLayout()

        locatorJob = lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                nav.currentLocator.collect { vm.onLocatorChanged(it) }
            }
        }
    }

    private fun navigatorConfiguration(twoColumns: Boolean) = EpubNavigatorFragment.Configuration {
        // Insets are handled by the container padding.
        shouldApplyInsetsPadding = false
        if (twoColumns) readiumCssRsProperties = TWO_COLUMNS
        addBundledFonts()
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
        private const val PAGE_LAYOUT_DEBOUNCE_MS = 500L

        /**
         * Readium CSS only splits pages into columns on screens 960dp and wider, which leaves out
         * unfolded foldables; force it. Each column gets the page gutter on both sides, so the gap
         * between the two columns is twice the outer margin, as in a printed book. The margins
         * setting scales both. Changing this (or [navigatorConfiguration]) moves pages: bump
         * LAYOUT_VERSION in ScreenPages.kt.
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
