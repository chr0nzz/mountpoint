package dev.xyzlab.mountpoint.playon

import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.util.LruCache
import androidx.annotation.OptIn
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import dev.xyzlab.mountpoint.data.Location
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

@OptIn(UnstableApi::class)
class Tags(private val files: MediaFiles) {
    private val cache = object : LruCache<Location, MediaMetadata>(MAX_BYTES) {
        override fun sizeOf(key: Location, value: MediaMetadata) = (value.artworkData?.size ?: 0) + 1024
    }
    private val missing = ConcurrentHashMap.newKeySet<Location>()
    private val locks = ConcurrentHashMap<Location, Mutex>()

    fun cached(location: Location): MediaMetadata? = cache.get(location)

    fun known(location: Location) = cache.get(location) != null || location in missing

    fun remember(location: Location, metadata: MediaMetadata) {
        val tags = MediaMetadata.Builder()
            .setTitle(metadata.title)
            .setArtist(metadata.artist)
            .setAlbumTitle(metadata.albumTitle)
            .setAlbumArtist(metadata.albumArtist)
            .apply { metadata.artworkData?.let { setArtworkData(it, metadata.artworkDataType ?: MediaMetadata.PICTURE_TYPE_FRONT_COVER) } }
            .build()
        val old = cache.get(location)
        if (old != null && old.artworkData != null && tags.artworkData == null) return
        cache.put(location, tags)
        missing.remove(location)
    }

    suspend fun read(location: Location): MediaMetadata? {
        cache.get(location)?.let { return it }
        if (location in missing) return null
        val lock = locks.getOrPut(location) { Mutex() }
        return lock.withLock {
            cache.get(location) ?: if (location in missing) null else withContext(Dispatchers.IO) {
                runCatching { extract(location) }.getOrNull()
            }.also { if (it != null) cache.put(location, it) else missing.add(location) }
        }.also { locks.remove(location) }
    }

    private suspend fun extract(location: Location): MediaMetadata? {
        val file = files.open(location)
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(object : MediaDataSource() {
                override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
                    if (position >= file.size) return -1
                    val n = file.read(position, buffer, offset, minOf(size.toLong(), file.size - position).toInt())
                    return if (n <= 0) -1 else n
                }
                override fun getSize() = file.size
                override fun close() {}
            })
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
            val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
            val albumArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
            val art = retriever.embeddedPicture?.takeIf { it.size <= MAX_ART }
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setAlbumTitle(album)
                .setAlbumArtist(albumArtist)
                .apply { art?.let { setArtworkData(it, MediaMetadata.PICTURE_TYPE_FRONT_COVER) } }
                .build()
        } finally {
            runCatching { retriever.release() }
            runCatching { file.close() }
        }
    }

    companion object {
        private const val MAX_BYTES = 24 * 1024 * 1024
        private const val MAX_ART = 8 * 1024 * 1024

        fun merge(item: MediaMetadata, tags: MediaMetadata?): MediaMetadata =
            tags?.buildUpon()?.populate(item)?.build() ?: item

        fun imageType(bytes: ByteArray): String = when {
            bytes.size > 3 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte() && bytes[2] == 'N'.code.toByte() -> "image/png"
            bytes.size > 11 && String(bytes, 8, 4, Charsets.ISO_8859_1) == "WEBP" -> "image/webp"
            else -> "image/jpeg"
        }
    }
}
