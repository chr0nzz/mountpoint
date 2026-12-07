package dev.xyzlab.mountpoint

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.xyzlab.mountpoint.data.RemoteFile
import dev.xyzlab.mountpoint.data.FileKind
import dev.xyzlab.mountpoint.media.VideoActivity
import dev.xyzlab.mountpoint.transfer.Pick
import dev.xyzlab.mountpoint.transfer.Target
import dev.xyzlab.mountpoint.ui.player.MiniPlayer
import dev.xyzlab.mountpoint.ui.player.MusicScreen
import dev.xyzlab.mountpoint.ui.player.PhotoViewer
import dev.xyzlab.mountpoint.data.Server
import dev.xyzlab.mountpoint.ui.Selection
import dev.xyzlab.mountpoint.ui.browse.DetailPane
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.foundation.background
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import dev.xyzlab.mountpoint.data.Location
import dev.xyzlab.mountpoint.ui.AppViewModel
import dev.xyzlab.mountpoint.ui.browse.AddServerScreen
import dev.xyzlab.mountpoint.ui.browse.BrowseScreen
import dev.xyzlab.mountpoint.ui.browse.FolderScreen
import dev.xyzlab.mountpoint.ui.browse.RecentScreen
import dev.xyzlab.mountpoint.ui.browse.SharesScreen
import dev.xyzlab.mountpoint.ui.transfer.CopyScreen
import dev.xyzlab.mountpoint.ui.transfer.OfflineScreen
import dev.xyzlab.mountpoint.ui.player.OfflinePhotoViewer
import dev.xyzlab.mountpoint.ui.transfer.TransfersScreen
import android.content.Intent
import androidx.compose.runtime.LaunchedEffect
import dev.xyzlab.mountpoint.ui.icons.MpIcons
import dev.xyzlab.mountpoint.ui.settings.SettingsScreen
import dev.xyzlab.mountpoint.ui.theme.AppIcon
import dev.xyzlab.mountpoint.ui.theme.MountpointTheme
import kotlinx.serialization.Serializable

@Serializable data object BrowseRoute
@Serializable data object RecentRoute
@Serializable data object TransfersRoute
@Serializable data object SettingsRoute
@Serializable data object OfflineRoute
@Serializable data object CopyRoute
@Serializable data object FavoriteSongsRoute
@Serializable data class LocalPlaylistRoute(val id: String)
@Serializable data class PlaylistRoute(val serverId: String, val share: String, val path: String)
@Serializable data object MusicRoute
@Serializable data class PhotoRoute(val serverId: String, val share: String, val folder: String, val name: String)
@Serializable data class OfflinePhotoRoute(val serverId: String, val share: String, val folder: String, val name: String)
@Serializable data class AddServerRoute(val id: String? = null)
@Serializable data class SharesRoute(val serverId: String)
@Serializable data class FolderRoute(val serverId: String, val share: String, val path: String = "") {
    val location get() = Location(serverId, share, path)
}

fun Location.route() = FolderRoute(serverId, share, path)

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleOpen(intent)
    }

    private fun handleOpen(intent: android.content.Intent?) {
        if (intent?.action == android.content.Intent.ACTION_SEND || intent?.action == android.content.Intent.ACTION_SEND_MULTIPLE) {
            val uris = if (intent.action == android.content.Intent.ACTION_SEND) {
                listOfNotNull(androidx.core.content.IntentCompat.getParcelableExtra(intent, android.content.Intent.EXTRA_STREAM, android.net.Uri::class.java))
            } else {
                androidx.core.content.IntentCompat.getParcelableArrayListExtra(intent, android.content.Intent.EXTRA_STREAM, android.net.Uri::class.java).orEmpty()
            }
            intent.action = null
            if (uris.isNotEmpty()) {
                vm.prepareUpload(uris)
                vm.opening.value = "upload"
            }
            return
        }
        val what = intent?.getStringExtra(dev.xyzlab.mountpoint.widget.WidgetOpen.EXTRA) ?: return
        intent.removeExtra(dev.xyzlab.mountpoint.widget.WidgetOpen.EXTRA)
        vm.opening.value = what
    }

    override fun onStop() {
        super.onStop()
        vm.syncIcon()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        splash.setKeepOnScreenCondition { vm.settings.value == null }
        handleOpen(intent)
        enableEdgeToEdge()
        setContent {
            val settings by vm.settings.collectAsState()
            val s = settings ?: return@setContent
            LaunchedEffect(s.appearance) { AppIcon.splash(this@MainActivity, s.appearance) }
            MountpointTheme(s.appearance) {
                Surface(Modifier.fillMaxSize()) { App(vm) }
            }
        }
    }
}

private val tabs = listOf(
    Triple("Browse", MpIcons.Folder, BrowseRoute),
    Triple("Recent", MpIcons.Clock, RecentRoute),
    Triple("Transfers", MpIcons.Transfers, TransfersRoute),
    Triple("Settings", MpIcons.Settings, SettingsRoute),
)

@Composable
fun App(vm: AppViewModel) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val dest = entry?.destination
    val fullScreen = dest?.hasRoute(MusicRoute::class) == true || dest?.hasRoute(PhotoRoute::class) == true || dest?.hasRoute(OfflinePhotoRoute::class) == true
    val showBar = dest?.hasRoute(AddServerRoute::class) != true && dest?.hasRoute(CopyRoute::class) != true && !fullScreen
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) {
        vm.opening.collect { what ->
            if (what == null) return@collect
            vm.opening.value = null
            if (what == "upload") {
                if (nav.currentDestination?.hasRoute(CopyRoute::class) != true) nav.navigate(CopyRoute)
                return@collect
            }
            if (what == dev.xyzlab.mountpoint.widget.WidgetOpen.PLAY_ON) vm.playOnRequest.value = true
            if (nav.currentDestination?.hasRoute(MusicRoute::class) != true) nav.navigate(MusicRoute)
        }
    }
    LaunchedEffect(Unit) {
        vm.shares.collect { ready ->
            val send = if (ready.uris.size == 1) {
                Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, ready.uris[0])
            } else {
                Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(ready.uris))
            }.apply {
                type = ready.mime
                clipData = android.content.ClipData.newRawUri(null, ready.uris[0]).apply { ready.uris.drop(1).forEach { addItem(android.content.ClipData.Item(it)) } }
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            if (ready.view) {
                val view = Intent(Intent.ACTION_VIEW).setDataAndType(ready.uris[0], ready.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                try { context.startActivity(view) } catch (e: android.content.ActivityNotFoundException) { context.startActivity(Intent.createChooser(view, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            } else {
                context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }
    LaunchedEffect(Unit) {
        vm.notice.collect { android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show() }
    }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val top = tabs.indexOfFirst { t -> dest?.hierarchy?.any { it.hasRoute(t.third::class) } == true }
    if (top >= 0 && top != tab) tab = top

    val adaptive = currentWindowAdaptiveInfo()
    val wide = adaptive.windowSizeClass.isWidthAtLeastBreakpoint(600)
    val expanded = adaptive.windowSizeClass.isWidthAtLeastBreakpoint(840)
    var railWidth by remember { mutableFloatStateOf(0f) }
    val selected by vm.selection.collectAsState()
    val nowPlaying by vm.music.state.collectAsState()
    fun go(i: Int) {
        val route = tabs[i].third
        if (tab == i) {
            nav.popBackStack(route, inclusive = false)
            return
        }
        tab = i
        nav.navigate(route) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }
    val hinge = adaptive.windowPosture.hingeList.firstOrNull { it.isVertical }
    val foldable = adaptive.windowPosture.hingeList.isNotEmpty()
    val density = LocalDensity.current
    val openFile: (Server, Location, RemoteFile, List<RemoteFile>) -> Unit = { server, location, file, all ->
        val folder = location.parent() ?: location.copy(path = "")
        when (file.kind) {
            FileKind.Image -> nav.navigate(PhotoRoute(location.serverId, location.share, folder.path, file.name))
            FileKind.Video -> context.startActivity(VideoActivity.intent(context, location))
            FileKind.Audio -> {
                if (dev.xyzlab.mountpoint.media.Books.isBook(file.name)) vm.playBook(server, location, file) else vm.playFolder(server, folder, all, file)
                if (wide) vm.select(null) else nav.navigate(MusicRoute)
            }
            FileKind.Playlist -> nav.navigate(PlaylistRoute(location.serverId, location.share, location.path))
            else -> vm.transfer(Target.Open, listOf(Pick(server, location, file)))
        }
    }
    val onFile: (Server, Location, RemoteFile, List<RemoteFile>) -> Unit =
        if (wide) { server, location, file, all -> vm.select(Selection(server, location, file, all)) } else openFile

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val split = hinge?.let { with(density) { (it.bounds.left - railWidth).toDp() } } ?: (maxWidth * 0.42f).coerceIn(320.dp, 460.dp)
        val gap = hinge?.let { with(density) { (it.bounds.right - it.bounds.left).toDp() } } ?: 0.dp
        Row(Modifier.fillMaxSize()) {
            if (!(expanded && showBar)) railWidth = 0f
            if (expanded && showBar) {
                NavigationRail(Modifier.fillMaxHeight().onSizeChanged { railWidth = it.width.toFloat() }.statusBarsPadding()) {
                    Spacer(Modifier.height(12.dp))
                    tabs.forEachIndexed { i, (label, icon, _) ->
                        NavigationRailItem(selected = tab == i, onClick = { go(i) }, icon = { Icon(icon, null) }, label = { Text(label) })
                    }
                }
            }
            Column(if (wide && !fullScreen) Modifier.width(split).fillMaxHeight() else Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    Routes(vm, nav, onFile)
                }
                if (!fullScreen && !(wide && nowPlaying.active && selected == null)) MiniPlayer(vm) { nav.navigate(MusicRoute) }
                if (showBar && !expanded) {
                    NavigationBar {
                        tabs.forEachIndexed { i, (label, icon, route) ->
                            NavigationBarItem(
                                selected = tab == i,
                                onClick = {
                                    if (tab == i) {
                                        nav.popBackStack(route, inclusive = false)
                                        return@NavigationBarItem
                                    }
                                    tab = i
                                    nav.navigate(route) {
                                        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = { Icon(icon, null) },
                                label = { Text(label) },
                            )
                        }
                    }
                }
            }
            if (wide && !fullScreen) {
                Spacer(Modifier.width(gap))
                if (!foldable) VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                DetailPane(vm, Modifier.weight(1f).then(if (foldable) Modifier.background(MaterialTheme.colorScheme.surfaceContainerLow) else Modifier), onCopy = { nav.navigate(CopyRoute) }, onOpen = openFile, onPlayer = { nav.navigate(MusicRoute) })
            }
        }
    }
}

@Composable
private fun Routes(vm: AppViewModel, nav: NavHostController, onFile: (Server, Location, RemoteFile, List<RemoteFile>) -> Unit) {
    NavHost(nav, startDestination = BrowseRoute) {
        composable<BrowseRoute> {
            BrowseScreen(
                vm,
                onAdd = { nav.navigate(AddServerRoute()) },
                onEdit = { nav.navigate(AddServerRoute(it)) },
                onServer = { s -> nav.navigate(if (s.share.isNotBlank()) Location(s.id, s.share).route() else SharesRoute(s.id)) },
                onOpen = { nav.navigate(it.route()) },
                onOffline = { nav.navigate(OfflineRoute) },
                onPlaylist = { nav.navigate(PlaylistRoute(it.serverId, it.share, it.path)) },
                onFavoriteSongs = { nav.navigate(FavoriteSongsRoute) },
                onLocalPlaylist = { nav.navigate(LocalPlaylistRoute(it)) },
                onBook = { vm.resumeBook(it); nav.navigate(MusicRoute) },
            )
        }
        composable<RecentRoute> {
            RecentScreen(vm) { r ->
                val loc = Location(r.serverId, r.share, r.path)
                nav.navigate((if (r.isDirectory) loc else loc.parent() ?: loc).route())
            }
        }
        composable<TransfersRoute> { TransfersScreen(vm) }
        composable<MusicRoute> { MusicScreen(vm, onBack = { nav.popBackStack() }, onOpenFolder = { loc -> nav.popBackStack(); nav.navigate(loc.route()) }) }
        composable<LocalPlaylistRoute> { e ->
            val r = e.toRoute<LocalPlaylistRoute>()
            dev.xyzlab.mountpoint.ui.player.LocalPlaylistScreen(vm, r.id, onBack = { nav.popBackStack() }, onOpenPlayer = { nav.navigate(MusicRoute) }, onExport = { nav.navigate(CopyRoute) })
        }
        composable<FavoriteSongsRoute> {
            dev.xyzlab.mountpoint.ui.player.FavoriteSongsScreen(vm, onBack = { nav.popBackStack() }, onOpenPlayer = { nav.navigate(MusicRoute) })
        }
        composable<PlaylistRoute> { e ->
            val r = e.toRoute<PlaylistRoute>()
            dev.xyzlab.mountpoint.ui.player.PlaylistScreen(vm, Location(r.serverId, r.share, r.path), onBack = { nav.popBackStack() }, onOpenPlayer = { nav.navigate(MusicRoute) })
        }
        composable<PhotoRoute> { e ->
            val r = e.toRoute<PhotoRoute>()
            PhotoViewer(vm, Location(r.serverId, r.share, r.folder), r.name, onBack = { nav.popBackStack() })
        }
        composable<OfflinePhotoRoute> { e ->
            val r = e.toRoute<OfflinePhotoRoute>()
            OfflinePhotoViewer(vm, Location(r.serverId, r.share, r.folder), r.name, onBack = { nav.popBackStack() })
        }
        composable<OfflineRoute> {
            val context = androidx.compose.ui.platform.LocalContext.current
            OfflineScreen(
                vm,
                onBack = { nav.popBackStack() },
                onPhoto = { f -> nav.navigate(OfflinePhotoRoute(f.serverId, f.share, f.path.substringBeforeLast('/', ""), f.name)) },
                onVideo = { f -> context.startActivity(VideoActivity.local(context, f)) },
                onMusic = { f -> vm.playOffline(f); nav.navigate(MusicRoute) },
            )
        }
        composable<CopyRoute> { CopyScreen(vm, onDone = { nav.popBackStack() }) }
        composable<SettingsRoute> { SettingsScreen(vm) }
        composable<AddServerRoute> { e ->
            val r = e.toRoute<AddServerRoute>()
            AddServerScreen(vm, r.id, onDone = { nav.popBackStack() }, onClose = { nav.popBackStack() }, onRemoved = { nav.popBackStack(BrowseRoute, inclusive = false) })
        }
        composable<SharesRoute> { e ->
            val r = e.toRoute<SharesRoute>()
            SharesScreen(vm, r.serverId, onBack = { nav.popBackStack() }, onShare = { nav.navigate(it.route()) }, onEdit = { nav.navigate(AddServerRoute(r.serverId)) })
        }
        composable<FolderRoute> { e ->
            val r = e.toRoute<FolderRoute>()
            FolderScreen(vm, r.location, onBack = { nav.popBackStack() }, onFolder = { nav.navigate(it.route()) }, onFile = onFile, onCopy = { nav.navigate(CopyRoute) })
        }
    }
}
