package cc.fbjorn.anagnostes.ui.catalogs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import cc.fbjorn.anagnostes.R
import cc.fbjorn.anagnostes.data.ServerRepository
import cc.fbjorn.anagnostes.data.net.OpdsClient
import cc.fbjorn.anagnostes.ui.ServerEditRoute
import cc.fbjorn.anagnostes.ui.appViewModel
import cc.fbjorn.anagnostes.ui.components.errorDetails
import cc.fbjorn.anagnostes.ui.components.errorTitle
import cc.fbjorn.anagnostes.ui.components.rememberElapsedSeconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

class ServerEditViewModel(
    private val route: ServerEditRoute,
    private val servers: ServerRepository,
    private val client: OpdsClient,
) : ViewModel() {

    sealed interface TestResult {
        data class Running(val startedAt: Long) : TestResult
        data class Success(val title: String, val entries: Int) : TestResult
        data class Failure(val error: Throwable) : TestResult
    }

    data class State(
        val loaded: Boolean = false,
        val title: String = "",
        val url: String = "",
        val username: String = "",
        val password: String = "",
        val hasStoredPassword: Boolean = false,
        val test: TestResult? = null,
        val saving: Boolean = false,
        val urlError: Boolean = false,
        val saved: Boolean = false,
    )

    val state = MutableStateFlow(State())
    private var testJob: Job? = null
    private var discoveredSearchTemplate: String? = null

    init {
        viewModelScope.launch {
            val existing = if (route.serverId != 0L) servers.get(route.serverId) else null
            state.value = if (existing != null) {
                State(
                    loaded = true,
                    title = existing.title,
                    url = existing.url,
                    username = existing.username.orEmpty(),
                    hasStoredPassword = existing.encryptedPassword != null,
                )
            } else {
                State(loaded = true, title = route.prefillTitle.orEmpty(), url = route.prefillUrl.orEmpty())
            }
        }
    }

    fun update(transform: (State) -> State) = state.update { transform(it).copy(urlError = false) }

    /** Adds a scheme if the user typed just "host/path". */
    private fun normalizedUrl(): String? {
        val raw = state.value.url.trim()
        val withScheme = if (raw.contains("://")) raw else "https://$raw"
        return withScheme.toHttpUrlOrNull()?.toString()
    }

    private fun passwordForRequest(): String? {
        val s = state.value
        // When editing, an empty field means "keep the stored password", which we can't read back
        // for the test, so the test then runs with the stored credentials via the registry.
        return s.password.ifEmpty { null }
    }

    fun testConnection() {
        val url = normalizedUrl() ?: run { state.update { it.copy(urlError = true) }; return }
        testJob?.cancel()
        state.update { it.copy(url = url, test = TestResult.Running(System.currentTimeMillis())) }
        testJob = viewModelScope.launch {
            val s = state.value
            val result = try {
                val feed = if (s.hasStoredPassword && passwordForRequest() == null && s.username.isNotBlank()) {
                    client.fetchFeed(url, retry = false)
                } else {
                    client.probe(url, s.username, passwordForRequest())
                }
                discoveredSearchTemplate = feed.searchLink?.let { runCatching { client.resolveSearchTemplate(it) }.getOrNull() }
                if (state.value.title.isBlank()) state.update { it.copy(title = feed.title) }
                TestResult.Success(feed.title, feed.entries.size)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                TestResult.Failure(e)
            }
            state.update { it.copy(test = result) }
        }
    }

    fun cancelTest() {
        testJob?.cancel()
        state.update { it.copy(test = null) }
    }

    fun save() {
        val url = normalizedUrl() ?: run { state.update { it.copy(urlError = true) }; return }
        val s = state.value
        state.update { it.copy(saving = true) }
        viewModelScope.launch {
            val title = s.title.ifBlank { url.toHttpUrlOrNull()?.host ?: url }
            servers.save(
                id = route.serverId,
                title = title,
                url = url,
                username = s.username,
                newPassword = if (s.hasStoredPassword && s.password.isEmpty()) null else s.password,
                searchTemplate = discoveredSearchTemplate,
            )
            state.update { it.copy(saving = false, saved = true) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerEditScreen(route: ServerEditRoute, onDone: () -> Unit) {
    val vm = appViewModel { ServerEditViewModel(route, it.servers, it.opdsClient) }
    val state by vm.state.collectAsStateWithLifecycle()
    var showPassword by remember { mutableStateOf(false) }
    val testing = state.test is ServerEditViewModel.TestResult.Running

    LaunchedEffect(state.saved) { if (state.saved) onDone() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (route.serverId == 0L) R.string.add_catalog else R.string.edit_catalog)) },
                navigationIcon = {
                    IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                },
                actions = {
                    TextButton(onClick = vm::save, enabled = state.loaded && !state.saving && state.url.isNotBlank()) {
                        Text(stringResource(R.string.save))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (testing || state.saving) LinearProgressIndicator(Modifier.fillMaxWidth())
            Box(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding(),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedTextField(
                        value = state.url,
                        onValueChange = { v -> vm.update { it.copy(url = v, test = null) } },
                        label = { Text(stringResource(R.string.catalog_url)) },
                        placeholder = { Text("https://example.org/opds") },
                        isError = state.urlError,
                        supportingText = { if (state.urlError) Text(stringResource(R.string.error_invalid_url)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = state.title,
                        onValueChange = { v -> vm.update { it.copy(title = v) } },
                        label = { Text(stringResource(R.string.catalog_name)) },
                        supportingText = { Text(stringResource(R.string.catalog_name_hint)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        stringResource(R.string.credentials_optional),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    OutlinedTextField(
                        value = state.username,
                        onValueChange = { v -> vm.update { it.copy(username = v, test = null) } },
                        label = { Text(stringResource(R.string.username)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = state.password,
                        onValueChange = { v -> vm.update { it.copy(password = v, test = null) } },
                        label = { Text(stringResource(R.string.password)) },
                        supportingText = {
                            if (state.hasStoredPassword) Text(stringResource(R.string.password_keep_hint))
                        },
                        singleLine = true,
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                    contentDescription = stringResource(R.string.toggle_password),
                                )
                            }
                        },
                        enabled = state.username.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (testing) {
                            OutlinedButton(onClick = vm::cancelTest) { Text(stringResource(R.string.cancel)) }
                        } else {
                            OutlinedButton(onClick = vm::testConnection, enabled = state.url.isNotBlank()) {
                                Text(stringResource(R.string.test_connection))
                            }
                        }
                        Button(onClick = vm::save, enabled = state.loaded && !state.saving && state.url.isNotBlank()) {
                            Text(stringResource(R.string.save))
                        }
                    }
                    TestResultCard(state.test)
                }
            }
        }
    }
}

@Composable
private fun TestResultCard(result: ServerEditViewModel.TestResult?) {
    when (result) {
        null -> Unit
        is ServerEditViewModel.TestResult.Running -> {
            val elapsed = rememberElapsedSeconds(result.startedAt)
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
                Text(
                    if (elapsed >= 2) stringResource(R.string.connecting_elapsed, elapsed) else stringResource(R.string.connecting),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        is ServerEditViewModel.TestResult.Success -> Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.CheckCircle, null)
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.connection_ok, result.title.ifBlank { "OPDS" }, result.entries))
            }
        }
        is ServerEditViewModel.TestResult.Failure -> Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(Modifier.padding(16.dp)) {
                Icon(Icons.Outlined.ErrorOutline, null)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(errorTitle(result.error), style = MaterialTheme.typography.titleSmall)
                    errorDetails(result.error)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
    }
}
