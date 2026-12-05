package dev.xyzlab.mountpoint.media

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import com.hierynomus.smbj.share.File
import dev.xyzlab.mountpoint.MountpointApp
import dev.xyzlab.mountpoint.smb.Lane
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

@OptIn(UnstableApi::class)
class SmbDataSource(private val app: MountpointApp) : BaseDataSource(true) {
    private var file: File? = null
    private var uri: Uri? = null
    private var position = 0L
    private var remaining = 0L
    private var size = 0L
    private val chunk = ByteArray(CHUNK)
    private var chunkStart = 0L
    private var chunkLength = 0

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        val location = MediaUri.parse(dataSpec.uri) ?: throw DataSourceException(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND)
        val (opened, size) = try {
            runBlocking {
                val server = app.db.servers().all().first().firstOrNull { it.id == location.serverId }
                    ?: throw DataSourceException(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND)
                app.pool.openFile(server, location, Lane.Media)
            }
        } catch (e: DataSourceException) {
            throw e
        } catch (e: Exception) {
            throw DataSourceException(e, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
        }
        file = opened
        uri = dataSpec.uri
        this.size = size
        chunkLength = 0
        if (dataSpec.position > size) throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        position = dataSpec.position
        remaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.length else size - position
        transferStarted(dataSpec)
        return remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        if (position < chunkStart || position >= chunkStart + chunkLength) fill()
        val available = chunkStart + chunkLength - position
        if (available <= 0) return C.RESULT_END_OF_INPUT
        val n = minOf(length.toLong(), available, remaining).toInt()
        System.arraycopy(chunk, (position - chunkStart).toInt(), buffer, offset, n)
        position += n
        remaining -= n
        bytesTransferred(n)
        return n
    }

    private fun fill() {
        val f = file ?: throw DataSourceException(PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
        val want = minOf(CHUNK.toLong(), size - position).toInt()
        chunkStart = position
        chunkLength = 0
        while (chunkLength < want) {
            val n = try {
                f.read(chunk, position + chunkLength, chunkLength, want - chunkLength)
            } catch (e: Exception) {
                throw DataSourceException(e, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
            }
            if (n <= 0) break
            chunkLength += n
        }
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        uri = null
        file?.let { runCatching { it.close() } }
        if (file != null) transferEnded()
        file = null
    }

    companion object {
        const val CHUNK = 1024 * 1024
    }

    class Factory(private val app: MountpointApp) : DataSource.Factory {
        override fun createDataSource(): DataSource = SmbDataSource(app)
    }
}
