package dev.xyzlab.mountpoint.ui.transfer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.xyzlab.mountpoint.data.Location
import dev.xyzlab.mountpoint.data.Server
import dev.xyzlab.mountpoint.transfer.Plan
import dev.xyzlab.mountpoint.ui.AppViewModel
import dev.xyzlab.mountpoint.ui.Load
import dev.xyzlab.mountpoint.ui.components.Empty
import dev.xyzlab.mountpoint.ui.components.Tile
import dev.xyzlab.mountpoint.ui.icons.MpIcons
import dev.xyzlab.mountpoint.ui.icons.ServerIcon

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CopyScreen(vm: AppViewModel, onDone: () -> Unit) {
    val picks by vm.pendingCopy.collectAsState()
    val uploads by vm.pendingUpload.collectAsState()
    val uploading = uploads.isNotEmpty()
    val servers by vm.servers.collectAsState()
    var server by remember { mutableStateOf<Server?>(null) }
    var location by remember { mutableStateOf<Location?>(null) }
    var rows by remember { mutableStateOf<Load<List<Pair<String, Location>>>>(Load.Ready(emptyList())) }
    val ask = rememberNotificationAsk()

    fun up() {
        val l = location
        when {
            l != null && l.path.isNotEmpty() -> location = l.parent()
            l != null -> location = null
            server != null -> server = null
            else -> { vm.prepareUpload(emptyList()); onDone() }
        }
    }
    BackHandler { up() }

    LaunchedEffect(server, location) {
        val s = server ?: return@LaunchedEffect
        rows = Load.Loading
        val l = location
        rows = if (l == null) {
            when (val r = vm.shares(s)) {
                is Load.Ready -> Load.Ready(r.value.map { it.name to Location(s.id, it.name) })
                is Load.Failed -> r
                Load.Loading -> Load.Loading
            }
        } else {
            when (val r = vm.list(s, l)) {
                is Load.Ready -> Load.Ready(r.value.filter { it.isDirectory && !it.hidden }.sortedBy { it.name.lowercase() }.map { it.name to l.copy(path = it.path) })
                is Load.Failed -> r
                Load.Loading -> Load.Loading
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(if (uploading) "Upload ${if (uploads.size == 1) "1 file" else "${uploads.size} files"}" else "Copy ${if (picks.isEmpty()) "" else Plan.title(picks)}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            (listOfNotNull(server?.name) + (location?.crumbs ?: emptyList())).joinToString(" › ").ifEmpty { "Pick a server" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = { IconButton(onClick = ::up) { Icon(if (server == null) MpIcons.Close else MpIcons.Back, if (server == null) "Close" else "Back") } },
            )
        },
        bottomBar = {
            val s = server
            val l = location
            if (s != null && l != null) {
                Surface(tonalElevation = 3.dp) {
                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${if (uploading) "Upload to" else "Copy into"} ${l.name}", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Button(
                            onClick = { ask(); if (uploading) vm.uploadPending(s, l) else vm.copyTo(s, l); onDone() },
                            enabled = picks.isNotEmpty() || uploading,
                        ) { Text(if (uploading) "Upload here" else "Copy here") }
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (server == null) {
                LazyColumn {
                    items(servers, key = { it.id }) { s -> Pickable(ServerIcon.of(s.icon).vector, s.name, s.host) { server = s } }
                }
            } else {
                when (val r = rows) {
                    Load.Loading -> LinearWavyProgressIndicator(Modifier.align(Alignment.Center))
                    is Load.Failed -> Empty(MpIcons.Server, "Can't open this", r.reason)
                    is Load.Ready -> if (r.value.isEmpty()) {
                        Empty(MpIcons.Folder, "No folders", if (location == null) "No shares on this server." else if (uploading) "Upload here, or go back." else "Copy here, or go back.")
                    } else {
                        LazyColumn {
                            items(r.value, key = { it.second.share + "/" + it.second.path }) { (name, l) -> Pickable(MpIcons.Folder, name, null) { location = l } }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Pickable(icon: ImageVector, title: String, subtitle: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Tile(icon, MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(MpIcons.Forward, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
