package dev.xyzlab.mountpoint.ui.browse

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.activity.compose.BackHandler
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import dev.xyzlab.mountpoint.transfer.Pick
import dev.xyzlab.mountpoint.transfer.Target
import dev.xyzlab.mountpoint.ui.transfer.ActionSheet
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.xyzlab.mountpoint.data.FileKind
import dev.xyzlab.mountpoint.data.KindFilter
import dev.xyzlab.mountpoint.data.Listing
import dev.xyzlab.mountpoint.data.Location
import dev.xyzlab.mountpoint.data.RemoteFile
import dev.xyzlab.mountpoint.data.Server
import dev.xyzlab.mountpoint.data.Settings
import dev.xyzlab.mountpoint.data.SortOrder
import dev.xyzlab.mountpoint.data.ViewMode
import dev.xyzlab.mountpoint.smb.RemoteImage
import dev.xyzlab.mountpoint.ui.AppViewModel
import dev.xyzlab.mountpoint.ui.Load
import dev.xyzlab.mountpoint.ui.components.Empty
import dev.xyzlab.mountpoint.ui.components.KindTile
import dev.xyzlab.mountpoint.ui.icons.MpIcons
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FolderScreen(
    vm: AppViewModel,
    location: Location,
    onBack: () -> Unit,
    onFolder: (Location) -> Unit,
    onFile: ((Server, Location, RemoteFile, List<RemoteFile>) -> Unit)? = null,
    onCopy: () -> Unit = {},
) {
    val server = vm.server(location.serverId)
    val settings by vm.settings.collectAsState()
    val s = settings ?: Settings()
    var load by remember(location) { mutableStateOf<Load<List<RemoteFile>>>(Load.Loading) }
    var refreshing by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var filter by rememberSaveable { mutableStateOf(KindFilter.All) }
    var menu by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf<RemoteFile?>(null) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val search by vm.search.collectAsState()
    val favorites by vm.favorites.collectAsState()
    val isFavorite = favorites.any { it.location == location }
    val scope = rememberCoroutineScope()
    val selection by vm.selection.collectAsState()
    var picked by remember(location) { mutableStateOf(setOf<String>()) }
    var sheet by remember { mutableStateOf<List<Pick>?>(null) }
    val selecting = picked.isNotEmpty()
    val loaded = (load as? Load.Ready)?.value.orEmpty()
    fun picks(paths: Set<String>) = if (server == null) emptyList() else loaded.filter { it.path in paths }.map { Pick(server, location.copy(path = it.path), it) }
    BackHandler(selecting) { picked = emptySet() }
    val selectedPath = selection?.takeIf { it.location.serverId == location.serverId && it.location.share == location.share }?.location?.path

    LaunchedEffect(location, reload) {
        if (server == null) { load = Load.Failed("This server was removed"); return@LaunchedEffect }
        if (reload == 0) load = Load.Loading
        load = vm.list(server, location)
        refreshing = false
    }

    LaunchedEffect(location) { vm.touch(location, true) }

    fun toggle(file: RemoteFile) {
        picked = if (file.path in picked) picked - file.path else picked + file.path
    }

    fun open(file: RemoteFile, all: List<RemoteFile>) {
        if (selecting) { toggle(file); return }
        val target = location.copy(path = file.path)
        if (file.isDirectory) onFolder(target) else if (server != null) {
            vm.touch(target, false)
            onFile?.invoke(server, target, file, all) ?: run { info = file }
        }
    }

    Scaffold(
        topBar = {
            if (selecting) TopAppBar(
                navigationIcon = { IconButton(onClick = { picked = emptySet() }) { Icon(MpIcons.Close, "Clear selection") } },
                title = { Text("${picked.size} selected") },
                actions = {
                    IconButton(onClick = { picked = loaded.filter { s.showHidden || !it.hidden }.map { it.path }.toSet() }) { Icon(MpIcons.Check, "Select all") }
                    IconButton(onClick = { vm.transfer(Target.Share, picks(picked)); picked = emptySet() }) { Icon(MpIcons.Share, "Share") }
                    IconButton(onClick = { sheet = picks(picked) }) { Icon(MpIcons.More, "More") }
                },
            ) else TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(MpIcons.Back, "Back") } },
                title = {
                    Column {
                        Text(location.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOfNotNull(server?.name).plus(location.crumbs.dropLast(1)).joinToString(" › "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { searching = !searching; if (!searching) vm.clearSearch() }) { Icon(MpIcons.Search, "Search") }
                    IconButton(onClick = { vm.updateSettings { it.copy(view = if (it.view == ViewMode.List) ViewMode.Grid else ViewMode.List) } }) {
                        Icon(if (s.view == ViewMode.List) MpIcons.Grid else MpIcons.List, if (s.view == ViewMode.List) "Grid" else "List")
                    }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(MpIcons.More, "More") }
                        DropdownMenu(menu, { menu = false }) {
                            SortOrder.entries.forEach { o ->
                                DropdownMenuItem(
                                    text = { Text("Sort by ${o.label.lowercase()}") },
                                    trailingIcon = { if (s.sort == o) Icon(MpIcons.Check, null) },
                                    onClick = { vm.updateSettings { it.copy(sort = o, descending = if (it.sort == o) !it.descending else false) }; menu = false },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(if (s.showHidden) "Hide hidden files" else "Show hidden files") },
                                leadingIcon = { Icon(if (s.showHidden) MpIcons.EyeOff else MpIcons.Eye, null) },
                                onClick = { vm.updateSettings { it.copy(showHidden = !it.showHidden) }; menu = false },
                            )
                            DropdownMenuItem(
                                text = { Text(if (isFavorite) "Remove from favourites" else "Add to favourites") },
                                leadingIcon = { Icon(MpIcons.Heart, null) },
                                onClick = { vm.toggleFavorite(location); menu = false },
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (searching && server != null) {
                Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(query, { query = it }, Modifier.weight(1f), placeholder = { Text("Search ${location.name}") }, singleLine = true, shape = RoundedCornerShape(28.dp))
                    if (search.running) Button(onClick = vm::stopSearch) { Text("Stop") }
                    else Button(onClick = { vm.startSearch(server, location, query) }, enabled = query.isNotBlank()) { Text("Find") }
                }
                if (search.running) {
                    LinearWavyProgressIndicator(Modifier.fillMaxWidth().padding(16.dp, 8.dp))
                }
                if (search.query.isNotEmpty()) {
                    Text(
                        "${search.results.size} found in ${search.folders} folders",
                        Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(search.results, key = { it.second.path }) { (loc, f) ->
                            FileRow(f, subtitle = loc.parent()?.let { p -> p.crumbs.joinToString(" › ") } ?: "", onClick = {
                                if (f.isDirectory) onFolder(loc) else { vm.touch(loc, false); onFile?.invoke(server, loc, f, listOf(f)) ?: run { info = f } }
                            }, onLong = { info = f })
                        }
                    }
                    return@Column
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KindFilter.entries.forEach { k ->
                    FilterChip(
                        selected = filter == k,
                        onClick = { filter = k },
                        label = { Text(k.label) },
                        leadingIcon = if (filter == k) { { Icon(MpIcons.Check, null, Modifier.size(16.dp)) } } else null,
                    )
                }
            }
            PullToRefreshBox(isRefreshing = refreshing, onRefresh = { refreshing = true; reload++ }, modifier = Modifier.fillMaxSize()) {
                when (val l = load) {
                    Load.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LinearWavyProgressIndicator(Modifier.padding(48.dp)) }
                    is Load.Failed -> Empty(MpIcons.Server, "Can't open this folder", l.reason) {
                        Button(onClick = { reload++ }) { Text("Try again") }
                    }
                    is Load.Ready -> {
                        val files = Listing.arrange(l.value, s.sort, s.descending, s.showHidden, filter)
                        if (files.isEmpty()) Empty(MpIcons.Folder, "Nothing here", if (filter == KindFilter.All) "This folder is empty." else "No ${filter.label.lowercase()} in this folder.")
                        else if (s.view == ViewMode.List) {
                            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                                items(files, key = { it.path }) { f ->
                                    FileRow(f, subtitle = describe(f), onClick = { open(f, files) }, onLong = { toggle(f) }, selected = f.path == selectedPath || f.path in picked, checked = if (selecting) f.path in picked else null)
                                }
                            }
                        } else {
                            LazyVerticalGrid(GridCells.Adaptive(112.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(4.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                items(files, key = { it.path }) { f ->
                                    GridCell(server, location, f, onClick = { open(f, files) }, onLong = { toggle(f) }, selected = f.path == selectedPath || f.path in picked, checked = if (selecting) f.path in picked else null)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    sheet?.let { list ->
        ActionSheet(
            vm, list,
            onDismiss = { sheet = null; picked = emptySet() },
            onCopy = { vm.prepareCopy(list); onCopy() },
            onInfo = if (list.size == 1) ({ info = list[0].file }) else null,
        )
    }

    info?.let { f ->
        ModalBottomSheet(onDismissRequest = { info = null }) {
            Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    KindTile(f.kind, name = f.name)
                    Text(f.name, style = MaterialTheme.typography.titleMedium)
                }
                InfoLine("Where", (listOfNotNull(server?.name) + location.crumbs).joinToString(" › "))
                if (!f.isDirectory) InfoLine("Size", Listing.size(f.size))
                InfoLine("Modified", DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(f.modified)))
                if (f.isDirectory) {
                    val loc = location.copy(path = f.path)
                    TextButton(onClick = { vm.toggleFavorite(loc); info = null }) {
                        Text(if (favorites.any { it.location == loc }) "Remove from favourites" else "Add to favourites")
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row {
        Text(label, Modifier.weight(0.35f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.weight(0.65f))
    }
}

private fun describe(f: RemoteFile): String {
    val date = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(f.modified))
    return if (f.isDirectory) date else "${Listing.size(f.size)} · $date"
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileRow(f: RemoteFile, subtitle: String, onClick: () -> Unit, onLong: () -> Unit, selected: Boolean = false, checked: Boolean? = null) {
    Row(
        Modifier.fillMaxWidth().then(if (selected) Modifier.padding(horizontal = 8.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.primaryContainer) else Modifier).combinedClickableCompat(onClick, onLong).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        KindTile(f.kind, name = f.name)
        Column(Modifier.weight(1f)) {
            Text(f.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotEmpty()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (checked != null) Checkbox(checked, null)
    }
}

@OptIn(ExperimentalFoundationApi::class)
fun Modifier.combinedClickableCompat(onClick: () -> Unit, onLong: () -> Unit) = combinedClickable(onClick = onClick, onLongClick = onLong)

@Composable
private fun GridCell(server: Server?, location: Location, f: RemoteFile, onClick: () -> Unit, onLong: () -> Unit, selected: Boolean = false, checked: Boolean? = null) {
    Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(8.dp)).then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp)) else Modifier).background(MaterialTheme.colorScheme.surfaceContainerHigh).combinedClickableCompat(onClick, onLong)) {
        if (f.kind == FileKind.Image && server != null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { KindTile(f.kind, 36.dp, f.name) }
            AsyncImage(
                model = RemoteImage(server, location.copy(path = f.path), f.modified),
                contentDescription = f.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.SpaceBetween) {
                KindTile(f.kind, 36.dp, f.name)
                Text(f.name, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (checked != null) {
            Box(
                Modifier.align(Alignment.BottomEnd).padding(6.dp).size(24.dp).clip(androidx.compose.foundation.shape.CircleShape)
                    .background(if (checked) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.3f))
                    .border(1.5.dp, androidx.compose.ui.graphics.Color.White, androidx.compose.foundation.shape.CircleShape),
                contentAlignment = Alignment.Center,
            ) { if (checked) Icon(MpIcons.Check, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onPrimary) }
        }
    }
}
