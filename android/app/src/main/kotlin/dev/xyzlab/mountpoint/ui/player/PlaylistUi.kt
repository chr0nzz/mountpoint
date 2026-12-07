package dev.xyzlab.mountpoint.ui.player

import dev.xyzlab.mountpoint.media.album
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import dev.xyzlab.mountpoint.data.Location
import dev.xyzlab.mountpoint.media.MediaUri
import dev.xyzlab.mountpoint.media.PlaylistDoc
import dev.xyzlab.mountpoint.media.PlaylistSong
import dev.xyzlab.mountpoint.media.label
import dev.xyzlab.mountpoint.ui.AppViewModel
import dev.xyzlab.mountpoint.ui.Load
import dev.xyzlab.mountpoint.ui.components.Empty
import dev.xyzlab.mountpoint.ui.components.Tile
import dev.xyzlab.mountpoint.ui.icons.MpIcons
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableCollectionItemScope
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

private fun <T> keyed(list: List<T>, id: (T) -> String): List<Pair<String, T>> {
    val seen = HashMap<String, Int>()
    return list.map { item ->
        val base = id(item)
        val n = seen.merge(base, 1, Int::plus)!!
        "$base#$n" to item
    }
}

@Composable
private fun Handle(scope: ReorderableCollectionItemScope, onStart: () -> Unit, onStop: () -> Unit) {
    with(scope) {
        IconButton(onClick = {}, modifier = Modifier.draggableHandle(onDragStarted = { onStart() }, onDragStopped = { onStop() })) {
            Icon(MpIcons.Drag, "Reorder", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Removable(enabled: Boolean, onRemove: () -> Unit, content: @Composable () -> Unit) {
    val swipe = rememberSwipeToDismissBoxState()
    SwipeToDismissBox(
        state = swipe,
        enableDismissFromStartToEnd = false,
        gesturesEnabled = enabled,
        onDismiss = { if (it == SwipeToDismissBoxValue.EndToStart) onRemove() },
        backgroundContent = {
            Box(Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.errorContainer).padding(horizontal = 20.dp), contentAlignment = Alignment.CenterEnd) {
                Icon(MpIcons.Trash, "Remove", tint = MaterialTheme.colorScheme.onErrorContainer)
            }
        },
    ) { content() }
}

@Composable
fun QueuePanel(vm: AppViewModel, queue: List<MediaItem>, current: Int) {
    var naming by remember { mutableStateOf(false) }
    if (naming) NamePlaylistDialog(queue.size, onDismiss = { naming = false }) { vm.createLocalPlaylist(it, queue); naming = false }
    var rows by remember(queue) { mutableStateOf(keyed(queue) { it.mediaId }) }
    var dragFrom by remember { mutableIntStateOf(-1) }
    val list = rememberLazyListState()
    val reorder = rememberReorderableLazyListState(list) { from, to ->
        rows = rows.toMutableList().apply { add(to.index - 1, removeAt(from.index - 1)) }
    }
    LazyColumn(Modifier.fillMaxSize(), state = list) {
        item(key = "header") {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${queue.size} song${if (queue.size == 1) "" else "s"}", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { naming = true }) { Text("Save as playlist") }
                TextButton(onClick = vm.music::clearUpNext, enabled = current < queue.size - 1) { Text("Clear") }
            }
        }
        itemsIndexed(rows, key = { _, r -> r.first }) { i, (key, item) ->
            ReorderableItem(reorder, key = key) { dragging ->
                val playing = i == current
                Removable(enabled = !playing && dragFrom < 0, onRemove = { vm.music.remove(i) }) {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                            .background(if (dragging) MaterialTheme.colorScheme.surfaceContainerHighest else if (playing) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)
                            .clickable { vm.music.jump(i) }.padding(start = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("${i + 1}", Modifier.width(28.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                            Text(item.mediaMetadata.label(), maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (playing) FontWeight.SemiBold else FontWeight.Normal)
                            val sub = item.mediaMetadata.artist?.toString() ?: item.mediaMetadata.album()
                            if (!sub.isNullOrEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Handle(this@ReorderableItem, onStart = { dragFrom = i }, onStop = {
                            val to = rows.indexOfFirst { it.first == key }
                            if (dragFrom >= 0 && to >= 0 && to != dragFrom) vm.music.move(dragFrom, to)
                            dragFrom = -1
                        })
                    }
                }
            }
        }
    }
}

@Composable
fun NamePlaylistDialog(count: Int, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue("Playlist", androidx.compose.ui.text.TextRange(0, 8))) }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New playlist") },
        text = {
            OutlinedTextField(
                name, { name = it }, androidx.compose.ui.Modifier.focusRequester(focus), singleLine = true,
                supportingText = { Text("$count song${if (count == 1) "" else "s"}") },
            )
        },
        confirmButton = { TextButton(enabled = name.text.isNotBlank(), onClick = { onSave(name.text) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToPlaylistSheet(vm: AppViewModel, items: List<MediaItem>, onDismiss: () -> Unit) {
    val playlists by vm.localPlaylists.collectAsState()
    var naming by remember { mutableStateOf(false) }
    if (naming) {
        NamePlaylistDialog(items.size, onDismiss = { naming = false }) { name -> vm.createLocalPlaylist(name, items); naming = false; onDismiss() }
        return
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(bottom = 24.dp)) {
            Text("Add ${if (items.size == 1) items[0].mediaMetadata.label() else "${items.size} songs"} to a playlist", Modifier.padding(horizontal = 24.dp, vertical = 4.dp), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            SheetRow(MpIcons.Plus, "New playlist…", null) { naming = true }
            playlists.forEach { p ->
                SheetRow(MpIcons.Playlist, p.name, "${p.count} song${if (p.count == 1) "" else "s"}") { vm.addToLocalPlaylist(p, items); onDismiss() }
            }
        }
    }
}

@Composable
private fun SheetRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Icon(icon, null)
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PlaylistScreen(vm: AppViewModel, start: Location, onBack: () -> Unit, onOpenPlayer: () -> Unit) {
    var location by remember { mutableStateOf(start) }
    val server = vm.server(location.serverId)
    var load by remember { mutableStateOf<Load<PlaylistDoc>>(Load.Loading) }
    var reload by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf(false) }
    var rows by remember { mutableStateOf<List<Pair<String, PlaylistSong>>>(emptyList()) }
    var saving by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(location, reload) {
        if (server == null) { load = Load.Failed("This server was removed"); return@LaunchedEffect }
        load = Load.Loading
        load = vm.openPlaylist(server, location)
    }
    BackHandler(editing) { editing = false }

    val doc = (load as? Load.Ready)?.value
    val list = rememberLazyListState()
    val reorder = rememberReorderableLazyListState(list) { from, to ->
        rows = rows.toMutableList().apply { add(to.index - 1, removeAt(from.index - 1)) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { if (editing) editing = false else onBack() }) { Icon(if (editing) MpIcons.Close else MpIcons.Back, if (editing) "Cancel" else "Back") }
                },
                title = {
                    Column {
                        Text(if (editing) "Edit playlist" else doc?.name ?: location.name.substringBeforeLast('.'), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (doc != null) {
                            val songs = if (editing) rows.map { it.second } else doc.songs
                            val missing = songs.count { !it.found }
                            Text(
                                "${songs.size} song${if (songs.size == 1) "" else "s"}" + if (missing > 0) " · $missing not found" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                actions = {
                    if (editing) {
                        TextButton(enabled = !saving && doc != null, onClick = {
                            val d = doc ?: return@TextButton
                            saving = true
                            scope.launch {
                                vm.savePlaylist(d, rows.map { it.second })
                                    .onSuccess { load = Load.Ready(it); editing = false; vm.notify("Saved ${it.name}") }
                                    .onFailure { vm.notify(it.message ?: "Could not save") }
                                saving = false
                            }
                        }) { Text(if (saving) "Saving…" else "Save") }
                    } else if (doc != null) {
                        IconButton(onClick = { rows = keyed(doc.songs) { it.entry.path }; editing = true }) { Icon(MpIcons.Edit, "Edit") }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(MpIcons.More, "More") }
                            DropdownMenu(menu, { menu = false }) {
                                DropdownMenuItem(text = { Text("Play next") }, leadingIcon = { Icon(MpIcons.PlayNext, null) }, onClick = { menu = false; vm.enqueuePlaylist(doc, true) })
                                DropdownMenuItem(text = { Text("Add to queue") }, leadingIcon = { Icon(MpIcons.Queue, null) }, onClick = { menu = false; vm.enqueuePlaylist(doc, false) })
                                DropdownMenuItem(text = { Text("Rename") }, leadingIcon = { Icon(MpIcons.Edit, null) }, onClick = { menu = false; renaming = true })
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (val l = load) {
                Load.Loading -> LinearWavyProgressIndicator(Modifier.align(Alignment.Center).padding(48.dp))
                is Load.Failed -> Empty(MpIcons.Playlist, "Can't open this playlist", l.reason) { Button(onClick = { reload++ }) { Text("Try again") } }
                is Load.Ready -> {
                    val d = l.value
                    val shown = if (editing) rows else keyed(d.songs) { it.entry.path }
                    if (shown.isEmpty() && !editing) {
                        Empty(MpIcons.Playlist, "Empty playlist", "Add songs from a folder with Add to playlist.")
                    } else {
                        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                            item(key = "header") {
                                if (!editing) {
                                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Button(onClick = { vm.playPlaylist(d); onOpenPlayer() }, Modifier.weight(1f)) { Icon(MpIcons.Play, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Play") }
                                        FilledTonalButton(onClick = { vm.playPlaylist(d, shuffle = true); onOpenPlayer() }, Modifier.weight(1f)) { Icon(MpIcons.Shuffle, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Shuffle") }
                                    }
                                } else {
                                    Text("Drag to reorder, swipe left to remove.", Modifier.padding(8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            itemsIndexed(shown, key = { _, r -> r.first }) { i, (key, song) ->
                                ReorderableItem(reorder, key = key, enabled = editing) { dragging ->
                                    Removable(enabled = editing, onRemove = { rows = rows.filterNot { it.first == key } }) {
                                        Row(
                                            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                                .background(if (dragging) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surface)
                                                .clickable(enabled = !editing && song.found) { vm.playPlaylist(d, d.songs.indexOf(song)); onOpenPlayer() }
                                                .padding(start = 8.dp, top = 4.dp, bottom = 4.dp, end = if (editing) 0.dp else 8.dp)
                                                .alpha(if (song.found) 1f else 0.45f),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            Tile(MpIcons.Music, MaterialTheme.colorScheme.primary, 36.dp, 18.dp)
                                            Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                                                Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text(
                                                    if (song.found) song.location?.parent()?.name ?: "" else "Not found",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = if (song.found) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            if (editing) Handle(this@ReorderableItem, onStart = {}, onStop = {})
                                        }
                                    }
                                }
                                if (i == shown.lastIndex) Spacer(Modifier.size(24.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    if (renaming && doc != null && server != null) {
        var text by remember { mutableStateOf(doc.name) }
        var error by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Rename playlist") },
            text = { OutlinedTextField(text, { text = it; error = null }, singleLine = true, isError = error != null, supportingText = error?.let { e -> { Text(e) } }) },
            confirmButton = {
                TextButton(enabled = text.isNotBlank(), onClick = {
                    scope.launch {
                        vm.renamePlaylist(doc, text)
                            .onSuccess { location = it; renaming = false }
                            .onFailure { error = it.message }
                    }
                }) { Text("Rename") }
            },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoriteSongsScreen(vm: AppViewModel, onBack: () -> Unit, onOpenPlayer: () -> Unit) {
    var naming by remember { mutableStateOf(false) }
    val songs by vm.favoriteSongs.collectAsState()
    val servers by vm.servers.collectAsState()
    val shown = songs.filter { s -> servers.any { it.id == s.serverId } }
    fun play(start: Int, shuffle: Boolean) {
        val items = vm.favoriteItems(shown)
        if (items.isEmpty()) return
        vm.music.play(items, if (shuffle) items.indices.random() else start)
        vm.music.connect { it.shuffleModeEnabled = shuffle }
        onOpenPlayer()
    }
    if (naming) NamePlaylistDialog(shown.size, onDismiss = { naming = false }) { vm.createLocalPlaylist(it, vm.favoriteItems(shown)); naming = false }
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(MpIcons.Back, "Back") } },
                title = {
                    Column {
                        Text("Favourite songs")
                        Text("${shown.size} song${if (shown.size == 1) "" else "s"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                actions = {
                    if (shown.isNotEmpty()) TextButton(onClick = { naming = true }) { Text("Save as playlist") }
                },
            )
        },
    ) { padding ->
        if (shown.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding)) {
                Empty(MpIcons.Heart, "No favourite songs yet", "Tap the heart in the player, or long-press songs and pick Add to favourite songs.")
            }
            return@Scaffold
        }
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
            item(key = "header") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { play(0, false) }, Modifier.weight(1f)) { Icon(MpIcons.Play, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Play") }
                    FilledTonalButton(onClick = { play(0, true) }, Modifier.weight(1f)) { Icon(MpIcons.Shuffle, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Shuffle") }
                }
            }
            itemsIndexed(shown, key = { _, s -> s.serverId + s.share + s.path }) { i, s ->
                Removable(enabled = true, onRemove = { vm.removeFavoriteSong(s) }) {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surface)
                            .clickable { play(i, false) }.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Tile(MpIcons.Music, MaterialTheme.colorScheme.primary, 36.dp, 18.dp)
                        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                            Text(s.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(listOf(s.artist, s.album).filter { it.isNotEmpty() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalPlaylistScreen(vm: AppViewModel, id: String, onBack: () -> Unit, onOpenPlayer: () -> Unit, onExport: () -> Unit) {
    val playlists by vm.localPlaylists.collectAsState()
    val playlist = playlists.firstOrNull { it.id == id }
    var editing by remember { mutableStateOf(false) }
    var rows by remember { mutableStateOf<List<Pair<String, dev.xyzlab.mountpoint.media.PlaylistItem>>>(emptyList()) }
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    BackHandler(editing) { editing = false }
    if (playlist == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val items = remember(playlist.items) { dev.xyzlab.mountpoint.media.LocalPlaylists.decode(playlist.items) }
    fun play(start: Int, shuffle: Boolean) {
        val media = vm.localMedia(items)
        if (media.isEmpty()) return
        vm.music.play(media, if (shuffle) media.indices.random() else start.coerceIn(0, media.size - 1))
        vm.music.connect { it.shuffleModeEnabled = shuffle }
        onOpenPlayer()
    }
    val list = rememberLazyListState()
    val reorder = rememberReorderableLazyListState(list) { from, to ->
        rows = rows.toMutableList().apply { add(to.index - 1, removeAt(from.index - 1)) }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = { if (editing) editing = false else onBack() }) { Icon(if (editing) MpIcons.Close else MpIcons.Back, if (editing) "Cancel" else "Back") } },
                title = {
                    Column {
                        Text(if (editing) "Edit playlist" else playlist.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val n = if (editing) rows.size else items.size
                        Text("$n song${if (n == 1) "" else "s"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                actions = {
                    if (editing) {
                        TextButton(onClick = { vm.saveLocalPlaylist(playlist, rows.map { it.second }); editing = false }) { Text("Save") }
                    } else {
                        IconButton(onClick = { rows = keyed(items) { it.path }; editing = true }) { Icon(MpIcons.Edit, "Edit") }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(MpIcons.More, "More") }
                            DropdownMenu(menu, { menu = false }) {
                                DropdownMenuItem(text = { Text("Play next") }, leadingIcon = { Icon(MpIcons.PlayNext, null) }, onClick = { menu = false; vm.music.enqueue(vm.localMedia(items), true); vm.notify("Playing next: ${playlist.name}") })
                                DropdownMenuItem(text = { Text("Add to queue") }, leadingIcon = { Icon(MpIcons.Queue, null) }, onClick = { menu = false; vm.music.enqueue(vm.localMedia(items), false); vm.notify("Added to queue: ${playlist.name}") })
                                DropdownMenuItem(text = { Text("Rename") }, leadingIcon = { Icon(MpIcons.Edit, null) }, onClick = { menu = false; renaming = true })
                                DropdownMenuItem(text = { Text("Export to server…") }, leadingIcon = { Icon(MpIcons.Server, null) }, onClick = { menu = false; vm.preparePlaylist(vm.localMedia(items)); onExport() })
                                DropdownMenuItem(text = { Text("Delete playlist") }, leadingIcon = { Icon(MpIcons.Trash, null) }, onClick = { menu = false; deleting = true })
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        val shown = if (editing) rows else keyed(items) { it.path }
        if (shown.isEmpty() && !editing) {
            Box(Modifier.fillMaxSize().padding(padding)) { Empty(MpIcons.Playlist, "Empty playlist", "Long-press songs and pick Add to playlist.") }
            return@Scaffold
        }
        LazyColumn(Modifier.fillMaxSize().padding(padding), state = list, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
            item(key = "header") {
                if (!editing) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = { play(0, false) }, Modifier.weight(1f)) { Icon(MpIcons.Play, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Play") }
                        FilledTonalButton(onClick = { play(0, true) }, Modifier.weight(1f)) { Icon(MpIcons.Shuffle, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Shuffle") }
                    }
                } else {
                    Text("Drag to reorder, swipe left to remove.", Modifier.padding(8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            itemsIndexed(shown, key = { _, r -> r.first }) { i, (key, song) ->
                ReorderableItem(reorder, key = key, enabled = editing) { dragging ->
                    Removable(enabled = editing, onRemove = { rows = rows.filterNot { it.first == key } }) {
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                .background(if (dragging) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surface)
                                .clickable(enabled = !editing) { play(i, false) }
                                .padding(start = 8.dp, top = 4.dp, bottom = 4.dp, end = if (editing) 0.dp else 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Tile(MpIcons.Music, MaterialTheme.colorScheme.primary, 36.dp, 18.dp)
                            Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                                Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(listOf(song.artist, song.album).filter { it.isNotEmpty() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (editing) Handle(this@ReorderableItem, onStart = {}, onStop = {})
                        }
                    }
                }
            }
        }
    }
    if (renaming) {
        var text by remember { mutableStateOf(playlist.name) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Rename playlist") },
            text = { OutlinedTextField(text, { text = it }, singleLine = true) },
            confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { vm.saveLocalPlaylist(playlist, items, text); renaming = false }) { Text("Rename") } },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } },
        )
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Delete ${playlist.name}?") },
            text = { Text("The songs stay on your server.") },
            confirmButton = { TextButton(onClick = { deleting = false; vm.deleteLocalPlaylist(playlist) }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } },
        )
    }
}
