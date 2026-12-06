package dev.xyzlab.mountpoint.playon

import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.cast.MediaItemConverter
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaQueueItem
import com.google.android.gms.cast.MediaTrack
import com.google.android.gms.common.images.WebImage
import dev.xyzlab.mountpoint.media.MediaUri
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import com.google.android.gms.cast.MediaMetadata as CastMetadata

@OptIn(UnstableApi::class)
class CastConverter(private val playOn: PlayOn) : MediaItemConverter {
    private val known = ConcurrentHashMap<String, MediaItem>()

    override fun toMediaQueueItem(mediaItem: MediaItem): MediaQueueItem {
        known[mediaItem.mediaId] = mediaItem
        val p = playOn.prepare(mediaItem)
        val md = mediaItem.mediaMetadata
        val meta = CastMetadata(if (p?.video == true) CastMetadata.MEDIA_TYPE_MOVIE else CastMetadata.MEDIA_TYPE_MUSIC_TRACK).apply {
            putString(CastMetadata.KEY_TITLE, p?.title ?: (md.title ?: md.displayTitle)?.toString() ?: "")
            p?.artist?.let { putString(CastMetadata.KEY_ARTIST, it) }
            p?.album?.let { putString(CastMetadata.KEY_ALBUM_TITLE, it) }
            p?.art?.let { addImage(WebImage(it.toUri())) }
        }
        val subtitles = mediaItem.localConfiguration?.subtitleConfigurations.orEmpty().mapIndexedNotNull { i, s ->
            val location = MediaUri.parse(s.uri) ?: return@mapIndexedNotNull null
            val url = playOn.lan.url(location, LanServer.Kind.Vtt) ?: return@mapIndexedNotNull null
            MediaTrack.Builder((i + 1).toLong(), MediaTrack.TYPE_TEXT)
                .setContentId(url)
                .setContentType("text/vtt")
                .setSubtype(MediaTrack.SUBTYPE_SUBTITLES)
                .setName(s.label ?: "Subtitles")
                .setLanguage(s.language ?: "und")
                .build()
        }
        val info = MediaInfo.Builder(p?.url ?: mediaItem.localConfiguration?.uri?.toString() ?: "")
            .apply { p?.url?.let { setContentUrl(it) } }
            .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
            .setContentType(p?.mime ?: "application/octet-stream")
            .setMetadata(meta)
            .setMediaTracks(subtitles)
            .setCustomData(JSONObject().put(KEY, mediaItem.mediaId))
            .build()
        return MediaQueueItem.Builder(info)
            .apply { if (subtitles.isNotEmpty()) setActiveTrackIds(longArrayOf(1)) }
            .setCustomData(JSONObject().put(KEY, mediaItem.mediaId))
            .build()
    }

    override fun toMediaItem(mediaQueueItem: MediaQueueItem): MediaItem {
        val info = mediaQueueItem.media
        val id = mediaQueueItem.customData?.optString(KEY)?.takeIf { it.isNotEmpty() }
            ?: info?.customData?.optString(KEY)?.takeIf { it.isNotEmpty() }
        id?.let { known[it] }?.let { return it }
        val url = info?.contentUrl ?: info?.contentId ?: ""
        val location = playOn.lan.location(url)
        val uri = location?.let { MediaUri.of(it) } ?: url.toUri()
        val m = info?.metadata
        return MediaItem.Builder()
            .setMediaId(id ?: uri.toString())
            .setUri(uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(m?.getString(CastMetadata.KEY_TITLE))
                    .setArtist(m?.getString(CastMetadata.KEY_ARTIST))
                    .setAlbumTitle(m?.getString(CastMetadata.KEY_ALBUM_TITLE))
                    .build(),
            )
            .build()
    }

    companion object {
        const val KEY = "mountpointId"
    }
}
