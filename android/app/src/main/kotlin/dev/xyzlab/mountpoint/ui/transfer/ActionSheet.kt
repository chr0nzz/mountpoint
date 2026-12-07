package dev.xyzlab.mountpoint.ui.transfer

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import dev.xyzlab.mountpoint.data.FileKind
import dev.xyzlab.mountpoint.data.Listing
import dev.xyzlab.mountpoint.transfer.Pick
import dev.xyzlab.mountpoint.transfer.Plan
import dev.xyzlab.mountpoint.transfer.Target
import dev.xyzlab.mountpoint.ui.AppViewModel
import dev.xyzlab.mountpoint.ui.icons.MpIcons

@Composable
fun rememberNotificationAsk(): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    return {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActionSheet(
    vm: AppViewModel,
    picks: List<Pick>,
    onDismiss: () -> Unit,
    onCopy: () -> Unit,
    onInfo: (() -> Unit)? = null,
    onRename: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    onQueue: ((Boolean) -> Unit)? = null,
    onPlaylist: (() -> Unit)? = null,
    onFavorite: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val ask = rememberNotificationAsk()
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            val label = DocumentsContract.getTreeDocumentId(uri).substringAfterLast(':').substringAfterLast('/').ifEmpty { "folder" }
            ask()
            vm.transfer(Target.Folder(uri, label), picks)
        }
        onDismiss()
    }
    val media = picks.count { it.file.kind == FileKind.Image || it.file.kind == FileKind.Video }
    val folders = picks.count { it.file.isDirectory }
    val bytes = picks.filterNot { it.file.isDirectory }.sumOf { it.file.size }

    fun go(target: Target) {
        ask()
        vm.transfer(target, picks)
        onDismiss()
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(bottom = 24.dp)) {
            Column(Modifier.padding(horizontal = 24.dp, vertical = 4.dp)) {
                Text(if (picks.size == 1) picks[0].file.name else "${picks.size} items", style = MaterialTheme.typography.titleMedium)
                Text(
                    listOfNotNull(
                        Plan.title(picks).takeIf { picks.size > 1 },
                        if (folders > 0) "$folders folder${if (folders > 1) "s" else ""}" else null,
                        Listing.size(bytes).takeIf { bytes > 0 },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val playable = picks.any { it.file.isDirectory || it.file.kind == FileKind.Audio || it.file.kind == FileKind.Playlist }
            if (playable && onQueue != null) {
                Row(MpIcons.PlayNext, "Play next", null) { onQueue(true); onDismiss() }
                Row(MpIcons.Queue, "Add to queue", null) { onQueue(false); onDismiss() }
            }
            if (playable && onPlaylist != null) Row(MpIcons.Playlist, "Add to playlist", null) { onPlaylist(); onDismiss() }
            if (onFavorite != null && picks.any { it.file.kind == FileKind.Audio }) Row(MpIcons.Heart, "Add to favourite songs", null) { onFavorite(); onDismiss() }
            if (playable && (onQueue != null || onPlaylist != null || onFavorite != null)) HorizontalDivider(Modifier.padding(horizontal = 24.dp, vertical = 6.dp))
            if (media > 0 || folders > 0) Row(MpIcons.Image, "Save to Pictures", "Photos and videos, shows up in your gallery") { go(Target.Gallery) }
            Row(MpIcons.Download, "Save to Downloads", "Download/Mountpoint") { go(Target.Downloads) }
            Row(MpIcons.Folder, "Choose folder…", "Phone storage, SD card or another app") { folder.launch(null) }
            Row(MpIcons.Share, "Share to app", null) { go(Target.Share) }
            HorizontalDivider(Modifier.padding(horizontal = 24.dp, vertical = 6.dp))
            Row(MpIcons.Server, "Copy to another server", null) { onCopy(); onDismiss() }
            Row(MpIcons.Offline, "Keep offline", "Available without a connection") { go(Target.Offline) }
            if (onRename != null || onDelete != null || onInfo != null) HorizontalDivider(Modifier.padding(horizontal = 24.dp, vertical = 6.dp))
            if (onRename != null) Row(MpIcons.Edit, "Rename", null) { onRename(); onDismiss() }
            if (onInfo != null) Row(MpIcons.Info, "Info", null) { onInfo(); onDismiss() }
            if (onDelete != null) Row(MpIcons.Trash, "Delete", "Removes it from the server") { onDelete(); onDismiss() }
        }
    }
}

@Composable
private fun Row(icon: ImageVector, title: String, subtitle: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Icon(icon, null)
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
