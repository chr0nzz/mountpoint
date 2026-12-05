package dev.xyzlab.mountpoint.ui.transfer

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.xyzlab.mountpoint.data.FileKind
import dev.xyzlab.mountpoint.data.Listing
import dev.xyzlab.mountpoint.data.OfflineFile
import dev.xyzlab.mountpoint.transfer.Plan
import dev.xyzlab.mountpoint.ui.AppViewModel
import dev.xyzlab.mountpoint.ui.components.Empty
import dev.xyzlab.mountpoint.ui.components.KindTile
import dev.xyzlab.mountpoint.ui.icons.MpIcons

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun OfflineScreen(vm: AppViewModel, onBack: () -> Unit) {
    val files by vm.offline.collectAsState()
    val servers by vm.servers.collectAsState()
    val context = LocalContext.current
    var menu by remember { mutableStateOf<Long?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    fun intent(f: OfflineFile, action: String): Intent? {
        val uri = vm.offlineUri(f) ?: return null
        return Intent(action).apply {
            if (action == Intent.ACTION_SEND) {
                type = Plan.mime(f.name)
                putExtra(Intent.EXTRA_STREAM, uri)
            } else {
                setDataAndType(uri, Plan.mime(f.name))
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun launch(i: Intent?) {
        if (i == null) { message = "This file is missing. Remove it and keep it offline again."; return }
        try {
            context.startActivity(if (i.action == Intent.ACTION_SEND) Intent.createChooser(i, null) else i)
        } catch (e: ActivityNotFoundException) {
            message = "No app on this phone can open this file"
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Column { Text("Offline files"); Text("${files.size} file${if (files.size == 1) "" else "s"} · ${Listing.size(files.sumOf { it.size })}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } },
                navigationIcon = { IconButton(onClick = onBack) { Icon(MpIcons.Back, "Back") } },
            )
        },
    ) { padding ->
        if (files.isEmpty()) {
            Column(Modifier.padding(padding)) { Empty(MpIcons.Offline, "No offline files", "Choose Keep offline on a file or folder to have it here without a connection.") }
            return@Scaffold
        }
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            message?.let { m -> item { Text(m, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) } }
            items(files, key = { it.id }) { f ->
                Box {
                    Row(
                        Modifier.fillMaxWidth().combinedClickable(onClick = { launch(intent(f, Intent.ACTION_VIEW)) }, onLongClick = { menu = f.id })
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        KindTile(FileKind.of(f.name, false))
                        Column(Modifier.weight(1f)) {
                            Text(f.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                (listOfNotNull(servers.firstOrNull { it.id == f.serverId }?.name) + f.location.crumbs.dropLast(1)).joinToString(" › ") + " · " + Listing.size(f.size),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = { menu = f.id }) { Icon(MpIcons.More, "More") }
                    }
                    DropdownMenu(menu == f.id, { menu = null }) {
                        DropdownMenuItem(text = { Text("Share") }, leadingIcon = { Icon(MpIcons.Share, null) }, onClick = { menu = null; launch(intent(f, Intent.ACTION_SEND)) })
                        DropdownMenuItem(text = { Text("Remove from phone") }, leadingIcon = { Icon(MpIcons.Trash, null) }, onClick = { menu = null; vm.removeOffline(f) })
                    }
                }
            }
        }
    }
}
