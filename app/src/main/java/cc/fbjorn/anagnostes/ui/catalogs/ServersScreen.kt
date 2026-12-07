package cc.fbjorn.anagnostes.ui.catalogs

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import cc.fbjorn.anagnostes.R
import cc.fbjorn.anagnostes.data.ServerRepository
import cc.fbjorn.anagnostes.data.db.ServerEntity
import cc.fbjorn.anagnostes.ui.appViewModel
import cc.fbjorn.anagnostes.ui.components.MessagePane
import coil3.compose.AsyncImage
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ServersViewModel(private val repository: ServerRepository) : ViewModel() {
    /** null while loading from the database (avoids flashing the empty state). */
    val servers = repository.observeServers()
        .map<List<ServerEntity>, List<ServerEntity>?> { it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun delete(id: Long) {
        viewModelScope.launch { repository.delete(id) }
    }
}

/** Well-known public catalogs offered when the list is empty. */
private val suggestions = listOf(
    "Project Gutenberg" to "https://m.gutenberg.org/ebooks.opds/",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServersScreen(
    onOpenServer: (ServerEntity) -> Unit,
    onAddServer: (title: String?, url: String?) -> Unit,
    onEditServer: (Long) -> Unit,
) {
    val vm = appViewModel { ServersViewModel(it.servers) }
    val servers by vm.servers.collectAsStateWithLifecycle()
    var toDelete by remember { mutableStateOf<ServerEntity?>(null) }

    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.tab_catalogs)) }) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { onAddServer(null, null) },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text(stringResource(R.string.add_catalog)) },
            )
        },
    ) { padding ->
        val list = servers
        when {
            list == null -> Unit
            list.isEmpty() -> MessagePane(
                icon = Icons.Outlined.TravelExplore,
                title = stringResource(R.string.no_catalogs),
                message = stringResource(R.string.no_catalogs_hint),
                modifier = Modifier.padding(padding),
            ) {
                suggestions.forEach { (title, url) ->
                    OutlinedButton(onClick = { onAddServer(title, url) }) {
                        Text(stringResource(R.string.add_named_catalog, title))
                    }
                }
            }
            else -> LazyVerticalGrid(
                // One column on phones, several on unfolded foldables / tablets.
                columns = GridCells.Adaptive(minSize = 340.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(padding).fillMaxSize(),
            ) {
                items(list, key = { it.id }) { server ->
                    ServerCard(
                        server = server,
                        onClick = { onOpenServer(server) },
                        onEdit = { onEditServer(server.id) },
                        onDelete = { toDelete = server },
                    )
                }
            }
        }
    }

    toDelete?.let { server ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text(stringResource(R.string.delete_catalog_title)) },
            text = { Text(stringResource(R.string.delete_catalog_message, server.title)) },
            confirmButton = {
                TextButton(onClick = { vm.delete(server.id); toDelete = null }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun ServerCard(server: ServerEntity, onClick: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    ElevatedCard(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                if (server.iconUrl != null) {
                    AsyncImage(model = server.iconUrl, contentDescription = null, modifier = Modifier.size(32.dp))
                } else {
                    Icon(Icons.Outlined.Public, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(server.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    server.url,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (server.username != null) {
                Icon(
                    Icons.Outlined.Lock,
                    contentDescription = stringResource(R.string.has_credentials),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = stringResource(R.string.more)) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.edit)) },
                        leadingIcon = { Icon(Icons.Outlined.Edit, null) },
                        onClick = { menu = false; onEdit() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.delete)) },
                        leadingIcon = { Icon(Icons.Outlined.Delete, null) },
                        onClick = { menu = false; onDelete() },
                    )
                }
            }
        }
    }
}
