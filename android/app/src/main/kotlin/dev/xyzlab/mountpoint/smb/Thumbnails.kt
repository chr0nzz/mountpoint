package dev.xyzlab.mountpoint.smb

import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.key.Keyer
import coil3.request.Options
import dev.xyzlab.mountpoint.data.Location
import dev.xyzlab.mountpoint.data.Server
import okio.Buffer

data class RemoteImage(val server: Server, val location: Location, val modified: Long)

class RemoteImageFetcher(private val pool: SmbPool, private val data: RemoteImage, private val options: Options) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val buffer = Buffer()
        pool.read(data.server, data.location).use { stream ->
            if (stream.size > MAX_BYTES) throw SmbException("Too large for a thumbnail")
            buffer.readFrom(stream)
        }
        return SourceFetchResult(ImageSource(buffer, options.fileSystem), null, DataSource.NETWORK)
    }

    class Factory(private val pool: SmbPool) : Fetcher.Factory<RemoteImage> {
        override fun create(data: RemoteImage, options: Options, imageLoader: ImageLoader) = RemoteImageFetcher(pool, data, options)
    }

    object Key : Keyer<RemoteImage> {
        override fun key(data: RemoteImage, options: Options) = "${data.server.id}/${data.location.share}/${data.location.path}@${data.modified}"
    }

    companion object {
        const val MAX_BYTES = 60L * 1024 * 1024
    }
}
