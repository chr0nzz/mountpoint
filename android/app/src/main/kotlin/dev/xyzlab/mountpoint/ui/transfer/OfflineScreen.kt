package dev.xyzlab.mountpoint.ui.transfer

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.xyzlab.mountpoint.data.FileKind
import dev.xyzlab.mountpoint.data.Listing
import dev.xyzlab.mountpoint.data.OfflineFile
import dev.xyzlab.mountpoint.data.OfflineFolder
import dev.xyzlab.mountpoint.data.OfflineNode
import dev.xyzlab.mountpoint.data.OfflineTree
import dev.xyzlab.mountpoint.transfer.Plan
import dev.xyzlab.mountpoint.ui.AppViewModel
import dev.xyzlab.mountpoint.ui.components.Empty
import dev.xyzlab.mountpoint.ui.components.KindTile
import dev.xyzlab.mountpoint.ui.icons.MpIcons

private const val SEP = "\u0000"

private fun encode(f: OfflineFolder) = listOf(f.serverId, f.share, f.path).joinToString(SEP)
private fun decode(s: String) = s.split(SEP).let { OfflineFolder(it[0], it[1], it.getOrElse(2) { "" }) }

private fun count(files: List<OfflineFile>) = "${files.size} file${if (files.size == 1) "" else "s"} · ${Listing.size(files.sumOf { it.size })}"

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun OfflineScreen(
    vm: AppViewModel,
    onBack: () -> Unit,
    onPhoto: (OfflineFile) -> Unit,
    onVideo: (OfflineFile) -> Unit,
    onMusic: (OfflineFile) -> Unit,
) {
    val files by vm.offline.collectAsState()
    val servers by vm.servers.collectAsState()
    val context = LocalContext.current
    var stack by rememberSaveable { mutableStateOf(listOf<String>()) }
    var selected by rememberSaveable { mutableStateOf(setOf<String>()) }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<List<OfflineFile>?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    val folder = stack.lastOrNull()?.let(::decode)
    val nodes = if (folder == null) OfflineTree.top(files) else OfflineTree.children(files, folder)
    LaunchedEffect(nodes.isEmpty(), folder) { if (nodes.isEmpty() && stack.isNotEmpty()) stack = stack.dropLast(1) }
    LaunchedEffect(nodes) { selected = selected.filter { k -> nodes.any { it.key == k } }.toSet() }

    fun serverName(id: String) = servers.firstOrNull { it.id == id }?.name

    fun intent(files: List<OfflineFile>, action: String): Intent? {
        val uris = files.mapNotNull { vm.offlineUri(it) }
        if (uris.isEmpty()) return null
        return when {
            action == Intent.ACTION_VIEW -> Intent(action).setDataAndType(uris[0], Plan.mime(files[0].name))
            uris.size == 1 -> Intent(Intent.ACTION_SEND).setType(Plan.mime(files[0].name)).putExtra(Intent.EXTRA_STREAM, uris[0])
            else -> Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    fun launch(i: Intent?) {
        if (i == null) { message = "This file is missing. Remove it and keep it offline again."; return }
        try {
            context.startActivity(if (i.action == Intent.ACTION_VIEW) i else Intent.createChooser(i, null))
        } catch (e: ActivityNotFoundException) {
            message = "No app on this phone can open this file"
        }
    }

    fun open(f: OfflineFile) {
        if (!java.io.File(f.localPath).exists()) { message = "This file is missing. Remove it and keep it offline again."; return }
        when (FileKind.of(f.name, false)) {
            FileKind.Image -> onPhoto(f)
            FileKind.Video -> onVideo(f)
            FileKind.Audio -> onMusic(f)
            else -> launch(intent(listOf(f), Intent.ACTION_VIEW))
        }
    }

    fun endSelection() {
        selecting = false
        selected = emptySet()
    }

    BackHandler(selecting || stack.isNotEmpty()) {
        if (selecting) endSelection() else stack = stack.dropLast(1)
    }

    val chosen = nodes.filter { it.key in selected }.flatMap { it.files }

    confirm?.let { list ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Remove from this phone?") },
            text = { Text("${count(list)}. The files stay on the server.") },
            confirmButton = { TextButton(onClick = { vm.removeOffline(list); confirm = null; endSelection() }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        when {
                            selecting -> Text(if (selected.isEmpty()) "Select items" else "${selected.size} selected")
                            folder != null -> Text(folder.path.substringAfterLast('/').ifEmpty { folder.share }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            else -> Text("Offline files")
                        }
                        val shown = if (selecting) chosen else nodes.flatMap { it.files }
                        Text(count(shown), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { if (selecting) endSelection() else if (stack.isNotEmpty()) stack = stack.dropLast(1) else onBack() }) {
                        Icon(if (selecting) MpIcons.Close else MpIcons.Back, if (selecting) "Done" else "Back")
                    }
                },
                actions = {
                    if (selecting) {
                        TextButton(onClick = { selected = if (selected.size == nodes.size) emptySet() else nodes.map { it.key }.toSet() }) {
                            Text(if (selected.size == nodes.size && nodes.isNotEmpty()) "None" else "All")
                        }
                        IconButton(onClick = { launch(intent(chosen, Intent.ACTION_SEND)) }, enabled = chosen.isNotEmpty()) { Icon(MpIcons.Share, "Share") }
                        IconButton(onClick = { confirm = chosen }, enabled = chosen.isNotEmpty()) { Icon(MpIcons.Trash, "Remove from phone") }
                    } else if (nodes.isNotEmpty()) {
                        TextButton(onClick = { selecting = true }) { Text("Select") }
                    }
                },
            )
        },
    ) { padding ->
        if (nodes.isEmpty()) {
            Column(Modifier.padding(padding)) { Empty(MpIcons.Offline, "No offline files", "Choose Keep offline on a file or folder to have it here without a connection.") }
            return@Scaffold
        }
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            message?.let { m -> item { Text(m, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) } }
            items(nodes, key = { it.key }) { node ->
                val on = node.key in selected
                Box {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(if (on) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                            .combinedClickable(
                                onClick = {
                                    when {
                                        selecting -> selected = if (on) selected - node.key else selected + node.key
                                        node is OfflineNode.Folder -> stack = stack + encode(OfflineFolder(node.serverId, node.share, node.path))
                                        node is OfflineNode.Item -> open(node.file)
                                    }
                                },
                                onLongClick = { selecting = true; selected = selected + node.key },
                            )
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        if (selecting) Checkbox(checked = on, onCheckedChange = { selected = if (on) selected - node.key else selected + node.key })
                        KindTile(if (node is OfflineNode.Folder) FileKind.Folder else FileKind.of(node.name, false), name = node.name)
                        Column(Modifier.weight(1f)) {
                            Text(node.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val where = if (folder == null) {
                                val loc = when (node) {
                                    is OfflineNode.Folder -> listOf(node.share) + node.path.split('/').filter { it.isNotEmpty() }.dropLast(1)
                                    is OfflineNode.Item -> node.file.location.crumbs.dropLast(1)
                                }
                                val server = when (node) {
                                    is OfflineNode.Folder -> serverName(node.serverId)
                                    is OfflineNode.Item -> serverName(node.file.serverId)
                                }
                                (listOfNotNull(server) + loc).joinToString(" › ") + " · "
                            } else ""
                            Text(
                                where + if (node is OfflineNode.Folder) count(node.files) else Listing.size(node.size),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (!selecting) IconButton(onClick = { menu = node.key }) { Icon(MpIcons.More, "More") }
                    }
                    DropdownMenu(menu == node.key, { menu = null }) {
                        DropdownMenuItem(text = { Text("Share") }, leadingIcon = { Icon(MpIcons.Share, null) }, onClick = { menu = null; launch(intent(node.files, Intent.ACTION_SEND)) })
                        DropdownMenuItem(text = { Text("Remove from phone") }, leadingIcon = { Icon(MpIcons.Trash, null) }, onClick = { menu = null; confirm = node.files })
                    }
                }
            }
        }
    }
}
