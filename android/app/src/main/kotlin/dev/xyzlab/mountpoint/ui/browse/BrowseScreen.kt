package dev.xyzlab.mountpoint.ui.browse

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.xyzlab.mountpoint.data.Listing
import dev.xyzlab.mountpoint.data.Location
import dev.xyzlab.mountpoint.data.Server
import dev.xyzlab.mountpoint.ui.AppViewModel
import dev.xyzlab.mountpoint.ui.Status
import dev.xyzlab.mountpoint.ui.components.SectionLabel
import dev.xyzlab.mountpoint.ui.components.StatusDot
import dev.xyzlab.mountpoint.ui.components.Tile
import dev.xyzlab.mountpoint.ui.components.UsageBar
import dev.xyzlab.mountpoint.ui.components.groupShape
import dev.xyzlab.mountpoint.ui.icons.MpIcons

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun BrowseScreen(
    vm: AppViewModel,
    onAdd: () -> Unit,
    onEdit: (String) -> Unit,
    onServer: (Server) -> Unit,
    onOpen: (Location) -> Unit,
    onOffline: () -> Unit,
) {
    val servers by vm.servers.collectAsState()
    val status by vm.status.collectAsState()
    val favorites by vm.favorites.collectAsState()
    val query = rememberTextFieldState()
    var menuFor by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf<Server?>(null) }

    LaunchedEffect(servers.map { it.id }) { vm.refreshStatus() }

    Scaffold(
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = onAdd, icon = { Icon(MpIcons.Plus, null) }, text = { Text("Add server") })
        },
    ) { padding ->
        val q = query.text.toString().trim()
        val shownServers = servers.filter { q.isEmpty() || it.name.contains(q, true) || it.host.contains(q, true) }
        val shownFavs = favorites.filter { q.isEmpty() || it.name.contains(q, true) }
        LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 120.dp)) {
            item {
                SearchPill(query)
            }
            if (servers.isEmpty()) {
                item {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Tile(MpIcons.Server, MaterialTheme.colorScheme.primary, 64.dp, 30.dp)
                        Spacer(Modifier.height(16.dp))
                        Text("No servers yet", style = MaterialTheme.typography.titleMedium)
                        Text("Add your NAS, PC or Mac to start browsing.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } else {
                item { SectionLabel("Servers") }
                itemsIndexed(shownServers, key = { _, s -> s.id }) { i, s ->
                    val st = status[s.id]
                    Box {
                        Row(
                            Modifier.padding(horizontal = 16.dp, vertical = 1.dp).fillMaxWidth()
                                .clip(groupShape(i, shownServers.size))
                                .background(MaterialTheme.colorScheme.surfaceContainer)
                                .combinedClickable(onClick = { onServer(s) }, onLongClick = { menuFor = s.id })
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Tile(MpIcons.Server, MaterialTheme.colorScheme.onSurface, filled = false)
                            Column(Modifier.weight(1f)) {
                                Text(s.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    when (st) {
                                        is Status.Offline -> st.reason
                                        is Status.Online -> st.address + (st.space?.let { " · ${Listing.size(it.used)} of ${Listing.size(it.total)}" } ?: "")
                                        else -> s.host
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (st is Status.Online && st.space != null) {
                                    Spacer(Modifier.height(6.dp))
                                    UsageBar(st.space.fraction)
                                }
                            }
                            StatusDot(
                                when (st) {
                                    is Status.Online -> true
                                    is Status.Offline -> false
                                    else -> null
                                },
                            )
                        }
                        DropdownMenu(expanded = menuFor == s.id, onDismissRequest = { menuFor = null }) {
                            DropdownMenuItem(text = { Text("Edit") }, leadingIcon = { Icon(MpIcons.Edit, null) }, onClick = { menuFor = null; onEdit(s.id) })
                            DropdownMenuItem(text = { Text("Remove") }, leadingIcon = { Icon(MpIcons.Trash, null) }, onClick = { menuFor = null; confirmDelete = s })
                        }
                    }
                }
            }
            if (shownFavs.isNotEmpty()) {
                item { SectionLabel("Favourites") }
                item {
                    FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        shownFavs.forEach { f ->
                            AssistChip(
                                onClick = { onOpen(f.location) },
                                label = { Text(f.name) },
                                leadingIcon = { Icon(MpIcons.Folder, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary) },
                            )
                        }
                    }
                }
            }
            item { SectionLabel("On this phone") }
            item {
                Row(
                    Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .combinedClickable(onClick = onOffline)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Tile(MpIcons.Offline, MaterialTheme.colorScheme.primary)
                    Column {
                        Text("Offline files", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        Text("Files kept on this phone", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }

    confirmDelete?.let { s ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Remove ${s.name}?") },
            text = { Text("Its password, favourites and recents are removed from this phone. Nothing changes on the server.") },
            confirmButton = { TextButton(onClick = { vm.delete(s.id); confirmDelete = null }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SearchPill(state: androidx.compose.foundation.text.input.TextFieldState) {
    Row(
        Modifier.padding(16.dp, 8.dp).fillMaxWidth().height(56.dp).clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(start = 18.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(MpIcons.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Box(Modifier.weight(1f)) {
            if (state.text.isEmpty()) Text("Search servers and favourites", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
            androidx.compose.foundation.text.BasicTextField(
                state = state,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
                lineLimits = androidx.compose.foundation.text.input.TextFieldLineLimits.SingleLine,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Box(Modifier.size(36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(MpIcons.Logo, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}
