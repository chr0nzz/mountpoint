package dev.xyzlab.mountpoint.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.xyzlab.mountpoint.playon.Output
import dev.xyzlab.mountpoint.playon.OutputKind
import dev.xyzlab.mountpoint.playon.PlayOn
import dev.xyzlab.mountpoint.ui.icons.MpIcons

fun Output.icon(): ImageVector = when (kind) {
    OutputKind.Phone -> if (detail.endsWith("Bluetooth") || detail == "Headphones") MpIcons.Headphones else MpIcons.Phone
    OutputKind.Cast -> if (tv) MpIcons.Tv else MpIcons.Speaker
    OutputKind.Upnp -> if (tv) MpIcons.Tv else MpIcons.Speaker
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayOnSheet(
    playOn: PlayOn,
    subtitle: String,
    volume: Int?,
    onVolume: (Int) -> Unit,
    onPick: (Output) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val outputs by playOn.outputs.collectAsState()
    val active by playOn.active.collectAsState()
    val searching by playOn.searching.collectAsState()
    var dragging by remember { mutableStateOf<Float?>(null) }
    DisposableEffect(Unit) {
        playOn.watch()
        onDispose { playOn.unwatch() }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
            Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 12.dp)) {
                Text("Play on", style = MaterialTheme.typography.titleLarge)
                if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (searching && outputs.size <= 1) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp))
            outputs.forEach { o ->
                val on = o.id == active
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 2.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (on) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                        .clickable { onPick(o) }
                        .testTag("output:${o.name}")
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Icon(o.icon(), null, Modifier.size(24.dp))
                    Column(Modifier.weight(1f)) {
                        Text(o.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(o.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (on && o.kind != OutputKind.Phone && volume != null) {
                            Slider(
                                value = dragging ?: (volume / 100f),
                                onValueChange = { dragging = it },
                                onValueChangeFinished = { dragging?.let { onVolume((it * 100).toInt()) }; dragging = null },
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                    if (o.connecting) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else RadioButton(selected = on, onClick = { onPick(o) })
                }
            }
            if (searching && outputs.size > 1) {
                Text("Looking for more speakers and TVs", Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (!searching && outputs.size <= 1) {
                Text("No speakers or TVs found. They need to be on the same Wi-Fi as this phone.", Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(RoundedCornerShape(20.dp)).clickable { playOn.systemSwitcher(context) }.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Icon(MpIcons.Cast, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
                Column {
                    Text("Output switcher", color = MaterialTheme.colorScheme.primary)
                    Text("Bluetooth and other phone outputs", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
