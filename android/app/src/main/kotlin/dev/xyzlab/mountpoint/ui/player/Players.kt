package dev.xyzlab.mountpoint.ui.player

import dev.xyzlab.mountpoint.media.album
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.TextButton
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import coil3.compose.AsyncImage
import dev.xyzlab.mountpoint.data.FileKind
import dev.xyzlab.mountpoint.data.Listing
import dev.xyzlab.mountpoint.data.Location
import dev.xyzlab.mountpoint.data.RemoteFile
import dev.xyzlab.mountpoint.data.Server
import dev.xyzlab.mountpoint.media.LyricLine
import dev.xyzlab.mountpoint.media.Lyrics
import dev.xyzlab.mountpoint.media.label
import dev.xyzlab.mountpoint.playon.PlayOn
import dev.xyzlab.mountpoint.media.clock
import dev.xyzlab.mountpoint.smb.RemoteImage
import dev.xyzlab.mountpoint.transfer.Pick
import dev.xyzlab.mountpoint.transfer.Plan
import dev.xyzlab.mountpoint.transfer.Target
import dev.xyzlab.mountpoint.ui.AppViewModel
import dev.xyzlab.mountpoint.ui.Load
import dev.xyzlab.mountpoint.ui.components.Empty
import dev.xyzlab.mountpoint.ui.components.KindTile
import dev.xyzlab.mountpoint.ui.icons.MpIcons
import dev.xyzlab.mountpoint.ui.transfer.rememberNotificationAsk
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@Composable
private fun ZoomableImage(model: Any, description: String, onZoom: (Boolean) -> Unit, onTap: () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier.fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = { tap ->
                        if (scale > 1f) { scale = 1f; offset = Offset.Zero } else { scale = 2.5f; offset = (Offset(size.width / 2f, size.height / 2f) - tap) * 1.5f }
                        onZoom(scale > 1f)
                    },
                )
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val zoom = event.calculateZoom()
                        val pinching = event.changes.count { it.pressed } > 1
                        if (pinching || scale > 1f) {
                            val next = (scale * zoom).coerceIn(1f, 6f)
                            scale = next
                            offset = if (next == 1f) Offset.Zero else offset + event.calculatePan()
                            onZoom(next > 1f)
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = model,
            contentDescription = description,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PhotoViewer(vm: AppViewModel, folder: Location, start: String, onBack: () -> Unit) {
    val server = vm.server(folder.serverId)
    var photos by remember { mutableStateOf<Load<List<RemoteFile>>>(Load.Loading) }
    val settings by vm.settings.collectAsState()
    LaunchedEffect(folder) {
        photos = if (server == null) Load.Failed("This server was removed") else when (val r = vm.list(server, folder)) {
            is Load.Ready -> Load.Ready(r.value.filter { it.kind == FileKind.Image && (settings?.showHidden == true || !it.hidden) }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }))
            else -> r
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when (val p = photos) {
            Load.Loading -> LinearWavyProgressIndicator(Modifier.align(Alignment.Center))
            is Load.Failed -> Empty(MpIcons.Image, "Can't open these photos", p.reason)
            is Load.Ready -> if (server != null && p.value.isNotEmpty()) {
                val ask = rememberNotificationAsk()
                Gallery(
                    photos = p.value,
                    start = start,
                    crumbs = (listOf(server.name) + folder.crumbs).joinToString(" › "),
                    model = { f -> RemoteImage(server, folder.copy(path = f.path), f.modified) },
                    onShown = { f -> vm.touch(folder.copy(path = f.path), false) },
                    onBack = onBack,
                ) { current ->
                    val pick = listOf(Pick(server, folder.copy(path = current.path), current))
                    IconButton(onClick = { ask(); vm.transfer(Target.Share, pick) }) { Icon(MpIcons.Share, "Share", tint = Color.White) }
                    IconButton(onClick = { ask(); vm.transfer(Target.Gallery, pick) }) { Icon(MpIcons.Download, "Save to Pictures", tint = Color.White) }
                    IconButton(onClick = { ask(); vm.transfer(Target.Offline, pick) }) { Icon(MpIcons.Offline, "Keep offline", tint = Color.White) }
                }
            }
        }
    }
}

@Composable
fun OfflinePhotoViewer(vm: AppViewModel, folder: Location, start: String, onBack: () -> Unit) {
    val all by vm.offline.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefix = if (folder.path.isEmpty()) "" else folder.path + "/"
    val files = all.filter { it.serverId == folder.serverId && it.share == folder.share && it.path.startsWith(prefix) && !it.path.removePrefix(prefix).contains('/') && FileKind.of(it.name, false) == FileKind.Image && java.io.File(it.localPath).exists() }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    val photos = files.map { RemoteFile(it.name, it.path, false, it.size, it.modified, false) }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (photos.isEmpty()) {
            Empty(MpIcons.Image, "No offline photos here", "")
            return@Box
        }
        Gallery(
            photos = photos,
            start = start,
            crumbs = (listOfNotNull(vm.server(folder.serverId)?.name) + folder.crumbs).joinToString(" › ") + " · On this phone",
            model = { f -> java.io.File(files.first { it.path == f.path }.localPath) },
            onShown = {},
            onBack = onBack,
        ) { current ->
            val file = files.firstOrNull { it.path == current.path }
            IconButton(onClick = {
                val uri = file?.let { vm.offlineUri(it) } ?: return@IconButton
                val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType(Plan.mime(current.name)).putExtra(android.content.Intent.EXTRA_STREAM, uri).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                context.startActivity(android.content.Intent.createChooser(send, null))
            }) { Icon(MpIcons.Share, "Share", tint = Color.White) }
            IconButton(onClick = { file?.let { vm.removeOffline(it) } }) { Icon(MpIcons.Trash, "Remove from phone", tint = Color.White) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Gallery(
    photos: List<RemoteFile>,
    start: String,
    crumbs: String,
    model: (RemoteFile) -> Any,
    onShown: (RemoteFile) -> Unit,
    onBack: () -> Unit,
    actions: @Composable (RemoteFile) -> Unit,
) {
    val first = photos.indexOfFirst { it.name == start }.coerceAtLeast(0)
    val pager = rememberPagerState(first) { photos.size }
    val strip = rememberLazyListState(first)
    val scope = rememberCoroutineScope()
    var chrome by remember { mutableStateOf(true) }
    var zoomed by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    val current = photos[pager.currentPage.coerceIn(0, photos.size - 1)]
    LaunchedEffect(pager.currentPage) { strip.animateScrollToItem((pager.currentPage - 2).coerceAtLeast(0)); onShown(current) }

    val filmstrip: @Composable () -> Unit = {
        LazyRow(state = strip, horizontalArrangement = Arrangement.spacedBy(3.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp)) {
            itemsIndexed(photos, key = { _, f -> f.path }) { i, f ->
                AsyncImage(
                    model = model(f),
                    contentDescription = f.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(if (i == pager.currentPage) 52.dp else 40.dp, 52.dp).clip(RoundedCornerShape(6.dp))
                        .then(if (i == pager.currentPage) Modifier.border(2.dp, Color.White, RoundedCornerShape(6.dp)) else Modifier)
                        .clickable { scope.launch { pager.animateScrollToPage(i) } },
                )
            }
        }
    }
    val hinge = dev.xyzlab.mountpoint.ui.components.tabletopHinge()
    if (hinge != null) {
        dev.xyzlab.mountpoint.ui.components.TabletopLayout(hinge, top = {
            HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !zoomed, beyondViewportPageCount = 1) { page ->
                val f = photos[page]
                ZoomableImage(model(f), f.name, onZoom = { zoomed = it }, onTap = {})
            }
        }) {
            Column(Modifier.fillMaxSize().navigationBarsPadding().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(MpIcons.Back, "Back", tint = Color.White) }
                    Column(Modifier.weight(1f)) {
                        Text(current.name, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${pager.currentPage + 1} of ${photos.size} · " + Listing.size(current.size) + " · " + DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(current.modified)), style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                filmstrip()
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) { actions(current) }
            }
        }
        return
    }

    HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !zoomed, beyondViewportPageCount = 1) { page ->
        val f = photos[page]
        ZoomableImage(model(f), f.name, onZoom = { zoomed = it }, onTap = { chrome = !chrome })
    }
    AnimatedVisibility(chrome, enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.fillMaxSize()) {
            TopAppBar(
                modifier = Modifier.background(Color.Black.copy(alpha = 0.45f)),
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, titleContentColor = Color.White, navigationIconContentColor = Color.White, actionIconContentColor = Color.White),
                navigationIcon = { IconButton(onClick = onBack) { Icon(MpIcons.Back, "Back") } },
                title = {
                    Column {
                        Text(current.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${pager.currentPage + 1} of ${photos.size}", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.7f))
                    }
                },
                actions = { IconButton(onClick = { info = !info }) { Icon(MpIcons.Info, "Info") } },
            )
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.45f)).navigationBarsPadding().padding(vertical = 8.dp)) {
                if (info) {
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                        Text(Listing.size(current.size) + " · " + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(current.modified)), color = Color.White)
                        Text(crumbs, color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall)
                    }
                }
                filmstrip()
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    actions(current)
                }
            }
        }
    }
}

@Composable
fun Artwork(model: Any?, modifier: Modifier, corner: Int = 28) {
    Box(modifier.clip(RoundedCornerShape(corner.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
        Icon(MpIcons.Music, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (model != null) AsyncImage(model = model, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

@Composable
fun MiniPlayer(vm: AppViewModel, onOpen: () -> Unit) {
    val state by vm.music.state.collectAsState()
    if (!state.active) return
    Surface(
        Modifier.padding(horizontal = 10.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(onClick = onOpen),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Box {
            Row(Modifier.padding(start = 8.dp, end = 6.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Artwork(state.metadata.artworkData ?: state.metadata.artworkUri, Modifier.size(48.dp), 12)
                Column(Modifier.weight(1f)) {
                    Text(state.metadata.label(), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(state.metadata.artist?.toString() ?: state.metadata.album() ?: "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                FilledTonalIconButton(onClick = vm.music::toggle, shape = RoundedCornerShape(14.dp)) { Icon(if (state.playing) MpIcons.Pause else MpIcons.Play, if (state.playing) "Pause" else "Play") }
                IconButton(onClick = vm.music::next) { Icon(MpIcons.Next, "Next") }
            }
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(state.fraction).height(3.dp).background(MaterialTheme.colorScheme.primary))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicScreen(vm: AppViewModel, onBack: () -> Unit, onOpenFolder: (dev.xyzlab.mountpoint.data.Location) -> Unit = {}) {
    val sleep by vm.sleep.collectAsState()
    var menu by remember { mutableStateOf(false) }
    val state by vm.music.state.collectAsState()
    val queue by vm.music.queue.collectAsState()
    val lyrics by vm.lyrics.collectAsState()
    val artColor = rememberArtColor(state.metadata.artworkData ?: state.metadata.artworkUri)
    val chapters by vm.chapters.collectAsState()
    LaunchedEffect(state.item?.mediaId) { vm.loadChapters(state.item) }
    val chapter = dev.xyzlab.mountpoint.media.Mp4Chapters.current(chapters, state.positionMs)
    val surface = MaterialTheme.colorScheme.surface
    val backdrop = androidx.compose.ui.graphics.Brush.verticalGradient(
        0f to (artColor?.let { androidx.compose.ui.graphics.lerp(surface, it, 0.55f) } ?: surface),
        0.75f to surface,
    )
    var panel by remember { mutableStateOf(0) }
    var dragging by remember { mutableStateOf<Float?>(null) }
    var playOnOpen by remember { mutableStateOf(false) }
    val playOn = vm.playOn
    val activeOutput by playOn.active.collectAsState()
    val outputs by playOn.outputs.collectAsState()
    LaunchedEffect(state.item?.mediaId, state.metadata.title, state.metadata.artist, state.durationMs > 0) { vm.loadLyrics(state.item?.mediaId, state.metadata, state.durationMs) }
    LaunchedEffect(Unit) { vm.playOnRequest.collect { if (it) { playOnOpen = true; vm.playOnRequest.value = false } } }
    if (playOnOpen) {
        PlayOnSheet(
            playOn = playOn,
            subtitle = listOfNotNull(state.metadata.label().ifEmpty { null }, state.metadata.artist?.toString()).joinToString(" · "),
            volume = if (state.remote) state.volume else null,
            onVolume = { vm.music.setVolume(it) },
            onPick = { playOn.select(it.id) },
            onDismiss = { playOnOpen = false },
        )
    }

    val header: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(MpIcons.Down, "Close") }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Playing from", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text((state.metadata.subtitle ?: state.metadata.albumTitle)?.toString() ?: "", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (activeOutput != PlayOn.PHONE) {
                    Text("Playing on ${outputs.firstOrNull { it.id == activeOutput }?.name ?: "speaker"}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    if (sleep != null) Icon(MpIcons.Moon, "Sleep timer on", tint = MaterialTheme.colorScheme.primary) else Icon(MpIcons.More, "More")
                }
                DropdownMenu(menu, { menu = false }) {
                    Text("Sleep timer", Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    dev.xyzlab.mountpoint.media.SleepTimer.choices.forEach { m ->
                        DropdownMenuItem(text = { Text("$m minutes") }, onClick = { vm.sleepFor(m); menu = false })
                    }
                    DropdownMenuItem(text = { Text("End of song") }, trailingIcon = { if (sleep?.endOfSong == true) Icon(MpIcons.Check, null) }, onClick = { vm.sleepAtEnd(); menu = false })
                    if (sleep != null) DropdownMenuItem(text = { Text("Turn off timer") }, onClick = { vm.sleepOff(); menu = false })
                    androidx.compose.material3.HorizontalDivider()
                    Text("Speed", Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    dev.xyzlab.mountpoint.media.SleepTimer.speeds.forEach { sp ->
                        DropdownMenuItem(
                            text = { Text(dev.xyzlab.mountpoint.media.SleepTimer.speedLabel(sp)) },
                            trailingIcon = { if (kotlin.math.abs(state.speed - sp) < 0.01f) Icon(MpIcons.Check, null) },
                            onClick = { vm.music.speed(sp); menu = false },
                        )
                    }
                    androidx.compose.material3.HorizontalDivider()
                    DropdownMenuItem(text = { Text("Stop playing") }, leadingIcon = { Icon(MpIcons.Close, null) }, onClick = { menu = false; vm.music.stop(); onBack() })
                }
            }
        }
        sleep?.let { s ->
            Text(
                if (s.endOfSong) "Stops at the end of this song" else "Stops in ${(((s.deadline ?: 0) - System.currentTimeMillis()) / 60_000 + 1).coerceAtLeast(1)} min",
                Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
            )
        }
    }
    val media: @Composable (Modifier) -> Unit = { modifier ->
        Box(modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
            when (panel) {
                1 -> if (state.book) ChapterList(chapters, chapter) { vm.music.seek(it) } else LyricsView(lyrics, state.positionMs) { vm.music.seek(it) }
                2 -> QueuePanel(vm, queue, state.index)
                else -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
                    SwipeArt(onNext = vm.music::next, onPrevious = vm.music::previous, modifier = Modifier.align(Alignment.CenterHorizontally).aspectRatio(1f)) {
                        Artwork(state.metadata.artworkData ?: state.metadata.artworkUri, Modifier.fillMaxSize(), 32)
                    }
                }
            }
        }
    }
    val controls: @Composable () -> Unit = {
        Column(Modifier.padding(horizontal = 24.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(state.metadata.label(), Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                FavoriteButton(vm, state.item, state.metadata)
            }
            val folder = state.item?.localConfiguration?.uri?.let { dev.xyzlab.mountpoint.media.MediaUri.parse(it) }?.parent()
            Text(
                listOfNotNull(state.metadata.artist?.toString(), state.metadata.album()).joinToString(" · "),
                Modifier.clickable(enabled = folder != null) { folder?.let(onOpenFolder) },
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (state.book && chapter >= 0) {
                Text("Chapter ${chapter + 1} of ${chapters.size} · ${chapters[chapter].title}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Spacer(Modifier.height(8.dp))
            Slider(
                value = dragging ?: state.fraction,
                onValueChange = { dragging = it },
                onValueChangeFinished = { dragging?.let { vm.music.seek((it * state.durationMs).toLong()) }; dragging = null },
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(clock(dragging?.let { (it * state.durationMs).toLong() } ?: state.positionMs), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(clock(state.durationMs), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                if (state.book) FilledTonalIconButton(onClick = vm.music::back, modifier = Modifier.size(56.dp)) { SkipIcon(forward = false) }
                else FilledTonalIconButton(onClick = vm.music::previous, modifier = Modifier.size(56.dp)) { Icon(MpIcons.Previous, "Previous") }
                FilledIconButton(onClick = vm.music::toggle, modifier = Modifier.size(width = 120.dp, height = 72.dp), shape = RoundedCornerShape(24.dp)) {
                    Icon(if (state.playing) MpIcons.Pause else MpIcons.Play, if (state.playing) "Pause" else "Play", Modifier.size(32.dp))
                }
                if (state.book) FilledTonalIconButton(onClick = vm.music::forward, modifier = Modifier.size(56.dp)) { SkipIcon(forward = true) }
                else FilledTonalIconButton(onClick = vm.music::next, modifier = Modifier.size(56.dp)) { Icon(MpIcons.Next, "Next") }
            }
            if (state.book) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { panel = if (panel == 1) 0 else 1 }) { Icon(MpIcons.Queue, "Chapters", tint = if (panel == 1) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) }
                IconButton(onClick = { playOnOpen = true }) { Icon(MpIcons.Cast, "Play on", tint = if (activeOutput != PlayOn.PHONE) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) }
                TextButton(onClick = {
                    val all = dev.xyzlab.mountpoint.media.SleepTimer.speeds
                    val i = all.indexOfFirst { kotlin.math.abs(it - state.speed) < 0.01f }
                    vm.music.speed(all[(i + 1) % all.size])
                }) { Text(dev.xyzlab.mountpoint.media.SleepTimer.speedLabel(state.speed), style = MaterialTheme.typography.titleMedium) }
            } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                IconButton(onClick = vm.music::shuffle) { Icon(MpIcons.Shuffle, "Shuffle", tint = if (state.shuffle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) }
                IconButton(onClick = { panel = if (panel == 1) 0 else 1 }) { Icon(MpIcons.Lyrics, "Lyrics", tint = if (panel == 1) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) }
                IconButton(onClick = { playOnOpen = true }) { Icon(MpIcons.Cast, "Play on", tint = if (activeOutput != PlayOn.PHONE) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) }
                IconButton(onClick = { panel = if (panel == 2) 0 else 2 }) { Icon(MpIcons.Queue, "Queue", tint = if (panel == 2) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) }
                IconButton(onClick = vm.music::repeat) {
                    Box {
                        Icon(MpIcons.Repeat, "Repeat", tint = if (state.repeat != Player.REPEAT_MODE_OFF) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        if (state.repeat == Player.REPEAT_MODE_ONE) Text("1", Modifier.align(Alignment.BottomEnd), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            val upcoming = if (panel == 2 || state.book) emptyList() else queue.withIndex().drop(state.index + 1).take(2)
            if (upcoming.isNotEmpty()) {
                Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    Text("Up next", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    upcoming.forEach { (i, item) ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { vm.music.jump(i) }.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(item.mediaMetadata.label(), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(item.mediaMetadata.artist?.toString() ?: "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
    val hinge = dev.xyzlab.mountpoint.ui.components.tabletopHinge()
    if (hinge != null && state.active) {
        dev.xyzlab.mountpoint.ui.components.TabletopLayout(hinge, Modifier.background(backdrop), top = {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                header()
                media(Modifier.weight(1f))
            }
        }) {
            Column(Modifier.fillMaxSize().navigationBarsPadding(), verticalArrangement = Arrangement.Center) { controls() }
        }
        return
    }
    Column(Modifier.fillMaxSize().background(backdrop).statusBarsPadding().navigationBarsPadding()) {
        header()
        if (!state.active) {
            Empty(MpIcons.Music, "Nothing playing", "Open a song in a folder to play the folder.")
            return@Column
        }
        media(Modifier.weight(1f))
        controls()
    }
}

@Composable
private fun LyricsView(lines: List<LyricLine>, position: Long, onSeek: (Long) -> Unit) {
    if (lines.isEmpty()) {
        Empty(MpIcons.Lyrics, "No lyrics", "None found online, and there's no .lrc file next to the song.")
        return
    }
    val synced = Lyrics.synced(lines)
    val current = if (synced) Lyrics.current(lines, position) else -1
    val list = rememberLazyListState()
    LaunchedEffect(current) { if (current >= 0) list.animateScrollToItem((current - 2).coerceAtLeast(0)) }
    LazyColumn(Modifier.fillMaxSize(), state = list, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        itemsIndexed(lines) { i, line ->
            Text(
                line.text.ifEmpty { "♪" },
                Modifier.fillMaxWidth().clickable(enabled = line.timeMs >= 0) { onSeek(line.timeMs) }.alpha(if (i == current || !synced) 1f else 0.45f),
                style = if (i == current) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
                fontWeight = if (i == current) FontWeight.Bold else FontWeight.Medium,
                textAlign = TextAlign.Start,
            )
        }
    }
}

@Composable
fun InlinePlayer(vm: AppViewModel, onExpand: () -> Unit, modifier: Modifier = Modifier) {
    val state by vm.music.state.collectAsState()
    var dragging by remember { mutableStateOf<Float?>(null) }
    var playOnOpen by remember { mutableStateOf(false) }
    val activeOutput by vm.playOn.active.collectAsState()
    val outputs by vm.playOn.outputs.collectAsState()
    if (playOnOpen) {
        PlayOnSheet(
            playOn = vm.playOn,
            subtitle = listOfNotNull(state.metadata.label().ifEmpty { null }, state.metadata.artist?.toString()).joinToString(" · "),
            volume = if (state.remote) state.volume else null,
            onVolume = { vm.music.setVolume(it) },
            onPick = { vm.playOn.select(it.id) },
            onDismiss = { playOnOpen = false },
        )
    }
    Column(modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 16.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Artwork(state.metadata.artworkData ?: state.metadata.artworkUri, Modifier.weight(1f, fill = false).widthIn(max = 420.dp).aspectRatio(1f).clickable(onClick = onExpand), 28)
        Spacer(Modifier.height(20.dp))
        Column(Modifier.widthIn(max = 520.dp).fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(state.metadata.label(), Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                FavoriteButton(vm, state.item, state.metadata)
            }
            Text(listOfNotNull(state.metadata.artist?.toString(), state.metadata.album()).joinToString(" · "), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (activeOutput != PlayOn.PHONE) {
                Text("Playing on ${outputs.firstOrNull { it.id == activeOutput }?.name ?: "speaker"}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
            Slider(
                value = dragging ?: state.fraction,
                onValueChange = { dragging = it },
                onValueChangeFinished = { dragging?.let { vm.music.seek((it * state.durationMs).toLong()) }; dragging = null },
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(clock(dragging?.let { (it * state.durationMs).toLong() } ?: state.positionMs), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(clock(state.durationMs), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = vm.music::shuffle) { Icon(MpIcons.Shuffle, "Shuffle", tint = if (state.shuffle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) }
                FilledTonalIconButton(onClick = vm.music::previous, modifier = Modifier.size(52.dp)) { Icon(MpIcons.Previous, "Previous") }
                FilledIconButton(onClick = vm.music::toggle, modifier = Modifier.size(width = 96.dp, height = 64.dp), shape = RoundedCornerShape(22.dp)) {
                    Icon(if (state.playing) MpIcons.Pause else MpIcons.Play, if (state.playing) "Pause" else "Play", Modifier.size(28.dp))
                }
                FilledTonalIconButton(onClick = vm.music::next, modifier = Modifier.size(52.dp)) { Icon(MpIcons.Next, "Next") }
                IconButton(onClick = { playOnOpen = true }) { Icon(MpIcons.Cast, "Play on", tint = if (activeOutput != PlayOn.PHONE) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            TextButton(onClick = onExpand, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Lyrics and queue") }
        }
    }
}

@Composable
fun FavoriteButton(vm: AppViewModel, item: androidx.media3.common.MediaItem?, metadata: androidx.media3.common.MediaMetadata) {
    if (dev.xyzlab.mountpoint.media.Books.isBook(item)) return
    val favorites by vm.favoriteSongs.collectAsState()
    val location = item?.localConfiguration?.uri?.let { dev.xyzlab.mountpoint.media.MediaUri.parse(it) } ?: return
    val on = favorites.any { it.location == location }
    IconButton(onClick = { vm.toggleFavoriteSong(item, metadata) }) {
        Icon(if (on) MpIcons.HeartFilled else MpIcons.Heart, if (on) "Remove from favourite songs" else "Add to favourite songs", tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun SwipeArt(onNext: () -> Unit, onPrevious: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val offset = remember { androidx.compose.animation.core.Animatable(0f) }
    val threshold = with(androidx.compose.ui.platform.LocalDensity.current) { 96.dp.toPx() }
    Box(
        modifier
            .graphicsLayer { translationX = offset.value; alpha = 1f - (kotlin.math.abs(offset.value) / (threshold * 4)).coerceIn(0f, 0.5f) }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        val v = offset.value
                        if (v <= -threshold) onNext() else if (v >= threshold) onPrevious()
                        scope.launch { offset.animateTo(0f) }
                    },
                    onDragCancel = { scope.launch { offset.animateTo(0f) } },
                ) { change, dx ->
                    change.consume()
                    scope.launch { offset.snapTo(offset.value + dx) }
                }
            },
    ) { content() }
}

@Composable
fun SkipIcon(forward: Boolean) {
    Box(contentAlignment = Alignment.Center) {
        Icon(if (forward) MpIcons.SkipForward else MpIcons.SkipBack, if (forward) "Forward 30 seconds" else "Back 15 seconds", Modifier.size(30.dp))
        Text(if (forward) "30" else "15", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ChapterList(chapters: List<dev.xyzlab.mountpoint.media.Chapter>, current: Int, onSeek: (Long) -> Unit) {
    if (chapters.isEmpty()) {
        Empty(MpIcons.Queue, "No chapters", "This book has no chapter list.")
        return
    }
    val list = rememberLazyListState()
    LaunchedEffect(Unit) { if (current > 2) list.scrollToItem(current - 2) }
    LazyColumn(Modifier.fillMaxSize(), state = list) {
        itemsIndexed(chapters) { i, c ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(if (i == current) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                    .clickable { onSeek(c.startMs) }.padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("${i + 1}", Modifier.width(28.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(c.title.ifEmpty { "Chapter ${i + 1}" }, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (i == current) FontWeight.SemiBold else FontWeight.Normal)
                Text(clock(c.startMs), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
