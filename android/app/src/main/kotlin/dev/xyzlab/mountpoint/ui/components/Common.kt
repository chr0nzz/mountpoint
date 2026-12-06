package dev.xyzlab.mountpoint.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.xyzlab.mountpoint.data.FileKind
import dev.xyzlab.mountpoint.data.FolderType
import dev.xyzlab.mountpoint.ui.icons.MpIcons
import dev.xyzlab.mountpoint.ui.theme.LocalFileColors

fun FileKind.icon(): ImageVector = when (this) {
    FileKind.Folder -> MpIcons.Folder
    FileKind.Image -> MpIcons.Image
    FileKind.Video -> MpIcons.Film
    FileKind.Audio -> MpIcons.Music
    FileKind.Playlist -> MpIcons.Playlist
    FileKind.Document -> MpIcons.File
    FileKind.Archive -> MpIcons.Archive
    FileKind.Other -> MpIcons.File
}

@Composable
fun kindColor(kind: FileKind): Color {
    val c = LocalFileColors.current
    if (kind == FileKind.Folder) return MaterialTheme.colorScheme.primary
    if (!c.enabled) return MaterialTheme.colorScheme.onSurfaceVariant
    return when (kind) {
        FileKind.Image -> c.image
        FileKind.Video -> c.video
        FileKind.Audio, FileKind.Playlist -> c.audio
        FileKind.Document -> c.document
        FileKind.Archive -> c.archive
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
}

@Composable
fun Tile(icon: ImageVector, tint: Color, size: Dp = 40.dp, iconSize: Dp = 20.dp, filled: Boolean = true) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.3f))
            .background(if (filled) tint.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, Modifier.size(iconSize), tint = if (filled) tint else MaterialTheme.colorScheme.onSurface)
    }
}

fun FolderType.icon(): ImageVector = when (this) {
    FolderType.Music -> MpIcons.Music
    FolderType.Movies -> MpIcons.Film
    FolderType.Tv -> MpIcons.Tv
    FolderType.Photos -> MpIcons.Image
    FolderType.Downloads -> MpIcons.Download
    FolderType.Documents -> MpIcons.File
    FolderType.Books -> MpIcons.Book
    FolderType.Backups -> MpIcons.Archive
    FolderType.Games -> MpIcons.Gamepad
}

@Composable
fun KindTile(kind: FileKind, size: Dp = 40.dp, name: String? = null) {
    val type = if (kind == FileKind.Folder) FolderType.of(name) else null
    if (type != null) {
        Tile(type.icon(), type.kind?.let { kindColor(it) } ?: MaterialTheme.colorScheme.primary, size, size / 2)
    } else {
        Tile(kind.icon(), kindColor(kind), size, size / 2)
    }
}

@Composable
fun FolderTile(name: String?, size: Dp = 40.dp) = KindTile(FileKind.Folder, size, name)

@Composable
fun StatusDot(online: Boolean?) {
    val color = when (online) {
        true -> LocalFileColors.current.ok
        false -> MaterialTheme.colorScheme.onSurfaceVariant
        null -> MaterialTheme.colorScheme.outline
    }
    Box(Modifier.size(8.dp).clip(CircleShape).background(color))
}

@Composable
fun UsageBar(fraction: Float, modifier: Modifier = Modifier) {
    LinearProgressIndicator(
        progress = { fraction },
        modifier = modifier.fillMaxWidth().height(4.dp),
        strokeCap = StrokeCap.Round,
        gapSize = 0.dp,
        drawStopIndicator = {},
    )
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 8.dp),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
fun Empty(icon: ImageVector, title: String, body: String, action: (@Composable () -> Unit)? = null) {
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
        Tile(icon, MaterialTheme.colorScheme.primary, 64.dp, 30.dp)
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (action != null) {
            Spacer(Modifier.height(20.dp))
            action()
        }
    }
}

fun groupShape(index: Int, count: Int, big: Dp = 20.dp, small: Dp = 6.dp) = when {
    count == 1 -> RoundedCornerShape(big)
    index == 0 -> RoundedCornerShape(big, big, small, small)
    index == count - 1 -> RoundedCornerShape(small, small, big, big)
    else -> RoundedCornerShape(small)
}
