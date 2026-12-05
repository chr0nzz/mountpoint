package dev.xyzlab.mountpoint.ui.transfer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.xyzlab.mountpoint.data.FileKind
import dev.xyzlab.mountpoint.data.Listing
import dev.xyzlab.mountpoint.transfer.JobState
import dev.xyzlab.mountpoint.transfer.Target
import dev.xyzlab.mountpoint.transfer.TransferJob
import dev.xyzlab.mountpoint.ui.AppViewModel
import dev.xyzlab.mountpoint.ui.components.Empty
import dev.xyzlab.mountpoint.ui.components.SectionLabel
import dev.xyzlab.mountpoint.ui.components.Tile
import dev.xyzlab.mountpoint.ui.components.UsageBar
import dev.xyzlab.mountpoint.ui.components.icon
import dev.xyzlab.mountpoint.ui.components.kindColor
import dev.xyzlab.mountpoint.ui.icons.MpIcons
import dev.xyzlab.mountpoint.ui.theme.LocalFileColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransfersScreen(vm: AppViewModel) {
    val jobs by vm.jobs.collectAsState()
    val history by vm.history.collectAsState()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Transfers") },
                actions = { if (history.isNotEmpty()) TextButton(onClick = vm::clearTransfers) { Text("Clear") } },
            )
        },
    ) { padding ->
        if (jobs.isEmpty() && history.isEmpty()) {
            Column(Modifier.padding(padding)) { Empty(MpIcons.Transfers, "No transfers", "Saving, copying and offline downloads show up here.") }
            return@Scaffold
        }
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            if (jobs.isNotEmpty()) {
                item { SectionLabel("In progress") }
                items(jobs, key = { it.id }) { j -> ActiveRow(j) { vm.cancelTransfer(j.id) } }
            }
            if (history.isNotEmpty()) {
                item { SectionLabel("Done") }
                items(history, key = { "h" + it.id }) { r ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Tile(if (r.ok) MpIcons.Check else MpIcons.Close, if (r.ok) LocalFileColors.current.ok else MaterialTheme.colorScheme.error)
                        Column(Modifier.weight(1f)) {
                            Text(r.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                listOf(r.detail, if (r.bytes > 0) Listing.size(r.bytes) else "").filter { it.isNotEmpty() }.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveRow(j: TransferJob, onCancel: () -> Unit) {
    val kind = j.picks.map { it.file.kind }.distinct().singleOrNull() ?: FileKind.Folder
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Tile(if (j.target == Target.Offline) MpIcons.Offline else if (j.target is Target.Copy) MpIcons.Server else kind.icon(), kindColor(kind))
        Column(Modifier.weight(1f)) {
            Text(j.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                when (j.state) {
                    JobState.Queued -> "Waiting"
                    else -> listOf(
                        j.target.verb.replace("Saved", "Saving").replace("Copied", "Copying").replace("Shared", "Preparing to share").replace("Kept", "Keeping"),
                        if (j.fileCount > 1) "${j.files} of ${j.fileCount} files" else "",
                        if (j.total > 0) "${Listing.size(j.bytes)} of ${Listing.size(j.total)}" else "",
                    ).filter { it.isNotEmpty() }.joinToString(" · ")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            UsageBar(j.fraction)
        }
        IconButton(onClick = onCancel) { Icon(MpIcons.Close, "Cancel") }
    }
}
