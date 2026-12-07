package dev.xyzlab.mountpoint.ui.browse

import androidx.compose.ui.res.vectorResource
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.xyzlab.mountpoint.transfer.Pick
import dev.xyzlab.mountpoint.transfer.Target
import dev.xyzlab.mountpoint.ui.transfer.ActionSheet
import dev.xyzlab.mountpoint.ui.transfer.rememberNotificationAsk
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.xyzlab.mountpoint.data.FileKind
import dev.xyzlab.mountpoint.data.Listing
import dev.xyzlab.mountpoint.smb.RemoteImage
import dev.xyzlab.mountpoint.ui.AppViewModel
import dev.xyzlab.mountpoint.ui.components.Empty
import dev.xyzlab.mountpoint.ui.components.KindTile
import dev.xyzlab.mountpoint.ui.icons.MpIcons
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailPane(vm: AppViewModel, modifier: Modifier = Modifier, onCopy: () -> Unit = {}, onOpen: (dev.xyzlab.mountpoint.data.Server, dev.xyzlab.mountpoint.data.Location, dev.xyzlab.mountpoint.data.RemoteFile, List<dev.xyzlab.mountpoint.data.RemoteFile>) -> Unit = { _, _, _, _ -> }, onPlayer: () -> Unit = {}) {
    val nowPlaying by vm.music.state.collectAsState()
    val selection by vm.selection.collectAsState()
    val s = selection
    var sheet by remember { mutableStateOf(false) }
    val ask = rememberNotificationAsk()
    Box(modifier.fillMaxSize().statusBarsPadding()) {
        if (s == null) {
            if (nowPlaying.active) dev.xyzlab.mountpoint.ui.player.InlinePlayer(vm, onExpand = onPlayer)
            else Empty(androidx.compose.ui.graphics.vector.ImageVector.vectorResource(dev.xyzlab.mountpoint.R.drawable.ic_logo), "Nothing selected", "Pick a file to see it here.")
            return@Box
        }
        val f = s.file
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                KindTile(f.kind, 36.dp, f.name)
                Text(f.name, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                IconButton(onClick = { vm.select(null) }) { Icon(MpIcons.Close, "Close") }
            }
            Box(
                Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                KindTile(f.kind, 96.dp, f.name)
                if (f.kind == FileKind.Image) {
                    AsyncImage(
                        model = RemoteImage(s.server, s.location, f.modified),
                        contentDescription = f.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            val pick = listOf(Pick(s.server, s.location, f))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onOpen(s.server, s.location, f, s.siblings) }) {
                    Icon(if (f.kind == FileKind.Audio || f.kind == FileKind.Video) MpIcons.Play else MpIcons.Fullscreen, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                    Text(if (f.kind == FileKind.Audio || f.kind == FileKind.Video) "Play" else "Open")
                }
                FilledTonalButton(onClick = { sheet = true }) { Icon(MpIcons.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Save") }
                FilledTonalButton(onClick = { ask(); vm.transfer(Target.Share, pick) }) { Icon(MpIcons.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Share") }
                OutlinedButton(onClick = { vm.prepareCopy(pick); onCopy() }) { Icon(MpIcons.Copy, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Copy to…") }
                OutlinedButton(onClick = { ask(); vm.transfer(Target.Offline, pick) }) { Icon(MpIcons.Offline, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Keep offline") }
            }
            if (sheet) ActionSheet(vm, pick, onDismiss = { sheet = false }, onCopy = { vm.prepareCopy(pick); onCopy() })
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 16.dp, vertical = 6.dp)) {
                Line("Size", Listing.size(f.size))
                Line("Modified", DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(f.modified)))
                Line("Where", (listOf(s.server.name) + s.location.crumbs.dropLast(1)).joinToString(" › "))
            }
        }
    }
}

@Composable
private fun Line(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Text(label, Modifier.weight(0.3f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.weight(0.7f), fontWeight = FontWeight.Medium)
    }
}
