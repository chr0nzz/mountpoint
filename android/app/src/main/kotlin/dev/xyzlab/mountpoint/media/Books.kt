package dev.xyzlab.mountpoint.media

import android.net.Uri
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import dev.xyzlab.mountpoint.MountpointApp
import dev.xyzlab.mountpoint.data.BookProgress
import dev.xyzlab.mountpoint.data.Location
import dev.xyzlab.mountpoint.playon.SmbMediaFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

object Books {
    const val BACK_MS = 15_000L
    const val FORWARD_MS = 30_000L

    fun isBook(name: String) = name.substringAfterLast('.', "").equals("m4b", ignoreCase = true)

    fun isBook(item: MediaItem?): Boolean {
        item ?: return false
        if (item.mediaMetadata.mediaType == MediaMetadata.MEDIA_TYPE_AUDIO_BOOK) return true
        val uri = item.localConfiguration?.uri ?: item.mediaId.toUri()
        return isBook(MediaUri.parse(uri)?.path ?: uri.path ?: "")
    }

    fun item(location: Location, title: String, author: String = "", art: Uri? = null): MediaItem {
        val uri = MediaUri.of(location)
        return MediaItem.Builder()
            .setMediaId(uri.toString())
            .setUri(uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setDisplayTitle(title)
                    .setArtist(author.ifEmpty { null })
                    .setArtworkUri(art)
                    .setIsPlayable(true)
                    .setIsBrowsable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_AUDIO_BOOK)
                    .build(),
            )
            .build()
    }

    fun item(progress: BookProgress): MediaItem = item(progress.location, progress.title, progress.author, progress.art.ifEmpty { null }?.toUri())
}

class ChapterCache(private val app: MountpointApp) {
    private val cache = ConcurrentHashMap<Location, List<Chapter>>()

    suspend fun chapters(location: Location): List<Chapter> {
        cache[location]?.let { return it }
        val found = withContext(Dispatchers.IO) {
            runCatching {
                SmbMediaFiles(app).open(location).use { f ->
                    Mp4Chapters.read(object : Mp4Chapters.Source {
                        override val size = f.size
                        override fun read(position: Long, length: Int): ByteArray {
                            val out = ByteArray(length.coerceAtMost((size - position).coerceAtLeast(0).toInt()))
                            var done = 0
                            while (done < out.size) {
                                val n = f.read(position + done, out, done, out.size - done)
                                if (n <= 0) break
                                done += n
                            }
                            return if (done == out.size) out else out.copyOf(done)
                        }
                    })
                }
            }.getOrDefault(emptyList())
        }
        cache[location] = found
        return found
    }
}
