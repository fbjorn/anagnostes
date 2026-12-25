package cc.fbjorn.anagnostes.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.material.icons.outlined.ScreenLockRotation
import androidx.compose.material3.Icon
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.fbjorn.anagnostes.AnagnostesApp
import cc.fbjorn.anagnostes.BuildConfig
import cc.fbjorn.anagnostes.OrientationLock
import cc.fbjorn.anagnostes.R
import cc.fbjorn.anagnostes.data.LockedOrientation
import cc.fbjorn.anagnostes.data.ThemeMode
import cc.fbjorn.anagnostes.reader.ReaderPreviewActivity

private val THEME_NAMES = listOf(
    ThemeMode.LIGHT to R.string.theme_light,
    ThemeMode.DARK to R.string.theme_dark,
    ThemeMode.SYSTEM to R.string.theme_system,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen() {
    val store = (LocalContext.current.applicationContext as AnagnostesApp).container.appSettings
    val settings by store.settings.collectAsStateWithLifecycle()

    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(R.string.settings_title)) }) }) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
                .widthIn(max = 640.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.settings_theme), style = MaterialTheme.typography.titleSmall)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                THEME_NAMES.forEachIndexed { i, (mode, name) ->
                    SegmentedButton(
                        selected = settings.themeMode == mode,
                        onClick = { store.update { it.copy(themeMode = mode) } },
                        shape = SegmentedButtonDefaults.itemShape(i, THEME_NAMES.size),
                    ) { Text(stringResource(name)) }
                }
            }

            // Only means something while the app follows the system's day and night.
            val enabled = settings.themeMode == ThemeMode.SYSTEM
            Row(
                Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = settings.readerFollowsSystem,
                        enabled = enabled,
                        role = Role.Switch,
                        onValueChange = { v -> store.update { it.copy(readerFollowsSystem = v) } },
                    )
                    .padding(vertical = 8.dp)
                    .alpha(if (enabled) 1f else 0.38f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.settings_reader_follows_system), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        stringResource(
                            if (enabled) R.string.settings_reader_follows_system_hint
                            else R.string.settings_reader_follows_system_disabled,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(16.dp))
                Switch(checked = settings.readerFollowsSystem, onCheckedChange = null, enabled = enabled)
            }

            Spacer(Modifier.height(8.dp))
            // The same panel as in a book, over sample text.
            val context = LocalContext.current
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { context.startActivity(ReaderPreviewActivity.intent(context)) }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.FormatSize, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.settings_reading), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        stringResource(R.string.settings_reading_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = settings.orientationLock != null,
                        role = Role.Switch,
                        onValueChange = { OrientationLock.toggle(context, store) },
                    )
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.ScreenLockRotation, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.settings_orientation_lock), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        stringResource(
                            when (settings.orientationLock) {
                                null -> R.string.settings_orientation_lock_hint
                                LockedOrientation.PORTRAIT -> R.string.settings_orientation_locked_portrait
                                LockedOrientation.LANDSCAPE -> R.string.settings_orientation_locked_landscape
                            },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(16.dp))
                Switch(checked = settings.orientationLock != null, onCheckedChange = null)
            }

            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.settings_shelf_columns), style = MaterialTheme.typography.titleSmall)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                (1..3).forEach { n ->
                    SegmentedButton(
                        selected = settings.shelfColumns == n,
                        onClick = { store.update { it.copy(shelfColumns = n) } },
                        shape = SegmentedButtonDefaults.itemShape(n - 1, 3),
                    ) { Text(n.toString()) }
                }
            }
            Text(
                stringResource(R.string.settings_shelf_columns_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // TEMPORARY, removed in a later release: see UnsupportedBooksCleanup.kt.
            UnsupportedBooksCleanup()

            Text(
                stringResource(R.string.settings_version, BuildConfig.VERSION_NAME),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
            )
        }
    }
}
