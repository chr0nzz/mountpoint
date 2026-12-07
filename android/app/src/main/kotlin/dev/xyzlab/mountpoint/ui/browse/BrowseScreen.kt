package dev.xyzlab.mountpoint.ui.browse

import androidx.compose.ui.res.vectorResource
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
import androidx.compose.foundation.lazy.items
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
import dev.xyzlab.mountpoint.ui.components.FolderTile
import dev.xyzlab.mountpoint.ui.components.Tile
import dev.xyzlab.mountpoint.ui.components.UsageBar
import dev.xyzlab.mountpoint.ui.components.groupShape
import dev.xyzlab.mountpoint.ui.icons.MpIcons
import dev.xyzlab.mountpoint.ui.icons.ServerIcon

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun BrowseScreen(
    vm: AppViewModel,
    onAdd: () -> Unit,
    onEdit: (String) -> Unit,
    onServer: (Server) -> Unit,
    onOpen: (Location) -> Unit,
    onOffline: () -> Unit,
    onPlaylist: (Location) -> Unit = {},
    onFavoriteSongs: () -> Unit = {},
    onLocalPlaylist: (String) -> Unit = {},
    onBook: (dev.xyzlab.mountpoint.data.BookProgress) -> Unit = {},
) {
    val servers by vm.servers.collectAsState()
    val status by vm.status.collectAsState()
    val favorites by vm.favorites.collectAsState()
    val offline by vm.offline.collectAsState()
    val playlists by vm.playlists.collectAsState()
    val favoriteSongs by vm.favoriteSongs.collectAsState()
    val localPlaylists by vm.localPlaylists.collectAsState()
    val books by vm.books.collectAsState()
    var bookMenu by remember { mutableStateOf<String?>(null) }
    var listMenu by remember { mutableStateOf<String?>(null) }
    val query = rememberTextFieldState()
    var menuFor by remember { mutableStateOf<String?>(null) }
    var favMenu by remember { mutableStateOf<Long?>(null) }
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
                            Tile(ServerIcon.of(s.icon).vector, MaterialTheme.colorScheme.onSurface, filled = false)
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
                items(shownFavs.chunked(2), key = { row -> row.joinToString { it.id.toString() } }) { row ->
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { f ->
                            val server = servers.firstOrNull { it.id == f.serverId }
                            val st = status[f.serverId]
                            Box(Modifier.weight(1f)) {
                                Column(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainer)
                                        .combinedClickable(onClick = { onOpen(f.location) }, onLongClick = { favMenu = f.id })
                                        .padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        FolderTile(f.location.name)
                                        Spacer(Modifier.weight(1f))
                                        StatusDot(when (st) { is Status.Online -> true; is Status.Offline -> false; else -> null })
                                    }
                                    Column {
                                        Text(f.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(server?.name ?: "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(f.location.crumbs.dropLast(1).joinToString(" › ").ifEmpty { "Whole share" }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                DropdownMenu(expanded = favMenu == f.id, onDismissRequest = { favMenu = null }) {
                                    DropdownMenuItem(text = { Text("Remove from favourites") }, leadingIcon = { Icon(MpIcons.Heart, null) }, onClick = { favMenu = null; vm.toggleFavorite(f.location) })
                                }
                            }
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
            val shownLists = playlists.filter { p -> servers.any { it.id == p.serverId } && (q.isEmpty() || p.name.contains(q, true)) }.take(8)
            val reading = books.filter { b -> !b.finished && servers.any { it.id == b.serverId } && (q.isEmpty() || b.title.contains(q, true)) }.take(5)
            if (reading.isNotEmpty()) {
                item { SectionLabel("Continue listening") }
                items(reading, key = { "bk:" + it.serverId + it.share + it.path }) { b ->
                    val key = b.serverId + b.share + b.path
                    Box {
                        Column(
                            Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainer)
                                .combinedClickable(onClick = { onBook(b) }, onLongClick = { bookMenu = key })
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                Tile(MpIcons.Music, MaterialTheme.colorScheme.primary)
                                Column(Modifier.weight(1f)) {
                                    Text(b.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val left = (b.durationMs - b.positionMs).coerceAtLeast(0) / 60_000
                                    Text(
                                        listOfNotNull(b.author.ifEmpty { null }, "${(b.fraction * 100).toInt()}%", if (b.durationMs > 0) (if (left >= 60) "${left / 60} h ${left % 60} min left" else if (left > 0) "$left min left" else "Under a minute left") else null).joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            androidx.compose.material3.LinearProgressIndicator(progress = { b.fraction }, modifier = Modifier.fillMaxWidth().padding(top = 10.dp))
                        }
                        DropdownMenu(expanded = bookMenu == key, onDismissRequest = { bookMenu = null }) {
                            DropdownMenuItem(text = { Text("Remove from Continue listening") }, leadingIcon = { Icon(MpIcons.Close, null) }, onClick = { bookMenu = null; vm.removeBook(b) })
                        }
                    }
                }
            }
            val shownLocal = localPlaylists.filter { q.isEmpty() || it.name.contains(q, true) }
            if (shownLists.isNotEmpty() || favoriteSongs.isNotEmpty() || shownLocal.isNotEmpty()) {
                item { SectionLabel("Playlists") }
                if (favoriteSongs.isNotEmpty() && (q.isEmpty() || "favourite songs".contains(q, true))) item(key = "favorite-songs") {
                    Row(
                        Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .combinedClickable(onClick = onFavoriteSongs)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Tile(MpIcons.HeartFilled, MaterialTheme.colorScheme.primary)
                        Column(Modifier.weight(1f)) {
                            Text("Favourite songs", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                            Text("${favoriteSongs.size} song${if (favoriteSongs.size == 1) "" else "s"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                items(shownLocal, key = { "lp:" + it.id }) { p ->
                    Row(
                        Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .combinedClickable(onClick = { onLocalPlaylist(p.id) })
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Tile(MpIcons.Playlist, MaterialTheme.colorScheme.primary)
                        Column(Modifier.weight(1f)) {
                            Text(p.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${p.count} song${if (p.count == 1) "" else "s"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                items(shownLists, key = { "pl:" + it.serverId + it.share + it.path }) { p ->
                    val key = p.serverId + p.share + p.path
                    Box {
                        Row(
                            Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainer)
                                .combinedClickable(onClick = { onPlaylist(p.location) }, onLongClick = { listMenu = key })
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Tile(MpIcons.Playlist, MaterialTheme.colorScheme.primary)
                            Column(Modifier.weight(1f)) {
                                Text(p.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${p.count} song${if (p.count == 1) "" else "s"} · " + (listOfNotNull(servers.firstOrNull { it.id == p.serverId }?.name) + p.location.crumbs.dropLast(1)).joinToString(" › "),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        DropdownMenu(expanded = listMenu == key, onDismissRequest = { listMenu = null }) {
                            DropdownMenuItem(text = { Text("Remove from this list") }, leadingIcon = { Icon(MpIcons.Close, null) }, onClick = { listMenu = null; vm.forgetPlaylist(p) })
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
                        Text(if (offline.isEmpty()) "Files kept on this phone" else "${offline.size} file${if (offline.size == 1) "" else "s"} · ${Listing.size(offline.sumOf { it.size })}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
            if (state.text.isEmpty()) Text("Search", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            androidx.compose.foundation.text.BasicTextField(
                state = state,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
                lineLimits = androidx.compose.foundation.text.input.TextFieldLineLimits.SingleLine,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Box(Modifier.size(36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(androidx.compose.ui.graphics.vector.ImageVector.vectorResource(dev.xyzlab.mountpoint.R.drawable.ic_logo), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}
