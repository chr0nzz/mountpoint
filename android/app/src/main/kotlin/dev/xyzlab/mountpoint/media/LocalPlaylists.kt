package dev.xyzlab.mountpoint.media

import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import dev.xyzlab.mountpoint.data.Location
import dev.xyzlab.mountpoint.playon.Tags
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class PlaylistItem(
    val serverId: String,
    val share: String,
    val path: String,
    val title: String,
    val artist: String = "",
    val album: String = "",
    val art: String = "",
) {
    val location get() = Location(serverId, share, path)
}

object LocalPlaylists {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun decode(text: String): List<PlaylistItem> =
        runCatching { json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(PlaylistItem.serializer()), text) }.getOrDefault(emptyList())

    fun encode(items: List<PlaylistItem>): String =
        json.encodeToString(kotlinx.serialization.builtins.ListSerializer(PlaylistItem.serializer()), items)

    fun item(media: MediaItem, tags: MediaMetadata? = null): PlaylistItem? {
        val l = media.localConfiguration?.uri?.let { MediaUri.parse(it) } ?: return null
        val md = Tags.merge(media.mediaMetadata, tags)
        return PlaylistItem(
            l.serverId, l.share, l.path,
            title = md.label().ifEmpty { Queue.title(l.name) },
            artist = md.artist?.toString() ?: "",
            album = media.mediaMetadata.albumTitle?.toString() ?: l.parent()?.name ?: "",
            art = media.mediaMetadata.artworkUri?.toString() ?: "",
        )
    }

    fun media(item: PlaylistItem): MediaItem {
        val uri = MediaUri.of(item.location)
        return MediaItem.Builder()
            .setMediaId(uri.toString())
            .setUri(uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setDisplayTitle(item.title)
                    .setArtist(item.artist.ifEmpty { null })
                    .setAlbumTitle(item.album)
                    .setArtworkUri(item.art.ifEmpty { null }?.toUri())
                    .setIsPlayable(true)
                    .setIsBrowsable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                    .build(),
            )
            .build()
    }
}
