package dev.xyzlab.mountpoint.transfer

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import dev.xyzlab.mountpoint.data.AppDatabase
import dev.xyzlab.mountpoint.data.FileKind
import dev.xyzlab.mountpoint.data.Location
import dev.xyzlab.mountpoint.data.FileNames
import dev.xyzlab.mountpoint.data.OfflineFile
import dev.xyzlab.mountpoint.data.RemoteFile
import dev.xyzlab.mountpoint.data.RemotePath
import dev.xyzlab.mountpoint.data.Server
import dev.xyzlab.mountpoint.data.TransferRecord
import dev.xyzlab.mountpoint.smb.SmbException
import dev.xyzlab.mountpoint.smb.SmbPool
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

sealed interface Target {
    val verb: String

    data object Gallery : Target { override val verb = "Saved to Pictures" }
    data object Downloads : Target { override val verb = "Saved to Downloads" }
    data class Folder(val tree: Uri, val label: String) : Target { override val verb = "Saved to $label" }
    data object Share : Target { override val verb = "Shared" }
    data object Open : Target { override val verb = "Opened" }
    data class Copy(val server: Server, val folder: Location) : Target { override val verb = "Copied to ${server.name}" }
    data object Offline : Target { override val verb = "Kept offline" }
    data class Upload(val server: Server, val folder: Location) : Target { override val verb = "Uploaded to ${server.name}" }
}

data class Pick(val server: Server, val location: Location, val file: RemoteFile)

enum class JobState { Queued, Running, Done, Failed, Cancelled }

data class TransferJob(
    val id: String,
    val title: String,
    val target: Target,
    val picks: List<Pick>,
    val state: JobState = JobState.Queued,
    val bytes: Long = 0,
    val total: Long = 0,
    val files: Int = 0,
    val fileCount: Int = 0,
    val skipped: Int = 0,
    val message: String = "",
    val sources: List<Uri> = emptyList(),
) {
    val fraction: Float get() = if (total <= 0) 0f else (bytes.toFloat() / total).coerceIn(0f, 1f)
    val active: Boolean get() = state == JobState.Queued || state == JobState.Running
}

data class ShareReady(val uris: List<Uri>, val mime: String, val view: Boolean = false)

data class Planned(val pick: Pick, val location: Location, val relative: String, val file: RemoteFile)

object Plan {
    fun title(picks: List<Pick>): String {
        if (picks.size == 1) return picks[0].file.name
        val kinds = picks.map { it.file.kind }.toSet()
        val noun = when {
            kinds == setOf(FileKind.Image) -> "photos"
            kinds == setOf(FileKind.Video) -> "videos"
            kinds == setOf(FileKind.Audio) -> "songs"
            kinds == setOf(FileKind.Folder) -> "folders"
            else -> "items"
        }
        return "${picks.size} $noun"
    }

    fun mime(name: String): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"

    fun galleryCollection(kind: FileKind): Pair<Uri, String>? = when (kind) {
        FileKind.Image -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to "Pictures/Mountpoint"
        FileKind.Video -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to "Movies/Mountpoint"
        else -> null
    }

    fun sharedMime(names: List<String>, mime: (String) -> String = ::mime): String {
        val types = names.map(mime).toSet()
        if (types.size == 1) return types.first()
        val majors = types.map { it.substringBefore('/') }.toSet()
        return if (majors.size == 1) "${majors.first()}/*" else "*/*"
    }

    fun offlineFile(root: File, location: Location): File {
        val safe = (listOf(location.serverId, location.share) + location.path.split('/')).filter { it.isNotEmpty() && it != "." && it != ".." }
        return safe.fold(root) { dir, part -> File(dir, part) }
    }
}

class TransferManager(
    private val context: Context,
    private val pool: SmbPool,
    private val db: AppDatabase,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queue = Channel<String>(Channel.UNLIMITED)
    private val running = mutableMapOf<String, Job>()
    private val _jobs = MutableStateFlow<List<TransferJob>>(emptyList())
    val jobs: StateFlow<List<TransferJob>> = _jobs.asStateFlow()
    private val _shares = MutableSharedFlow<ShareReady>(extraBufferCapacity = 4)
    val shares: SharedFlow<ShareReady> = _shares.asSharedFlow()
    private val _changed = MutableSharedFlow<Location>(extraBufferCapacity = 8)
    val changed: SharedFlow<Location> = _changed.asSharedFlow()
    fun touched(folder: Location) { _changed.tryEmit(folder) }
    val history = db.transfers().recent()

    val offlineRoot: File get() = File(context.filesDir, "offline")
    private val shareRoot: File get() = File(context.cacheDir, "share")
    private val tempRoot: File get() = File(context.cacheDir, "copy")

    init {
        scope.launch {
            for (id in queue) {
                val job = scope.launch { run(id) }
                synchronized(running) { running[id] = job }
                job.join()
                synchronized(running) { running.remove(id) }
            }
        }
    }

    fun enqueue(target: Target, picks: List<Pick>): String {
        val id = UUID.randomUUID().toString()
        _jobs.update { it + TransferJob(id, Plan.title(picks), target, picks) }
        queue.trySend(id)
        ContextCompat.startForegroundService(context, Intent(context, TransferService::class.java))
        return id
    }

    fun upload(server: Server, folder: Location, uris: List<Uri>): String? {
        if (uris.isEmpty()) return null
        val id = UUID.randomUUID().toString()
        val first = displayName(uris[0]) ?: "file"
        val title = if (uris.size == 1) first else "${uris.size} files"
        _jobs.update { it + TransferJob(id, title, Target.Upload(server, folder), emptyList(), sources = uris) }
        queue.trySend(id)
        ContextCompat.startForegroundService(context, Intent(context, TransferService::class.java))
        return id
    }

    private fun displayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')

    private fun sizeOf(uri: Uri): Long = runCatching {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
        }
    }.getOrNull() ?: 0L

    private suspend fun runUpload(id: String, t: Target.Upload, sources: List<Uri>) {
        val items = sources.map { u -> Triple(u, FileNames.clean(displayName(u) ?: "file"), sizeOf(u)) }
        set(id) { it.copy(total = items.sumOf { i -> i.third }, fileCount = items.size) }
        val taken = pool.list(t.server, t.folder, dev.xyzlab.mountpoint.smb.Lane.Transfers).map { it.name.lowercase() }.toMutableSet()
        var base = 0L
        for ((uri, name, size) in items) {
            val unique = SmbPool.uniqueName(name) { it.lowercase() in taken }
            taken += unique.lowercase()
            val input = try {
                context.contentResolver.openInputStream(uri)
            } catch (e: SecurityException) {
                null
            } catch (e: java.io.IOException) {
                null
            } ?: throw SmbException("Could not read $name. Share it again from the other app.")
            input.use { pool.upload(t.server, t.folder.child(unique), it, progress(id, base)) }
            base += size
            set(id) { it.copy(bytes = base, files = it.files + 1) }
        }
        _changed.tryEmit(t.folder)
    }

    fun cancel(id: String) {
        val job = synchronized(running) { running[id] }
        if (job != null) job.cancel() else set(id) { it.copy(state = JobState.Cancelled) }
    }

    fun clearFinished() {
        _jobs.update { list -> list.filter { it.active } }
        scope.launch { db.transfers().clear() }
    }

    private fun set(id: String, change: (TransferJob) -> TransferJob) {
        _jobs.update { list -> list.map { if (it.id == id) change(it) else it } }
    }

    private fun job(id: String) = _jobs.value.firstOrNull { it.id == id }

    private suspend fun run(id: String) {
        val start = job(id) ?: return
        if (start.state == JobState.Cancelled) return finish(start)
        set(id) { it.copy(state = JobState.Running) }
        try {
            val upload = start.target as? Target.Upload
            if (upload != null) {
                runUpload(id, upload, start.sources)
                set(id) { it.copy(state = JobState.Done, bytes = it.total) }
                job(id)?.let { finish(it) }
                return
            }
            val planned = plan(start)
            val usable = if (start.target == Target.Gallery) planned.filter { Plan.galleryCollection(it.file.kind) != null } else planned
            set(id) { it.copy(total = usable.sumOf { p -> p.file.size }, fileCount = usable.size, skipped = planned.size - usable.size) }
            if (usable.isEmpty()) throw SmbException(if (start.target == Target.Gallery) "No photos or videos to save" else "Nothing to transfer")
            val shared = mutableListOf<File>()
            var base = 0L
            for (p in usable) {
                when (val t = start.target) {
                    Target.Gallery -> toMediaStore(p, Plan.galleryCollection(p.file.kind)!!, id, base)
                    Target.Downloads -> toMediaStore(p, MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to "Download/Mountpoint", id, base)
                    is Target.Folder -> toTree(t.tree, p, id, base)
                    Target.Share, Target.Open -> shared += toShareCache(id, p, base)
                    is Target.Copy -> toServer(t, p, id, base)
                    Target.Offline -> toOffline(p, id, base)
                    is Target.Upload -> Unit
                }
                base += p.file.size
                set(id) { it.copy(bytes = base, files = it.files + 1) }
            }
            if (start.target == Target.Share || start.target == Target.Open) {
                val uris = shared.map { FileProvider.getUriForFile(context, "${context.packageName}.files", it) }
                _shares.tryEmit(ShareReady(uris, Plan.sharedMime(shared.map { it.name }), view = start.target == Target.Open))
            }
            set(id) { it.copy(state = JobState.Done, bytes = it.total) }
        } catch (e: CancellationException) {
            set(id) { it.copy(state = JobState.Cancelled) }
        } catch (e: Exception) {
            set(id) { it.copy(state = JobState.Failed, message = (e as? SmbException)?.message ?: SmbPool.describe(e)) }
        }
        job(id)?.let { finish(it) }
    }

    private suspend fun finish(job: TransferJob) {
        withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) {
            val detail = when (job.state) {
                JobState.Done -> job.target.verb + if (job.skipped > 0) ", ${job.skipped} skipped" else ""
                JobState.Cancelled -> "Cancelled"
                else -> job.message
            }
            db.transfers().save(TransferRecord(job.id, job.title, detail, job.target::class.simpleName ?: "", job.state == JobState.Done, job.message, job.bytes))
            _jobs.update { list -> list.filterNot { it.id == job.id } }
        }
    }

    private suspend fun plan(job: TransferJob): List<Planned> = job.picks.flatMap { pick ->
        if (pick.file.isDirectory) {
            pool.walk(pick.server, pick.location).map { (rel, f) ->
                Planned(pick, pick.location.copy(path = f.path), pick.file.name + "/" + rel, f)
            }
        } else {
            listOf(Planned(pick, pick.location, pick.file.name, pick.file))
        }
    }

    private fun progress(id: String, base: Long): (Long) -> Unit {
        var last = 0L
        return { n ->
            val now = System.nanoTime()
            if (now - last > 150_000_000) {
                last = now
                set(id) { it.copy(bytes = base + n) }
            }
        }
    }

    private suspend fun toMediaStore(p: Planned, collection: Pair<Uri, String>, id: String, base: Long) {
        val resolver = context.contentResolver
        val dir = p.relative.substringBeforeLast('/', "")
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, p.file.name)
            put(MediaStore.MediaColumns.MIME_TYPE, Plan.mime(p.file.name))
            put(MediaStore.MediaColumns.RELATIVE_PATH, if (dir.isEmpty()) collection.second else "${collection.second}/$dir")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection.first, values) ?: throw SmbException("Could not save ${p.file.name}")
        try {
            resolver.openOutputStream(uri)?.use { out -> pool.download(p.pick.server, p.location, out, progress(id, base)) }
                ?: throw SmbException("Could not save ${p.file.name}")
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Throwable) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    private fun child(resolver: ContentResolver, tree: Uri, parent: String, name: String): String? {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent)
        resolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            while (c.moveToNext()) if (c.getString(1) == name) return c.getString(0)
        }
        return null
    }

    private suspend fun toTree(tree: Uri, p: Planned, id: String, base: Long) {
        val resolver = context.contentResolver
        var parent = DocumentsContract.getTreeDocumentId(tree)
        p.relative.split('/').dropLast(1).forEach { part ->
            parent = child(resolver, tree, parent, part)
                ?: DocumentsContract.createDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, parent), DocumentsContract.Document.MIME_TYPE_DIR, part)
                    ?.let(DocumentsContract::getDocumentId)
                ?: throw SmbException("Could not create the folder $part")
        }
        val doc = DocumentsContract.createDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, parent), Plan.mime(p.file.name), p.file.name)
            ?: throw SmbException("Could not save ${p.file.name}")
        try {
            resolver.openOutputStream(doc)?.use { out -> pool.download(p.pick.server, p.location, out, progress(id, base)) }
                ?: throw SmbException("Could not save ${p.file.name}")
        } catch (e: Throwable) {
            runCatching { DocumentsContract.deleteDocument(resolver, doc) }
            throw e
        }
    }

    private suspend fun toShareCache(id: String, p: Planned, base: Long): File {
        val dir = File(shareRoot, id).apply { mkdirs() }
        val name = SmbPool.uniqueName(p.file.name) { File(dir, it).exists() }
        val out = File(dir, name)
        out.outputStream().use { pool.download(p.pick.server, p.location, it, progress(id, base)) }
        return out
    }

    private suspend fun toServer(t: Target.Copy, p: Planned, id: String, base: Long) {
        val relDir = p.relative.substringBeforeLast('/', "")
        val folder = if (relDir.isEmpty()) t.folder else t.folder.copy(path = relDir.split('/').fold(t.folder.path) { acc, part -> RemotePath.join(acc, part) })
        if (relDir.isNotEmpty()) pool.mkdirs(t.server, folder)
        val existing = pool.list(t.server, folder, dev.xyzlab.mountpoint.smb.Lane.Transfers).map { it.name }.toSet()
        val name = SmbPool.uniqueName(p.file.name) { it in existing }
        val temp = File(tempRoot.apply { mkdirs() }, UUID.randomUUID().toString())
        try {
            val half = progress(id, base)
            temp.outputStream().use { pool.download(p.pick.server, p.location, it) { n -> half(n / 2) } }
            temp.inputStream().use { pool.upload(t.server, folder.child(name), it) { n -> half(p.file.size / 2 + n / 2) } }
        } finally {
            temp.delete()
        }
    }

    private suspend fun toOffline(p: Planned, id: String, base: Long) {
        val dest = Plan.offlineFile(offlineRoot, p.location)
        dest.parentFile?.mkdirs()
        val part = File(dest.parentFile, dest.name + ".part")
        try {
            part.outputStream().use { pool.download(p.pick.server, p.location, it, progress(id, base)) }
            if (!part.renameTo(dest)) throw SmbException("Could not keep ${p.file.name}")
        } finally {
            part.delete()
        }
        val dao = db.offline()
        val existing = dao.find(p.location.serverId, p.location.share, p.location.path)
        dao.save(OfflineFile(existing?.id ?: 0, p.location.serverId, p.location.share, p.location.path, p.file.name, p.file.size, p.file.modified, dest.absolutePath, root = existing?.root?.takeIf { r -> r.isEmpty() || p.pick.location.path == r || p.pick.location.path.startsWith("$r/") } ?: p.pick.location.path))
    }

    suspend fun removeOffline(file: OfflineFile) {
        File(file.localPath).takeIf { it.canonicalPath.startsWith(offlineRoot.canonicalPath + File.separator) }?.let { f ->
            f.delete()
            var dir = f.parentFile
            while (dir != null && dir.canonicalPath != offlineRoot.canonicalPath && dir.canonicalPath.startsWith(offlineRoot.canonicalPath) && dir.list()?.isEmpty() == true) {
                dir.delete()
                dir = dir.parentFile
            }
        }
        db.offline().delete(file.id)
    }

    suspend fun removeServer(serverId: String) {
        db.offline().forServer(serverId).forEach { removeOffline(it) }
    }

    fun clearShareCache() {
        shareRoot.listFiles()?.forEach { dir ->
            if (System.currentTimeMillis() - dir.lastModified() > 60 * 60 * 1000) dir.deleteRecursively()
        }
        tempRoot.deleteRecursively()
    }
}
