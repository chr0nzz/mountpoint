package dev.xyzlab.mountpoint.ui.browse

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.xyzlab.mountpoint.data.FileKind
import dev.xyzlab.mountpoint.data.Location
import dev.xyzlab.mountpoint.data.Recent
import dev.xyzlab.mountpoint.ui.AppViewModel
import dev.xyzlab.mountpoint.ui.components.Empty
import dev.xyzlab.mountpoint.ui.components.KindTile
import dev.xyzlab.mountpoint.ui.icons.MpIcons

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecentScreen(vm: AppViewModel, onOpen: (Recent) -> Unit) {
    val recents by vm.recents.collectAsState()
    val servers by vm.servers.collectAsState()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Recent") },
                actions = { if (recents.isNotEmpty()) TextButton(onClick = vm::clearRecents) { Text("Clear") } },
            )
        },
    ) { padding ->
        if (recents.isEmpty()) {
            Column(Modifier.padding(padding)) { Empty(MpIcons.Clock, "Nothing yet", "Folders and files you open show up here.") }
        } else {
            LazyColumn(Modifier.fillMaxSize().padding(padding)) {
                items(recents, key = { it.id }) { r ->
                    val serverName = servers.firstOrNull { it.id == r.serverId }?.name ?: ""
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpen(r) }.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        KindTile(FileKind.of(r.name, r.isDirectory))
                        Column(Modifier.weight(1f)) {
                            Text(r.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                (listOf(serverName) + Location(r.serverId, r.share, r.path).crumbs.dropLast(1)).filter { it.isNotEmpty() }.joinToString(" › "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransfersScreen() {
    Scaffold(topBar = { TopAppBar(title = { Text("Transfers") }) }) { padding ->
        Column(Modifier.padding(padding)) { Empty(MpIcons.Transfers, "No transfers", "Saving, copying and offline downloads show up here.") }
    }
}
