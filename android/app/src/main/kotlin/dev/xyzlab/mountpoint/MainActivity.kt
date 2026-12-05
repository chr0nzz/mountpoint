package dev.xyzlab.mountpoint

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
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
import dev.xyzlab.mountpoint.ui.browse.TransfersScreen
import dev.xyzlab.mountpoint.ui.icons.MpIcons
import dev.xyzlab.mountpoint.ui.settings.SettingsScreen
import dev.xyzlab.mountpoint.ui.theme.MountpointTheme
import kotlinx.serialization.Serializable

@Serializable data object BrowseRoute
@Serializable data object RecentRoute
@Serializable data object TransfersRoute
@Serializable data object SettingsRoute
@Serializable data class AddServerRoute(val id: String? = null)
@Serializable data class SharesRoute(val serverId: String)
@Serializable data class FolderRoute(val serverId: String, val share: String, val path: String = "") {
    val location get() = Location(serverId, share, path)
}

fun Location.route() = FolderRoute(serverId, share, path)

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onStop() {
        super.onStop()
        vm.syncIcon()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        splash.setKeepOnScreenCondition { vm.settings.value == null }
        enableEdgeToEdge()
        setContent {
            val settings by vm.settings.collectAsState()
            val s = settings ?: return@setContent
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
    val showBar = dest?.hasRoute(AddServerRoute::class) != true
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val top = tabs.indexOfFirst { t -> dest?.hierarchy?.any { it.hasRoute(t.third::class) } == true }
    if (top >= 0 && top != tab) tab = top

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            NavHost(nav, startDestination = BrowseRoute) {
                composable<BrowseRoute> {
                    BrowseScreen(
                        vm,
                        onAdd = { nav.navigate(AddServerRoute()) },
                        onEdit = { nav.navigate(AddServerRoute(it)) },
                        onServer = { s -> nav.navigate(if (s.share.isNotBlank()) Location(s.id, s.share).route() else SharesRoute(s.id)) },
                        onOpen = { nav.navigate(it.route()) },
                        onOffline = { nav.navigate(TransfersRoute) },
                    )
                }
                composable<RecentRoute> {
                    RecentScreen(vm) { r ->
                        val loc = Location(r.serverId, r.share, r.path)
                        nav.navigate((if (r.isDirectory) loc else loc.parent() ?: loc).route())
                    }
                }
                composable<TransfersRoute> { TransfersScreen() }
                composable<SettingsRoute> { SettingsScreen(vm) }
                composable<AddServerRoute> { e ->
                    val r = e.toRoute<AddServerRoute>()
                    AddServerScreen(vm, r.id, onDone = { nav.popBackStack() }, onClose = { nav.popBackStack() })
                }
                composable<SharesRoute> { e ->
                    val r = e.toRoute<SharesRoute>()
                    SharesScreen(vm, r.serverId, onBack = { nav.popBackStack() }, onShare = { nav.navigate(it.route()) }, onEdit = { nav.navigate(AddServerRoute(r.serverId)) })
                }
                composable<FolderRoute> { e ->
                    val r = e.toRoute<FolderRoute>()
                    FolderScreen(vm, r.location, onBack = { nav.popBackStack() }, onFolder = { nav.navigate(it.route()) })
                }
            }
        }
        if (showBar) {
            NavigationBar {
                tabs.forEachIndexed { i, (label, icon, route) ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = {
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
}
