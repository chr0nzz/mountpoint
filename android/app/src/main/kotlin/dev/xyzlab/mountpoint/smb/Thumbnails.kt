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
import kotlinx.coroutines.flow.first
import androidx.core.net.toUri
import okio.Buffer

data class RemoteImage(val server: Server, val location: Location, val modified: Long)

class RemoteImageFetcher(private val pool: SmbPool, private val data: RemoteImage, private val options: Options) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val buffer = Buffer().write(pool.thumbnail(data.server, data.location, MAX_BYTES))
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

class MediaArtFetcher(private val app: dev.xyzlab.mountpoint.MountpointApp, private val uri: coil3.Uri, private val options: Options) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val location = dev.xyzlab.mountpoint.media.MediaUri.parse(uri.toString().toUri()) ?: throw SmbException("Not found")
        val server = app.db.servers().all().first().firstOrNull { it.id == location.serverId } ?: throw SmbException("Not found")
        val bytes = app.pool.thumbnail(server, location, RemoteImageFetcher.MAX_BYTES)
        return SourceFetchResult(ImageSource(Buffer().write(bytes), options.fileSystem), null, DataSource.NETWORK)
    }

    class Factory(private val app: dev.xyzlab.mountpoint.MountpointApp) : Fetcher.Factory<coil3.Uri> {
        override fun create(data: coil3.Uri, options: Options, imageLoader: ImageLoader): Fetcher? =
            if (data.scheme == dev.xyzlab.mountpoint.media.MediaUri.SCHEME) MediaArtFetcher(app, data, options) else null
    }
}
