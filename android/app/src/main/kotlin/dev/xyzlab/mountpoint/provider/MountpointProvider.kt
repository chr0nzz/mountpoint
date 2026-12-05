package dev.xyzlab.mountpoint.provider

import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.ProxyFileDescriptorCallback
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import android.system.ErrnoException
import android.system.OsConstants
import dev.xyzlab.mountpoint.MountpointApp
import dev.xyzlab.mountpoint.R
import dev.xyzlab.mountpoint.data.Location
import dev.xyzlab.mountpoint.data.RemoteFile
import dev.xyzlab.mountpoint.data.Server
import dev.xyzlab.mountpoint.smb.Lane
import dev.xyzlab.mountpoint.transfer.Plan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.FileNotFoundException

data class DocId(val serverId: String, val share: String, val path: String) {
    override fun toString() = "$serverId:$share:$path"
    val location get() = Location(serverId, share, path)

    companion object {
        fun parse(id: String): DocId {
            val parts = id.split(':', limit = 3)
            if (parts.size != 3 || parts[0].isEmpty() || parts[2].split('/').any { it == ".." || it == "." }) throw FileNotFoundException(id)
            if (parts[1].isEmpty() && parts[2].isNotEmpty()) throw FileNotFoundException(id)
            return DocId(parts[0], parts[1], parts[2])
        }

        fun isChild(parent: String, child: String): Boolean {
            val p = runCatching { parse(parent) }.getOrNull() ?: return false
            val c = runCatching { parse(child) }.getOrNull() ?: return false
            if (p.serverId != c.serverId) return false
            if (p.share.isEmpty()) return true
            if (p.share != c.share) return false
            return p.path.isEmpty() || c.path == p.path || c.path.startsWith(p.path + "/")
        }
    }
}

class MountpointProvider : DocumentsProvider() {
    private val thread by lazy { HandlerThread("documents").apply { start() } }
    private val handler by lazy { Handler(thread.looper) }
    private val app get() = context!!.applicationContext as MountpointApp

    override fun onCreate() = true

    private fun <T> blocking(block: suspend () -> T): T = try {
        runBlocking(Dispatchers.IO) { withTimeout(30_000) { block() } }
    } catch (e: FileNotFoundException) {
        throw e
    } catch (e: Exception) {
        throw FileNotFoundException(e.message ?: "Not available")
    }

    private fun servers(): List<Server> = blocking { app.db.servers().all().first() }

    private fun server(id: String) = servers().firstOrNull { it.id == id } ?: throw FileNotFoundException("Server removed")

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val c = MatrixCursor(projection ?: ROOT_COLUMNS)
        servers().forEach { s ->
            c.newRow().apply {
                add(Root.COLUMN_ROOT_ID, s.id)
                add(Root.COLUMN_TITLE, s.name)
                add(Root.COLUMN_SUMMARY, "Mountpoint")
                add(Root.COLUMN_DOCUMENT_ID, DocId(s.id, "", "").toString())
                add(Root.COLUMN_ICON, R.mipmap.ic_launcher_mint)
                add(Root.COLUMN_FLAGS, Root.FLAG_SUPPORTS_IS_CHILD)
            }
        }
        return c
    }

    private fun row(c: MatrixCursor, id: DocId, name: String, dir: Boolean, size: Long, modified: Long) {
        c.newRow().apply {
            add(Document.COLUMN_DOCUMENT_ID, id.toString())
            add(Document.COLUMN_DISPLAY_NAME, name)
            add(Document.COLUMN_MIME_TYPE, if (dir) Document.MIME_TYPE_DIR else Plan.mime(name))
            add(Document.COLUMN_SIZE, if (dir) null else size)
            add(Document.COLUMN_LAST_MODIFIED, if (modified > 0) modified else null)
            add(Document.COLUMN_FLAGS, if (!dir && dev.xyzlab.mountpoint.data.FileKind.of(name, false) == dev.xyzlab.mountpoint.data.FileKind.Image) Document.FLAG_SUPPORTS_THUMBNAIL else 0)
        }
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val id = DocId.parse(documentId)
        val s = server(id.serverId)
        val c = MatrixCursor(projection ?: DOC_COLUMNS)
        when {
            id.share.isEmpty() -> row(c, id, s.name, true, 0, 0)
            id.path.isEmpty() -> row(c, id, id.share, true, 0, 0)
            else -> {
                val f: RemoteFile = blocking { app.pool.stat(s, id.location, Lane.Provider) } ?: throw FileNotFoundException(documentId)
                row(c, id, f.name, f.isDirectory, f.size, f.modified)
            }
        }
        return c
    }

    override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?): Cursor {
        val id = DocId.parse(parentDocumentId)
        val s = server(id.serverId)
        val c = MatrixCursor(projection ?: DOC_COLUMNS)
        if (id.share.isEmpty()) {
            blocking { app.pool.shares(s) }.forEach { row(c, DocId(s.id, it.name, ""), it.name, true, 0, 0) }
        } else {
            blocking { app.pool.list(s, id.location, Lane.Provider) }
                .filterNot { it.hidden }
                .forEach { row(c, DocId(s.id, id.share, it.path), it.name, it.isDirectory, it.size, it.modified) }
        }
        return c
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String) = DocId.isChild(parentDocumentId, documentId)

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        if (mode != "r") throw UnsupportedOperationException("Mountpoint shares are read-only here")
        val id = DocId.parse(documentId)
        if (id.path.isEmpty()) throw FileNotFoundException(documentId)
        val s = server(id.serverId)
        val (file, size) = blocking { app.pool.openFile(s, id.location, Lane.Provider) }
        val storage = context!!.getSystemService(StorageManager::class.java)
        return storage.openProxyFileDescriptor(ParcelFileDescriptor.MODE_READ_ONLY, object : ProxyFileDescriptorCallback() {
            override fun onGetSize() = size

            override fun onRead(offset: Long, length: Int, data: ByteArray): Int = try {
                var done = 0
                while (done < length) {
                    val n = file.read(data, offset + done, done, length - done)
                    if (n <= 0) break
                    done += n
                }
                done
            } catch (e: Exception) {
                throw ErrnoException("read", OsConstants.EIO)
            }

            override fun onRelease() {
                runCatching { file.close() }
            }
        }, handler)
    }

    override fun openDocumentThumbnail(documentId: String, sizeHint: android.graphics.Point, signal: CancellationSignal?): android.content.res.AssetFileDescriptor {
        val id = DocId.parse(documentId)
        val s = server(id.serverId)
        val bytes = blocking { app.pool.thumbnail(s, id.location, 60L * 1024 * 1024) }
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= sizeHint.x && bounds.outHeight / (sample * 2) >= sizeHint.y) sample *= 2
        val bitmap = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw FileNotFoundException(documentId)
        val pipe = ParcelFileDescriptor.createReliablePipe()
        Thread {
            ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]).use { out -> bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out) }
            bitmap.recycle()
        }.start()
        return android.content.res.AssetFileDescriptor(pipe[0], 0, android.content.res.AssetFileDescriptor.UNKNOWN_LENGTH)
    }

    companion object {
        val ROOT_COLUMNS = arrayOf(Root.COLUMN_ROOT_ID, Root.COLUMN_TITLE, Root.COLUMN_SUMMARY, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_ICON, Root.COLUMN_FLAGS)
        val DOC_COLUMNS = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS)

        fun authority(context: Context) = context.packageName + ".documents"

        fun notifyRoots(context: Context) {
            context.contentResolver.notifyChange(DocumentsContract.buildRootsUri(authority(context)), null)
        }
    }
}
