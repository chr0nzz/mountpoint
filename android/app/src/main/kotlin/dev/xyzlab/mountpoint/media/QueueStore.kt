package dev.xyzlab.mountpoint.media

import android.content.Context
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class SavedItem(
    val id: String,
    val uri: String,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val art: String? = null,
)

@Serializable
data class SavedQueue(
    val items: List<SavedItem> = emptyList(),
    val index: Int = 0,
    val positionMs: Long = 0,
    val repeat: Int = Player.REPEAT_MODE_OFF,
    val shuffle: Boolean = false,
)

object QueueStore {
    private const val MAX = 2000
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun file(context: Context) = File(context.filesDir, "queue.json")

    fun snapshot(player: Player): SavedQueue? {
        if (player.mediaItemCount == 0) return null
        val start = (player.currentMediaItemIndex - MAX / 2).coerceAtLeast(0)
        val end = (start + MAX).coerceAtMost(player.mediaItemCount)
        val items = (start until end).mapNotNull { i ->
            val m = player.getMediaItemAt(i)
            val uri = m.localConfiguration?.uri ?: return@mapNotNull null
            val md = m.mediaMetadata
            SavedItem(
                id = m.mediaId,
                uri = uri.toString(),
                title = md.displayTitle?.toString(),
                artist = md.artist?.toString(),
                album = md.albumTitle?.toString(),
                art = md.artworkUri?.toString(),
            )
        }
        if (items.isEmpty()) return null
        return SavedQueue(items, (player.currentMediaItemIndex - start).coerceIn(0, items.size - 1), player.currentPosition.coerceAtLeast(0), player.repeatMode, player.shuffleModeEnabled)
    }

    fun save(context: Context, queue: SavedQueue?) {
        val f = file(context)
        if (queue == null) { f.delete(); return }
        val tmp = File(f.parentFile, "queue.json.tmp")
        tmp.writeText(json.encodeToString(SavedQueue.serializer(), queue))
        tmp.renameTo(f)
    }

    fun load(context: Context): SavedQueue? =
        runCatching { json.decodeFromString(SavedQueue.serializer(), file(context).readText()) }.getOrNull()?.takeIf { it.items.isNotEmpty() }

    fun items(queue: SavedQueue): List<MediaItem> = queue.items.map { s ->
        MediaItem.Builder()
            .setMediaId(s.id)
            .setUri(s.uri.toUri())
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setDisplayTitle(s.title)
                    .setArtist(s.artist)
                    .setAlbumTitle(s.album)
                    .setArtworkUri(s.art?.toUri())
                    .setIsPlayable(true)
                    .setIsBrowsable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                    .build(),
            )
            .build()
    }
}
