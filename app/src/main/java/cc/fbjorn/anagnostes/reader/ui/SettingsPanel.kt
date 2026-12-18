@file:OptIn(ExperimentalReadiumApi::class)

package cc.fbjorn.anagnostes.reader.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.animation.core.animate
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.DraggableState
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.TextDecrease
import androidx.compose.material.icons.outlined.TextIncrease
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily as ComposeFontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign as ComposeTextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.fbjorn.anagnostes.R
import cc.fbjorn.anagnostes.reader.BundledFont
import cc.fbjorn.anagnostes.reader.ReaderColors
import cc.fbjorn.anagnostes.reader.ReaderSettingsStore
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.preferences.FontFamily
import org.readium.r2.navigator.preferences.TextAlign
import org.readium.r2.shared.ExperimentalReadiumApi
import kotlin.math.roundToInt

/** Font choices with their labels; null = the book's own font. */
@Composable
private fun fontChoices(): List<Pair<FontFamily?, String>> = listOf(
    null to stringResource(R.string.reader_font_original),
    BundledFont.LITERATA.family to "Literata",
    BundledFont.PT_SERIF.family to "PT Serif",
    BundledFont.CHARIS_SIL.family to "Charis SIL",
    BundledFont.PT_SANS.family to "PT Sans",
    FontFamily.SERIF to stringResource(R.string.reader_font_serif),
    FontFamily.SANS_SERIF to stringResource(R.string.reader_font_sans),
    FontFamily.MONOSPACE to stringResource(R.string.reader_font_mono),
    FontFamily.OPEN_DYSLEXIC to stringResource(R.string.reader_font_dyslexic),
)

/** Compose font to draw a chip label in its own typeface. */
@Composable
private fun FontFamily?.preview(): ComposeFontFamily? {
    val assets = LocalContext.current.assets
    return remember(this) {
        BundledFont.of(this)?.let { ComposeFontFamily(Font(it.previewPath, assets)) }
            ?: when (this) {
                FontFamily.SERIF -> ComposeFontFamily.Serif
                FontFamily.SANS_SERIF -> ComposeFontFamily.SansSerif
                FontFamily.MONOSPACE -> ComposeFontFamily.Monospace
                else -> null
            }
    }
}

private val COLOR_NAMES = mapOf(
    ReaderColors.LIGHT to R.string.reader_theme_light,
    ReaderColors.SEPIA to R.string.reader_theme_sepia,
    ReaderColors.PAPER to R.string.reader_theme_paper,
    ReaderColors.DUSK to R.string.reader_theme_dusk,
    ReaderColors.DARK to R.string.reader_theme_dark,
    ReaderColors.BLACK to R.string.reader_theme_black,
)

/**
 * Appearance settings over the bottom of the page, leaving the text above visible so changes can
 * be seen as they are made. Settings apply to every book.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsPanel(store: ReaderSettingsStore, onDismiss: () -> Unit) {
    val settings by store.settings.collectAsStateWithLifecycle()
    val prefs = settings.epub

    fun edit(transform: (EpubPreferences) -> EpubPreferences) = store.update { it.copy(epub = transform(it.epub)) }

    // Readium ignores these unless the publisher's styles are off, so changing one turns them off.
    fun editStyle(transform: (EpubPreferences) -> EpubPreferences) = edit { transform(it).copy(publisherStyles = false) }

    val drag = rememberSheetDrag(onDismiss)

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val maxPanelHeight = maxHeight * 0.6f
        // Transparent scrim: tapping the page closes the panel.
        Box(
            Modifier
                .fillMaxSize()
                .clickable(interactionSource = null, indication = null, onClick = onDismiss),
        )
        Surface(
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shadowElevation = 8.dp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .then(drag.modifier)
                // Swallow taps on the panel background so they don't reach the scrim.
                .clickable(interactionSource = null, indication = null) {},
        ) {
            Column(
                Modifier
                    .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                    .heightIn(max = maxPanelHeight),
            ) {
                BottomSheetDefaults.DragHandle(Modifier.align(Alignment.CenterHorizontally))
                Column(
                    Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    // Colours
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        val selected = settings.colors
                        ReaderColors.entries.forEach { c ->
                            ColorSwatch(c, selected = c == selected, label = stringResource(COLOR_NAMES.getValue(c))) {
                                edit { c.applyTo(it) }
                            }
                        }
                    }
                    SwitchSetting(
                        label = stringResource(R.string.reader_paper_texture),
                        description = stringResource(R.string.reader_paper_texture_hint),
                        checked = settings.paperTexture,
                        onChange = { v -> store.update { it.copy(paperTexture = v) } },
                    )

                    // Font size
                    val fontSize = prefs.fontSize ?: 1.0
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.reader_font_size), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        FilledTonalIconButton(
                            onClick = { edit { it.copy(fontSize = (fontSize - 0.1).coerceAtLeast(0.5).round(1)) } },
                            enabled = fontSize > 0.5,
                        ) { Icon(Icons.Outlined.TextDecrease, stringResource(R.string.reader_smaller)) }
                        Text(
                            stringResource(R.string.reader_percent, (fontSize * 100).roundToInt()),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.widthIn(min = 64.dp).padding(horizontal = 8.dp),
                            textAlign = ComposeTextAlign.Center,
                        )
                        FilledTonalIconButton(
                            onClick = { edit { it.copy(fontSize = (fontSize + 0.1).coerceAtMost(3.0).round(1)) } },
                            enabled = fontSize < 3.0,
                        ) { Icon(Icons.Outlined.TextIncrease, stringResource(R.string.reader_larger)) }
                    }

                    // Font family
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        fontChoices().forEach { (family, label) ->
                            FilterChip(
                                selected = prefs.fontFamily == family,
                                onClick = { edit { it.copy(fontFamily = family) } },
                                label = { Text(label, fontFamily = family.preview()) },
                            )
                        }
                    }

                    SliderSetting(
                        label = stringResource(R.string.reader_margins),
                        value = prefs.pageMargins ?: 1.0,
                        range = 0.0..4.0,
                        step = 0.25,
                        display = { "×%.2f".format(it) },
                        onChange = { v -> edit { it.copy(pageMargins = v) } },
                    )
                    SliderSetting(
                        label = stringResource(R.string.reader_line_height),
                        value = prefs.lineHeight ?: 1.2,
                        range = 1.0..2.0,
                        step = 0.1,
                        display = { "%.1f".format(it) },
                        onChange = { v -> editStyle { it.copy(lineHeight = v) } },
                    )
                    SliderSetting(
                        label = stringResource(R.string.reader_paragraph_spacing),
                        value = prefs.paragraphSpacing ?: 0.0,
                        range = 0.0..2.0,
                        step = 0.1,
                        display = { "%.1f".format(it) },
                        onChange = { v -> editStyle { it.copy(paragraphSpacing = v) } },
                    )
                    SliderSetting(
                        label = stringResource(R.string.reader_paragraph_indent),
                        value = prefs.paragraphIndent ?: 0.0,
                        range = 0.0..3.0,
                        step = 0.25,
                        display = { "%.2f".format(it) },
                        onChange = { v -> editStyle { it.copy(paragraphIndent = v) } },
                    )

                    // Alignment
                    LabeledRow(stringResource(R.string.reader_alignment)) {
                        val options = listOf(
                            null to R.string.reader_align_original,
                            TextAlign.START to R.string.reader_align_start,
                            TextAlign.JUSTIFY to R.string.reader_align_justify,
                        )
                        // Full width: by default the row is only as wide as its longest word, so a
                        // two-word label wraps inside its segment even with room to spare.
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            options.forEachIndexed { i, (align, label) ->
                                SegmentedButton(
                                    selected = prefs.textAlign == align,
                                    onClick = {
                                        if (align == null) edit { it.copy(textAlign = null) }
                                        else editStyle { it.copy(textAlign = align) }
                                    },
                                    shape = SegmentedButtonDefaults.itemShape(i, options.size),
                                ) { Text(stringResource(label)) }
                            }
                        }
                    }

                    // Paged / scrolling
                    LabeledRow(stringResource(R.string.reader_layout)) {
                        val scroll = prefs.scroll == true
                        // Full width: by default the row is only as wide as its longest word, so a
                        // two-word label wraps inside its segment even with room to spare.
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            SegmentedButton(
                                selected = !scroll,
                                onClick = { edit { it.copy(scroll = false) } },
                                shape = SegmentedButtonDefaults.itemShape(0, 2),
                            ) { Text(stringResource(R.string.reader_layout_paged)) }
                            SegmentedButton(
                                selected = scroll,
                                onClick = { edit { it.copy(scroll = true) } },
                                shape = SegmentedButtonDefaults.itemShape(1, 2),
                            ) { Text(stringResource(R.string.reader_layout_scroll)) }
                        }
                    }

                    // Rarely needed, so below the main settings.
                    SliderSetting(
                        label = stringResource(R.string.reader_font_weight),
                        value = prefs.fontWeight ?: 1.0,
                        range = 0.5..2.0,
                        step = 0.25,
                        display = { "${(it * 100).roundToInt()}%" },
                        onChange = { v -> edit { it.copy(fontWeight = v) } },
                    )
                    SwitchSetting(
                        label = stringResource(R.string.reader_hyphenation),
                        checked = prefs.hyphens == true,
                        onChange = { v -> editStyle { it.copy(hyphens = v) } },
                    )
                    SwitchSetting(
                        label = stringResource(R.string.reader_publisher_styles),
                        description = stringResource(R.string.reader_publisher_styles_hint),
                        checked = prefs.publisherStyles != false,
                        onChange = { v -> edit { it.copy(publisherStyles = v) } },
                    )
                    SwitchSetting(
                        label = stringResource(R.string.reader_keep_screen_on),
                        checked = settings.keepScreenOn,
                        onChange = { v -> store.update { it.copy(keepScreenOn = v) } },
                    )
                    SwitchSetting(
                        label = stringResource(R.string.reader_brightness_swipe),
                        description = stringResource(R.string.reader_brightness_swipe_hint),
                        checked = settings.brightnessSwipe,
                        onChange = { v -> store.update { it.copy(brightnessSwipe = v) } },
                    )

                    TextButton(onClick = store::reset, modifier = Modifier.align(Alignment.End)) {
                        Text(stringResource(R.string.reader_reset_settings))
                    }
                }
            }
        }
    }
}

private fun Double.round(decimals: Int): Double {
    var factor = 1.0
    repeat(decimals) { factor *= 10 }
    return (this * factor).roundToInt() / factor
}

@Composable
private fun ColorSwatch(colors: ReaderColors, selected: Boolean, label: String, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(Color(colors.background))
                .border(
                    if (selected) BorderStroke(3.dp, MaterialTheme.colorScheme.primary)
                    else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    CircleShape,
                )
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Icon(Icons.Outlined.Check, contentDescription = null, tint = Color(colors.text))
            else Text("Aa", color = Color(colors.text), fontSize = 16.sp, fontWeight = FontWeight.Medium)
        }
        Text(label, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun LabeledRow(label: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.titleSmall)
        content()
    }
}

@Composable
private fun SliderSetting(
    label: String,
    value: Double,
    range: ClosedFloatingPointRange<Double>,
    step: Double,
    display: (Double) -> String,
    onChange: (Double) -> Unit,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text(display(value), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val steps = ((range.endInclusive - range.start) / step).roundToInt() - 1
        Slider(
            value = value.toFloat().coerceIn(range.start.toFloat(), range.endInclusive.toFloat()),
            onValueChange = { v ->
                // Snap to the step so preferences hold tidy values.
                val snapped = (range.start + ((v - range.start) / step).roundToInt() * step).round(2)
                if (snapped != value) onChange(snapped)
            },
            valueRange = range.start.toFloat()..range.endInclusive.toFloat(),
            steps = steps.coerceAtLeast(0),
        )
    }
}

@Composable
private fun SwitchSetting(label: String, checked: Boolean, onChange: (Boolean) -> Unit, description: String? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(interactionSource = null, indication = null) { onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            description?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/**
 * Swipe down to close, as with a bottom sheet: the panel follows the finger (from the handle, or from
 * the content once it is scrolled to the top), closes when pulled past a third of its height or
 * flicked down, and springs back otherwise.
 */
private class SheetDrag(
    private val scope: CoroutineScope,
    private val closingVelocity: Float,
    private val onDismiss: State<() -> Unit>,
) {
    /** How far down the panel is pulled, px. */
    var offset by mutableFloatStateOf(0f)
        private set
    private var height = 0f
    private var settling: Job? = null

    /** Moves the panel by [dy] (down is positive), never above its place; returns the part used. */
    fun dragBy(dy: Float): Float {
        settling?.cancel()
        val new = (offset + dy).coerceAtLeast(0f)
        val used = new - offset
        offset = new
        return used
    }

    fun settle(velocity: Float) {
        if (offset == 0f) return
        val close = velocity > closingVelocity || offset > height / 3
        settling = scope.launch {
            animate(offset, if (close) height else 0f, initialVelocity = velocity) { v, _ -> offset = v }
            if (close) onDismiss.value()
        }
    }

    /** Hands over what the scrolling content leaves: a pull down at its top, a push up while pulled down. */
    val nestedScroll = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
            if (available.y < 0 && offset > 0f) Offset(0f, dragBy(available.y)) else Offset.Zero

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
            // Not from a fling: a flick that reaches the top shouldn't carry the panel away.
            if (available.y > 0 && source == NestedScrollSource.UserInput) Offset(0f, dragBy(available.y)) else Offset.Zero

        override suspend fun onPreFling(available: Velocity): Velocity =
            if (offset > 0f) {
                settle(available.y)
                available
            } else Velocity.Zero
    }

    /** For the panel's Surface. */
    val modifier: Modifier = Modifier
        .onSizeChanged { height = it.height.toFloat() }
        .offset { IntOffset(0, offset.roundToInt()) }
        .nestedScroll(nestedScroll)
        .draggable(DraggableState { dragBy(it) }, Orientation.Vertical, onDragStopped = { v -> settle(v) })
}

@Composable
private fun rememberSheetDrag(onDismiss: () -> Unit): SheetDrag {
    val scope = rememberCoroutineScope()
    val dismiss = rememberUpdatedState(onDismiss)
    val closingVelocity = with(LocalDensity.current) { 800.dp.toPx() }
    return remember { SheetDrag(scope, closingVelocity, dismiss) }
}
