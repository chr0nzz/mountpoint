package dev.xyzlab.mountpoint.ui.browse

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
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.xyzlab.mountpoint.data.Location
import dev.xyzlab.mountpoint.smb.ShareEntry
import dev.xyzlab.mountpoint.ui.AppViewModel
import dev.xyzlab.mountpoint.ui.Load
import dev.xyzlab.mountpoint.ui.components.Empty
import dev.xyzlab.mountpoint.ui.components.Tile
import dev.xyzlab.mountpoint.ui.icons.MpIcons

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SharesScreen(vm: AppViewModel, serverId: String, onBack: () -> Unit, onShare: (Location) -> Unit, onEdit: () -> Unit) {
    val server = vm.server(serverId)
    var load by remember { mutableStateOf<Load<List<ShareEntry>>>(Load.Loading) }
    var retry by remember { mutableIntStateOf(0) }

    LaunchedEffect(serverId, retry) {
        load = Load.Loading
        load = if (server == null) Load.Failed("This server was removed") else vm.shares(server)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(server?.name ?: "Server") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(MpIcons.Back, "Back") } },
                actions = { IconButton(onClick = onEdit) { Icon(MpIcons.Edit, "Edit server") } },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (val l = load) {
                Load.Loading -> LinearWavyProgressIndicator(Modifier.align(Alignment.Center))
                is Load.Failed -> Empty(MpIcons.Server, "Can't reach ${server?.name ?: "the server"}", l.reason) {
                    Button(onClick = { retry++ }) { Text("Try again") }
                }
                is Load.Ready -> if (l.value.isEmpty()) {
                    Empty(MpIcons.Folder, "No shares", "This account can't see any shares. Enter a share name in the server settings.") {
                        Button(onClick = onEdit) { Text("Edit server") }
                    }
                } else {
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(l.value, key = { it.name }) { s ->
                            Row(
                                Modifier.fillMaxWidth().clickable { onShare(Location(serverId, s.name)) }.padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                Tile(MpIcons.Folder, MaterialTheme.colorScheme.primary)
                                Column(Modifier.weight(1f)) {
                                    Text(s.name, style = MaterialTheme.typography.bodyLarge)
                                    if (s.remark.isNotBlank()) Text(s.remark, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Icon(MpIcons.Forward, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}
