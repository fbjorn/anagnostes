package cc.fbjorn.anagnostes.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cc.fbjorn.anagnostes.R
import cc.fbjorn.anagnostes.data.net.OpdsError
import coil3.compose.SubcomposeAsyncImage
import kotlinx.coroutines.delay
import java.io.File

/** Seconds elapsed since [startedAt], ticking once a second. */
@Composable
fun rememberElapsedSeconds(startedAt: Long): Long {
    val elapsed by produceState(initialValue = 0L, startedAt) {
        while (true) {
            value = (System.currentTimeMillis() - startedAt) / 1000
            delay(1000)
        }
    }
    return elapsed
}

/**
 * Full-screen indicator for a request that has nothing to show yet: what is being fetched and how
 * long we've been waiting. Everything has its place from the start, so nothing moves as time passes.
 */
@Composable
fun LoadingPane(
    title: String,
    startedAt: Long,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val elapsed = rememberElapsedSeconds(startedAt)
    val slow = elapsed >= 10
    val hintAlpha by animateFloatAsState(if (slow) 1f else 0f, tween(600), label = "hint")
    Box(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.widthIn(max = 420.dp)) {
            TurningBook()
            Spacer(Modifier.height(20.dp))
            Text(
                title,
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
            val waiting = stringResource(R.string.loading_elapsed, elapsed)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clearAndSetSemantics { contentDescription = waiting },
            ) {
                Icon(Icons.Outlined.Schedule, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(6.dp))
                Text(
                    stringResource(R.string.seconds_short, elapsed),
                    // Digits of one width and room for two of them, or the line would shiver as they change.
                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.widthIn(min = 30.dp),
                )
            }
            Spacer(Modifier.height(24.dp))
            OutlinedButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
            Spacer(Modifier.height(16.dp))
            Text(
                stringResource(R.string.loading_slow_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.alpha(hintAlpha).then(if (slow) Modifier else Modifier.clearAndSetSemantics {}),
            )
        }
    }
}

@Composable
fun MessagePane(
    icon: ImageVector,
    title: String,
    message: String? = null,
    modifier: Modifier = Modifier,
    actions: @Composable () -> Unit = {},
) {
    Box(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.widthIn(max = 420.dp),
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(56.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            if (message != null) {
                Text(
                    message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(4.dp))
            actions()
        }
    }
}

@Composable
fun ErrorPane(error: Throwable, onRetry: () -> Unit, modifier: Modifier = Modifier, extraAction: @Composable () -> Unit = {}) {
    MessagePane(
        icon = Icons.Outlined.CloudOff,
        title = errorTitle(error),
        message = errorDetails(error),
        modifier = modifier,
    ) {
        Button(onClick = onRetry) { Text(stringResource(R.string.retry)) }
        extraAction()
    }
}

@Composable
fun errorTitle(error: Throwable): String = when (error) {
    is OpdsError.AuthRequired ->
        if (error.hadCredentials) stringResource(R.string.error_auth_failed) else stringResource(R.string.error_auth_required)
    is OpdsError.Http -> stringResource(R.string.error_http, error.code)
    is OpdsError.NotACatalog -> stringResource(R.string.error_not_catalog)
    is OpdsError.Malformed -> stringResource(R.string.error_malformed)
    is OpdsError.Network -> stringResource(R.string.error_network)
    is OpdsError.InvalidUrl -> stringResource(R.string.error_invalid_url)
    is CancelledByUser -> stringResource(R.string.loading_cancelled)
    else -> stringResource(R.string.error_generic)
}

@Composable
fun errorDetails(error: Throwable): String? = when (error) {
    is OpdsError.AuthRequired -> stringResource(R.string.error_auth_details)
    is OpdsError.NotACatalog -> stringResource(R.string.error_not_catalog_details)
    is OpdsError.Http -> error.url
    is OpdsError.InvalidUrl -> error.url
    is CancelledByUser -> null
    else -> error.message
}

/** Marker "error" for a request the user cancelled; shown with a Retry button. */
class CancelledByUser : Exception("Cancelled")

/** Book cover from a local file or URL, with a placeholder while loading / when missing. */
@Composable
fun BookCover(
    model: Any?,
    title: String,
    modifier: Modifier = Modifier,
    corner: Dp = 6.dp,
) {
    val data = when (model) {
        is String -> if (model.startsWith("/")) File(model) else model
        else -> model
    }
    val shape = RoundedCornerShape(corner)
    Box(modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
        if (data == null) {
            CoverPlaceholder(title)
        } else {
            SubcomposeAsyncImage(
                model = data,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                loading = { CoverPlaceholder(title) },
                error = { CoverPlaceholder(title) },
            )
        }
    }
}

@Composable
private fun CoverPlaceholder(title: String) {
    Box(Modifier.fillMaxSize().padding(6.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                Icons.AutoMirrored.Outlined.MenuBook,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(28.dp),
            )
            Text(
                title,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** Search box for a top bar's title: no frame, focused (keyboard up) as soon as it shows unless ![autoFocus]. */
@Composable
fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit = {},
    placeholder: String? = null,
    autoFocus: Boolean = true,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (autoFocus) focus.requestFocus() }
    TextField(
        value = query,
        onValueChange = onQueryChange,
        placeholder = { Text(placeholder ?: stringResource(R.string.search_hint)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
        modifier = Modifier.fillMaxWidth().focusRequester(focus),
    )
}
