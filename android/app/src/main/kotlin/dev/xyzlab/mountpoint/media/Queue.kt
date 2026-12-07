package dev.xyzlab.mountpoint.media

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import dev.xyzlab.mountpoint.data.FileKind
import dev.xyzlab.mountpoint.data.Location
import dev.xyzlab.mountpoint.data.OfflineFile
import dev.xyzlab.mountpoint.data.RemoteFile
import java.io.File

object Queue {
    private val coverNames = listOf("cover", "folder", "front", "album", "albumart")

    fun cover(files: List<RemoteFile>): RemoteFile? {
        val images = files.filter { it.kind == FileKind.Image }
        return coverNames.firstNotNullOfOrNull { n -> images.firstOrNull { it.name.substringBeforeLast('.').equals(n, ignoreCase = true) } }
            ?: images.minByOrNull { it.name.lowercase() }
    }

    fun title(name: String): String = name.substringBeforeLast('.', name)
        .replace(Regex("""^\d{1,3}\s*[-._ ]\s*"""), "")
        .ifBlank { name }

    fun audio(folder: Location, files: List<RemoteFile>, folderName: String): List<MediaItem> {
        val art = cover(files)?.let { MediaUri.of(folder.copy(path = it.path)) }
        return files.filter { it.kind == FileKind.Audio && !Books.isBook(it.name) }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
            .map { f ->
                val uri = MediaUri.of(folder.copy(path = f.path))
                MediaItem.Builder()
                    .setMediaId(uri.toString())
                    .setUri(uri)
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setDisplayTitle(title(f.name))
                            .setAlbumTitle(folderName)
                            .setArtworkUri(art)
                            .setIsPlayable(true)
                            .setIsBrowsable(false)
                            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                            .build(),
                    )
                    .build()
            }
    }

    fun subtitles(video: RemoteFile, siblings: List<RemoteFile>, folder: Location): List<MediaItem.SubtitleConfiguration> {
        val base = video.name.substringBeforeLast('.')
        return siblings.filter { it.name.startsWith(base) && it.name != video.name }.sortedBy { it.name.lowercase() }.mapIndexedNotNull { i, s ->
            val ext = s.name.substringAfterLast('.', "").lowercase()
            val mime = when (ext) {
                "srt" -> MimeTypes.APPLICATION_SUBRIP
                "vtt" -> MimeTypes.TEXT_VTT
                "ass", "ssa" -> MimeTypes.TEXT_SSA
                else -> return@mapIndexedNotNull null
            }
            val language = s.name.removePrefix(base).removeSuffix(".$ext").trim('.', ' ', '_', '-').ifEmpty { null }
            MediaItem.SubtitleConfiguration.Builder(MediaUri.of(folder.copy(path = s.path)))
                .setMimeType(mime)
                .setLanguage(language)
                .setLabel(language?.uppercase() ?: "Subtitles")
                .setSelectionFlags(if (i == 0) androidx.media3.common.C.SELECTION_FLAG_DEFAULT else 0)
                .build()
        }
    }

    fun local(files: List<OfflineFile>): List<MediaItem> {
        val images = files.filter { FileKind.of(it.name, false) == FileKind.Image }.map { RemoteFile(it.name, it.path, false, it.size, it.modified, false) }
        val art = cover(images)?.let { c -> files.firstOrNull { it.path == c.path } }?.let { Uri.fromFile(File(it.localPath)) }
        return files.filter { FileKind.of(it.name, false) == FileKind.Audio && File(it.localPath).exists() }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
            .map { f ->
                val uri = Uri.fromFile(File(f.localPath))
                MediaItem.Builder()
                    .setMediaId(uri.toString())
                    .setUri(uri)
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setDisplayTitle(title(f.name))
                            .setAlbumTitle(f.path.substringBeforeLast('/', f.share).substringAfterLast('/'))
                            .setArtworkUri(art)
                            .setIsPlayable(true)
                            .setIsBrowsable(false)
                            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                            .build(),
                    )
                    .build()
            }
    }

    fun localSubtitles(video: OfflineFile, siblings: List<OfflineFile>): List<MediaItem.SubtitleConfiguration> {
        val base = video.name.substringBeforeLast('.')
        return siblings.filter { it.name.startsWith(base) && it.name != video.name && File(it.localPath).exists() }.sortedBy { it.name.lowercase() }.mapIndexedNotNull { i, s ->
            val ext = s.name.substringAfterLast('.', "").lowercase()
            val mime = when (ext) {
                "srt" -> MimeTypes.APPLICATION_SUBRIP
                "vtt" -> MimeTypes.TEXT_VTT
                "ass", "ssa" -> MimeTypes.TEXT_SSA
                else -> return@mapIndexedNotNull null
            }
            val language = s.name.removePrefix(base).removeSuffix(".$ext").trim('.', ' ', '_', '-').ifEmpty { null }
            MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(File(s.localPath)))
                .setMimeType(mime)
                .setLanguage(language)
                .setLabel(language?.uppercase() ?: "Subtitles")
                .setSelectionFlags(if (i == 0) androidx.media3.common.C.SELECTION_FLAG_DEFAULT else 0)
                .build()
        }
    }

    fun key(location: Location) = "${location.serverId}/${location.share}/${location.path}"

}
