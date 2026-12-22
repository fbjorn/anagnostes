package cc.fbjorn.anagnostes.reader.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.material.icons.outlined.ScreenLockRotation
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.fbjorn.anagnostes.AnagnostesApp
import cc.fbjorn.anagnostes.OrientationLock
import cc.fbjorn.anagnostes.R
import cc.fbjorn.anagnostes.reader.Panel
import cc.fbjorn.anagnostes.reader.ReaderColors
import cc.fbjorn.anagnostes.reader.ReaderSession
import cc.fbjorn.anagnostes.reader.ReaderState
import cc.fbjorn.anagnostes.reader.ReaderViewModel
import cc.fbjorn.anagnostes.reader.ReadingPosition
import cc.fbjorn.anagnostes.ui.components.MessagePane
import kotlin.math.roundToInt

/** Everything drawn over Readium's navigator. */
@Composable
fun ReaderScreen(vm: ReaderViewModel, onClose: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val panel by vm.panel.collectAsStateWithLifecycle()
    val colors = settings.colors

    // Menus take their colours from the reading theme (ReaderTheme), not the system palette.
    ReaderTheme(colors) {
        BackHandler(enabled = panel != Panel.NONE) { vm.back() }

        when (val s = state) {
            ReaderState.Loading -> Box(
                Modifier.fillMaxSize().background(Color(colors.background)),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator(color = Color(colors.text).copy(alpha = 0.6f)) }

            is ReaderState.Failed -> Surface(Modifier.fillMaxSize()) {
                MessagePane(
                    icon = Icons.Outlined.ErrorOutline,
                    title = stringResource(R.string.reader_open_failed),
                    message = s.message,
                ) {
                    Button(onClick = onClose) { Text(stringResource(R.string.back)) }
                }
            }

            is ReaderState.Ready -> ReadyOverlay(vm, s.session, panel, colors, onClose)
        }
    }
}

@Composable
private fun ReadyOverlay(
    vm: ReaderViewModel,
    session: ReaderSession,
    panel: Panel,
    colors: ReaderColors,
    onClose: () -> Unit,
) {
    val position by vm.position.collectAsStateWithLifecycle()
    val pageBookmarks by vm.pageBookmarks.collectAsStateWithLifecycle()
    val countingPages by vm.countingPages.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val appSettingsStore = (context.applicationContext as AnagnostesApp).container.appSettings
    val appSettings by appSettingsStore.settings.collectAsStateWithLifecycle()

    Box(Modifier.fillMaxSize()) {
        PageStrips(position, session.outline.pageCount, countingPages, colors, bookmarked = pageBookmarks.isNotEmpty())

        // Taps outside the menu bars close the menu (the settings panel has its own scrim).
        if (panel == Panel.MENU) {
            Box(
                Modifier
                    .fillMaxSize()
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                        vm.showPanel(Panel.NONE)
                    },
            )
        }

        AnimatedVisibility(
            visible = panel == Panel.MENU,
            enter = slideInVertically { -it } + fadeIn(),
            exit = slideOutVertically { -it } + fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            MenuTopBar(
                session = session,
                onBack = onClose,
                onSearch = { vm.showPanel(Panel.SEARCH) },
                rotationLocked = appSettings.orientationLock != null,
                onToggleRotationLock = { OrientationLock.toggle(context, appSettingsStore) },
            )
        }

        AnimatedVisibility(
            visible = panel == Panel.MENU,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            MenuBottomBar(
                session = session,
                position = position,
                countingPages = countingPages,
                bookmarked = pageBookmarks.isNotEmpty(),
                onOpenContents = { vm.showPanel(Panel.CONTENTS) },
                onGoToPage = vm::goToPage,
                onBookmark = vm::toggleBookmark,
                onSettings = { vm.showPanel(Panel.SETTINGS) },
            )
        }

        if (panel == Panel.SETTINGS) {
            SettingsPanel(vm.settingsStore, onDismiss = { vm.showPanel(Panel.NONE) })
        }

        AnimatedVisibility(visible = panel == Panel.CONTENTS, enter = fadeIn(), exit = fadeOut()) {
            ContentsPanel(vm, session, position, onBack = { vm.back() })
        }

        AnimatedVisibility(visible = panel == Panel.SEARCH, enter = fadeIn(), exit = fadeOut()) {
            SearchPanel(vm, onBack = { vm.back() })
        }

        val brightnessDrag by vm.brightnessDrag.collectAsStateWithLifecycle()
        BrightnessIndicator(brightnessDrag, Modifier.align(Alignment.Center))

        val footnote by vm.footnote.collectAsStateWithLifecycle()
        footnote?.let { FootnoteSheet(it, onDismiss = vm::dismissFootnote, onOpenInBook = vm::openFootnoteInBook) }
    }
}

/** Shows the level while swiping along an edge (see BrightnessSwipeLayout), then fades out. */
@Composable
private fun BrightnessIndicator(level: Float?, modifier: Modifier) {
    // Keep the last level on screen while fading out.
    var shown by remember { mutableFloatStateOf(0f) }
    if (level != null) shown = level
    AnimatedVisibility(visible = level != null, enter = fadeIn(), exit = fadeOut(), modifier = modifier) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.85f),
            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
        ) {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (shown < 0f) Icons.Outlined.BrightnessAuto else Icons.Outlined.LightMode,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    if (shown < 0f) stringResource(R.string.reader_brightness_system)
                    else stringResource(R.string.reader_percent, (shown * 100).roundToInt()),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
    }
}

/** A small spinner next to page numbers while pages are being counted. Takes the same room when hidden, so nothing moves. */
@Composable
private fun CountingSpinner(visible: Boolean, color: Color) {
    Box(Modifier.size(10.dp)) {
        AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut()) {
            val description = stringResource(R.string.reader_counting_pages)
            CircularProgressIndicator(
                modifier = Modifier.fillMaxSize().semantics { contentDescription = description },
                color = color,
                strokeWidth = 1.5.dp,
            )
        }
    }
}

/** The X / Y page counter below the text, always visible, with a mark on bookmarked pages. */
@Composable
private fun PageStrips(
    position: ReadingPosition?,
    pageCount: Int,
    countingPages: Boolean,
    colors: ReaderColors,
    bookmarked: Boolean,
) {
    val textColor = Color(colors.text).copy(alpha = 0.55f)
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout)) {
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(28.dp).padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (bookmarked) {
                Icon(
                    Icons.Filled.Bookmark,
                    contentDescription = stringResource(R.string.reader_bookmarked),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.align(Alignment.CenterStart).size(18.dp),
                )
            }
            val page = position?.page
            if (page != null && pageCount > 0) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    // As wide as the spinner on the other side, to keep the numbers in the middle.
                    Spacer(Modifier.width(10.dp))
                    Text(
                        stringResource(R.string.reader_page_counter, page, pageCount),
                        style = MaterialTheme.typography.labelMedium,
                        color = textColor,
                    )
                    CountingSpinner(countingPages, textColor)
                }
            }
        }
    }
}

@Composable
private fun MenuTopBar(
    session: ReaderSession,
    onBack: () -> Unit,
    onSearch: () -> Unit,
    rotationLocked: Boolean,
    onToggleRotationLock: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shadowElevation = 3.dp) {
        Row(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .height(64.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
            Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                Text(session.book.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (session.book.authors.isNotBlank()) {
                    Text(
                        session.book.authors,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = onToggleRotationLock) {
                if (rotationLocked) {
                    Icon(Icons.Outlined.ScreenLockRotation, stringResource(R.string.reader_unlock_rotation), tint = MaterialTheme.colorScheme.primary)
                } else {
                    Icon(Icons.Outlined.ScreenRotation, stringResource(R.string.reader_lock_rotation))
                }
            }
            IconButton(onClick = onSearch) { Icon(Icons.Outlined.Search, stringResource(R.string.reader_search)) }
        }
    }
}

@Composable
private fun MenuBottomBar(
    session: ReaderSession,
    position: ReadingPosition?,
    countingPages: Boolean,
    bookmarked: Boolean,
    onOpenContents: () -> Unit,
    onGoToPage: (Int) -> Unit,
    onBookmark: () -> Unit,
    onSettings: () -> Unit,
) {
    val outline = session.outline
    val pageCount = outline.pageCount
    val page = position?.page ?: 1
    // While dragging the slider, show where the reader would land.
    var dragging by remember { mutableStateOf<Float?>(null) }
    val shownPage = dragging?.roundToInt() ?: page
    val shownChapter = if (dragging != null) outline.chapterAt(shownPage) else position?.chapter

    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shadowElevation = 3.dp) {
        Column(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                .padding(bottom = 4.dp),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenContents)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.AutoMirrored.Outlined.List, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    // Page counters a step quieter than the titles, still readable (~4.5:1 on the bar).
                    val pagesLeftColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                    val counted = shownChapter != null && pageCount > 0
                    // "Chapter · X pages left", then "Sub-chapter · Y pages left" on its own line.
                    TitleWithPagesLeft(
                        title = shownChapter?.entry?.title ?: stringResource(R.string.reader_contents),
                        pagesLeft = if (counted) shownChapter!!.pagesLeft else null,
                        style = MaterialTheme.typography.titleSmall,
                        pagesLeftColor = pagesLeftColor,
                    )
                    val section = shownChapter?.section
                    if (section != null && counted) {
                        TitleWithPagesLeft(
                            title = section.title,
                            pagesLeft = shownChapter!!.sectionPagesLeft,
                            style = MaterialTheme.typography.bodyMedium,
                            pagesLeftColor = pagesLeftColor,
                        )
                    }
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.reader_contents))
            }

            if (pageCount > 1) {
                Slider(
                    value = dragging ?: page.toFloat(),
                    onValueChange = { dragging = it },
                    onValueChangeFinished = {
                        dragging?.let { onGoToPage(it.roundToInt()) }
                        dragging = null
                    },
                    valueRange = 1f..pageCount.toFloat(),
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            // Bookmark at the bottom left, text settings at the bottom right, position in between.
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBookmark) {
                    if (bookmarked) {
                        Icon(Icons.Filled.Bookmark, stringResource(R.string.reader_remove_bookmark), tint = MaterialTheme.colorScheme.primary)
                    } else {
                        Icon(Icons.Outlined.BookmarkBorder, stringResource(R.string.reader_add_bookmark))
                    }
                }
                Row(
                    Modifier.weight(1f).padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            stringResource(R.string.reader_page_of, shownPage, pageCount),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        CountingSpinner(countingPages, MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    val percent = if (pageCount > 0) (shownPage * 100f / pageCount).roundToInt() else 0
                    Text(
                        stringResource(R.string.reader_percent, percent),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onSettings) { Icon(Icons.Outlined.FormatSize, stringResource(R.string.reader_settings)) }
            }
        }
    }
}

/** A title cut short when too long, followed by the pages left in it, which always stay visible. */
@Composable
private fun TitleWithPagesLeft(title: String, pagesLeft: Int?, style: TextStyle, pagesLeftColor: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            title,
            style = style,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (pagesLeft != null) {
            Text(
                " · " + pluralStringResource(R.plurals.reader_pages_left, pagesLeft, pagesLeft),
                style = MaterialTheme.typography.bodySmall,
                color = pagesLeftColor,
                maxLines = 1,
            )
        }
    }
}
