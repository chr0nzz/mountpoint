package dev.xyzlab.mountpoint.smb

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2CreateOptions
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import com.hierynomus.smbj.share.File
import com.rapid7.client.dcerpc.mssrvs.ServerService
import com.rapid7.client.dcerpc.transport.SMBTransportFactories
import dev.xyzlab.mountpoint.data.FileNames
import dev.xyzlab.mountpoint.data.Location
import dev.xyzlab.mountpoint.data.RemoteFile
import dev.xyzlab.mountpoint.data.RemotePath
import dev.xyzlab.mountpoint.data.Server
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream
import java.util.EnumSet
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class ShareEntry(val name: String, val remark: String)

data class Space(val total: Long, val free: Long) {
    val used: Long get() = (total - free).coerceAtLeast(0)
    val fraction: Float get() = if (total <= 0) 0f else used.toFloat() / total
}

class ConnectTimeoutSocketFactory(private val timeoutMs: Int) : javax.net.SocketFactory() {
    override fun createSocket() = java.net.Socket()
    override fun createSocket(host: String, port: Int) = java.net.Socket().apply { connect(java.net.InetSocketAddress(host, port), timeoutMs) }
    override fun createSocket(host: String, port: Int, localHost: java.net.InetAddress?, localPort: Int) = createSocket(host, port)
    override fun createSocket(host: java.net.InetAddress, port: Int) = java.net.Socket().apply { connect(java.net.InetSocketAddress(host, port), timeoutMs) }
    override fun createSocket(address: java.net.InetAddress, port: Int, localAddress: java.net.InetAddress?, localPort: Int) = createSocket(address, port)
}

class SmbException(message: String, cause: Throwable? = null) : Exception(message, cause)

object AddressOrder {
    fun candidates(addresses: List<String>, preferred: String?): List<String> =
        if (preferred != null && preferred in addresses) listOf(preferred) + (addresses - preferred) else addresses
}

class RemoteStream(val size: Long, private val stream: InputStream, private val onClose: () -> Unit) : InputStream() {
    override fun read() = stream.read()
    override fun read(b: ByteArray, off: Int, len: Int) = stream.read(b, off, len)
    override fun skip(n: Long) = stream.skip(n)
    override fun available() = stream.available()
    override fun close() {
        try { stream.close() } finally { onClose() }
    }
}

enum class Lane { Browse, Probe, Thumbnails, Transfers, Provider, Media }

class SmbPool(private val password: (String) -> String?, connectSeconds: Long = 6) {
    private class Live(val connection: Connection, val session: Session, val address: String, val shares: ConcurrentHashMap<String, DiskShare> = ConcurrentHashMap())

    private inner class Pipe(seconds: Long) {
        val plain = SMBClient(config(false, seconds))
        val encrypted = SMBClient(config(true, seconds))
        val live = ConcurrentHashMap<String, Live>()
        val locks = ConcurrentHashMap<String, Mutex>()
        fun client(server: Server) = if (server.encrypt) encrypted else plain
    }

    private val pipes = Lane.entries.associateWith { Pipe(connectSeconds) }
    private val preferred = ConcurrentHashMap<String, String>()
    private val probeLocks = ConcurrentHashMap<String, Mutex>()
    private val thumbGate = Semaphore(3)

    private fun config(encrypt: Boolean, seconds: Long) = SmbConfig.builder()
        .withTimeout(30, TimeUnit.SECONDS)
        .withEncryptData(encrypt)
        .withSigningRequired(false)
        .withDfsEnabled(false)
        .withDirectoryLeasingEnabled(false)
        .withMultiProtocolNegotiate(true)
        .withSoTimeout(0, TimeUnit.SECONDS)
        .withSocketFactory(ConnectTimeoutSocketFactory((seconds * 1000).toInt()))
        .build()

    fun addressInUse(serverId: String): String? = pipes.getValue(Lane.Browse).live[serverId]?.address ?: preferred[serverId]

    private fun auth(server: Server, secret: String?) = if (server.guest) {
        AuthenticationContext.guest()
    } else {
        AuthenticationContext(server.username.trim(), (secret ?: "").toCharArray(), server.domain.trim().ifEmpty { null })
    }

    private fun open(server: Server, secret: String?, lane: Lane, remember: Boolean = true): Live {
        val client = pipes.getValue(lane).client(server)
        var last: Throwable? = null
        for (address in AddressOrder.candidates(server.addresses, preferred[server.id])) {
            try {
                val connection = client.connect(address, server.port)
                try {
                    val session = connection.authenticate(auth(server, secret))
                    if (remember) preferred[server.id] = address
                    return Live(connection, session, address)
                } catch (e: Exception) {
                    runCatching { connection.close() }
                    throw e
                }
            } catch (e: Exception) {
                last = e
            }
        }
        throw SmbException(describe(last), last)
    }

    private suspend fun session(server: Server, lane: Lane): Live {
        val pipe = pipes.getValue(lane)
        return pipe.locks.getOrPut(server.id) { Mutex() }.withLock {
            pipe.live[server.id]?.takeIf { it.connection.isConnected }?.let { return@withLock it }
            pipe.live.remove(server.id)?.let { runCatching { it.connection.close(true) } }
            open(server, password(server.id), lane).also { pipe.live[server.id] = it }
        }
    }

    private suspend fun <T> retrying(server: Server, lane: Lane = Lane.Browse, block: suspend (Live) -> T): T = withContext(Dispatchers.IO) {
        try {
            block(session(server, lane))
        } catch (e: SmbException) {
            throw e
        } catch (e: Exception) {
            drop(server.id, lane)
            try { block(session(server, lane)) } catch (again: Exception) {
                if (again is SmbException) throw again
                throw SmbException(describe(again), again)
            }
        }
    }

    private fun share(live: Live, name: String): DiskShare =
        live.shares[name]?.takeIf { it.isConnected } ?: (live.session.connectShare(name) as? DiskShare
            ?: throw SmbException("$name is not a file share")).also { live.shares[name] = it }

    private suspend fun <T> probing(server: Server, secret: String?, block: (Live) -> T): T =
        probeLocks.getOrPut(server.host + ":" + server.port) { Mutex() }.withLock {
            withContext(Dispatchers.IO) {
                val l = open(server, secret, Lane.Probe, remember = false)
                try {
                    block(l)
                } finally {
                    runCatching { l.session.close() }
                    runCatching { l.connection.close(true) }
                }
            }
        }

    suspend fun test(server: Server, secret: String?): String = probing(server, secret) { probe ->
        try {
            if (server.share.isNotBlank()) (probe.session.connectShare(server.share.trim()) as? DiskShare)?.close()
        } catch (e: Exception) {
            throw SmbException(describe(e), e)
        }
        probe.address
    }

    suspend fun shares(server: Server): List<ShareEntry> = sharesWith(server, password(server.id))

    suspend fun sharesWith(server: Server, secret: String?): List<ShareEntry> = probing(server, secret) { l ->
        if (server.id.isNotEmpty()) preferred[server.id] = l.address
        try {
            val transport = SMBTransportFactories.SRVSVC.getTransport(l.session)
            ServerService(transport).shares1
                .filter { (it.type and 0xFFFF) == 0 && !it.netName.endsWith("$") }
                .map { ShareEntry(it.netName, it.remark ?: "") }
                .sortedBy { it.name.lowercase() }
        } catch (e: Exception) {
            throw SmbException(describe(e), e)
        } catch (e: LinkageError) {
            throw SmbException("The server sent a share list this app can't read", e)
        }
    }

    private fun listIn(share: DiskShare, location: Location): List<RemoteFile> =
        share.list(RemotePath.toSmb(location.path))
            .filter { it.fileName != "." && it.fileName != ".." }
            .map {
                val attrs = it.fileAttributes
                RemoteFile(
                    name = it.fileName,
                    path = RemotePath.join(location.path, it.fileName),
                    isDirectory = attrs and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value != 0L,
                    size = it.endOfFile,
                    modified = it.lastWriteTime.toEpochMillis(),
                    hidden = attrs and FileAttributes.FILE_ATTRIBUTE_HIDDEN.value != 0L || it.fileName.startsWith("."),
                )
            }

    suspend fun list(server: Server, location: Location, lane: Lane = Lane.Browse): List<RemoteFile> =
        retrying(server, lane) { l -> listIn(share(l, location.share), location) }

    suspend fun stat(server: Server, location: Location, lane: Lane = Lane.Browse): RemoteFile? = retrying(server, lane) { l ->
        val s = share(l, location.share)
        val smb = RemotePath.toSmb(location.path)
        if (location.path.isEmpty()) return@retrying RemoteFile(location.share, "", true, 0, 0, false)
        if (!s.fileExists(smb) && !s.folderExists(smb)) return@retrying null
        val info = s.getFileInformation(smb)
        RemoteFile(
            name = location.name,
            path = location.path,
            isDirectory = info.standardInformation.isDirectory,
            size = info.standardInformation.endOfFile,
            modified = info.basicInformation.lastWriteTime.toEpochMillis(),
            hidden = info.basicInformation.fileAttributes and FileAttributes.FILE_ATTRIBUTE_HIDDEN.value != 0L,
        )
    }

    suspend fun walk(server: Server, root: Location, includeHidden: Boolean = false, limit: Int = 20_000): List<Pair<String, RemoteFile>> {
        val out = mutableListOf<Pair<String, RemoteFile>>()
        val queue = ArrayDeque(listOf(root.path to ""))
        while (queue.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val (path, relative) = queue.removeFirst()
            for (f in list(server, root.copy(path = path), Lane.Transfers)) {
                if (f.hidden && !includeHidden) continue
                val rel = if (relative.isEmpty()) f.name else "$relative/${f.name}"
                if (f.isDirectory) queue.addLast(f.path to rel) else out += rel to f
                if (out.size >= limit) throw SmbException("Too many files, over $limit")
            }
        }
        return out
    }

    suspend fun space(server: Server, shareName: String): Space = retrying(server) { l ->
        val info = share(l, shareName).shareInformation
        Space(info.totalSpace, info.freeSpace)
    }

    private fun openRead(share: DiskShare, path: String): File = share.openFile(
        RemotePath.toSmb(path),
        EnumSet.of(AccessMask.GENERIC_READ),
        EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL),
        SMB2ShareAccess.ALL,
        SMB2CreateDisposition.FILE_OPEN,
        EnumSet.noneOf(SMB2CreateOptions::class.java),
    )

    suspend fun read(server: Server, location: Location, lane: Lane = Lane.Browse): RemoteStream = retrying(server, lane) { l ->
        val file = openRead(share(l, location.share), location.path)
        val size = file.fileInformation.standardInformation.endOfFile
        RemoteStream(size, file.inputStream) { runCatching { file.close() } }
    }

    suspend fun openFile(server: Server, location: Location, lane: Lane = Lane.Provider): Pair<File, Long> = retrying(server, lane) { l ->
        val file = openRead(share(l, location.share), location.path)
        file to file.fileInformation.standardInformation.endOfFile
    }

    suspend fun download(server: Server, location: Location, out: OutputStream, progress: (Long) -> Unit = {}): Long {
        val (file, size) = retrying(server, Lane.Transfers) { l ->
            val f = openRead(share(l, location.share), location.path)
            f to f.fileInformation.standardInformation.endOfFile
        }
        return withContext(Dispatchers.IO) {
            file.use { f ->
                val buf = ByteArray(CHUNK)
                var offset = 0L
                while (offset < size) {
                    currentCoroutineContext().ensureActive()
                    val n = try { f.read(buf, offset) } catch (e: Exception) { throw SmbException(describe(e), e) }
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    offset += n
                    progress(offset)
                }
                offset
            }
        }
    }

    suspend fun write(server: Server, location: Location, bytes: ByteArray) {
        retrying(server, Lane.Browse) { l ->
            share(l, location.share).openFile(
                RemotePath.toSmb(location.path),
                EnumSet.of(AccessMask.GENERIC_WRITE),
                EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL),
                SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_OVERWRITE_IF,
                EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE),
            ).use { f ->
                try { f.write(bytes, 0, 0, bytes.size) } catch (e: Exception) { throw SmbException(describe(e), e) }
            }
        }
    }

    suspend fun upload(server: Server, location: Location, input: InputStream, progress: (Long) -> Unit = {}): Long {
        val file = retrying(server, Lane.Transfers) { l ->
            share(l, location.share).openFile(
                RemotePath.toSmb(location.path),
                EnumSet.of(AccessMask.GENERIC_WRITE),
                EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL),
                SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_CREATE,
                EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE),
            )
        }
        var ok = false
        try {
            val written = withContext(Dispatchers.IO) {
                file.use { f ->
                    val buf = ByteArray(CHUNK)
                    var offset = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buf)
                        if (n <= 0) break
                        try { f.write(buf, offset, 0, n) } catch (e: Exception) { throw SmbException(describe(e), e) }
                        offset += n
                        progress(offset)
                    }
                    offset
                }
            }
            ok = true
            return written
        } finally {
            if (!ok) runCatching { delete(server, location) }
        }
    }

    suspend fun mkdirs(server: Server, location: Location) = retrying(server, Lane.Transfers) { l ->
        val s = share(l, location.share)
        var path = ""
        location.path.split('/').filter { it.isNotEmpty() }.forEach { part ->
            path = RemotePath.join(path, part)
            val smb = RemotePath.toSmb(path)
            if (!s.folderExists(smb)) s.mkdir(smb)
        }
    }

    suspend fun createFolder(server: Server, parent: Location, name: String): Location {
        FileNames.problem(name)?.let { throw SmbException(it) }
        val target = parent.child(name.trim())
        return retrying(server, Lane.Browse) { l ->
            val s = share(l, parent.share)
            val smb = RemotePath.toSmb(target.path)
            if (s.folderExists(smb) || s.fileExists(smb)) throw SmbException("Something called ${name.trim()} is already here")
            s.mkdir(smb)
            target
        }
    }

    suspend fun rename(server: Server, location: Location, name: String): Location {
        FileNames.problem(name)?.let { throw SmbException(it) }
        val parent = location.parent() ?: throw SmbException("A share can't be renamed")
        val target = parent.child(name.trim())
        if (target.path == location.path) return location
        return retrying(server, Lane.Browse) { l ->
            val s = share(l, location.share)
            val to = RemotePath.toSmb(target.path)
            if (!target.path.equals(location.path, ignoreCase = true) && (s.folderExists(to) || s.fileExists(to))) throw SmbException("Something called ${name.trim()} is already here")
            s.open(
                RemotePath.toSmb(location.path),
                EnumSet.of(AccessMask.DELETE, AccessMask.GENERIC_READ),
                null,
                SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_OPEN,
                null,
            ).use { it.rename(to, false) }
            target
        }
    }

    suspend fun exists(server: Server, location: Location): Boolean = retrying(server, Lane.Transfers) { l ->
        val s = share(l, location.share)
        val smb = RemotePath.toSmb(location.path)
        s.fileExists(smb) || s.folderExists(smb)
    }

    suspend fun delete(server: Server, location: Location) = retrying(server, Lane.Transfers) { l ->
        val s = share(l, location.share)
        val smb = RemotePath.toSmb(location.path)
        if (s.fileExists(smb)) s.rm(smb) else if (s.folderExists(smb)) s.rmdir(smb, true)
    }

    suspend fun thumbnail(server: Server, location: Location, limit: Long): ByteArray = thumbGate.withPermit {
        retrying(server, Lane.Thumbnails) { l ->
            openRead(share(l, location.share), location.path).use { file ->
                val size = file.fileInformation.standardInformation.endOfFile
                if (size > limit) throw SmbException("Too large for a thumbnail")
                val out = ByteArray(size.toInt())
                var offset = 0
                while (offset < out.size) {
                    val n = file.read(out, offset.toLong(), offset, minOf(CHUNK, out.size - offset))
                    if (n <= 0) break
                    offset += n
                }
                if (offset == out.size) out else out.copyOf(offset)
            }
        }
    }

    fun drop(serverId: String, lane: Lane = Lane.Browse) {
        pipes.getValue(lane).live.remove(serverId)?.let { l ->
            l.shares.values.forEach { runCatching { it.close() } }
            runCatching { l.session.close() }
            runCatching { l.connection.close(true) }
        }
    }

    fun forget(serverId: String) {
        Lane.entries.forEach { drop(serverId, it) }
        preferred.remove(serverId)
    }

    fun closeAll() {
        Lane.entries.forEach { lane -> pipes.getValue(lane).live.keys.toList().forEach { drop(it, lane) } }
    }

    companion object {
        const val CHUNK = 1024 * 1024

        fun uniqueName(name: String, taken: (String) -> Boolean): String {
            if (!taken(name)) return name
            val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
            val base = name.substring(0, dot)
            val ext = name.substring(dot)
            var i = 1
            while (true) {
                val candidate = "$base ($i)$ext"
                if (!taken(candidate)) return candidate
                i++
            }
        }

        fun describe(e: Throwable?): String {
            val text = generateSequence(e) { it.cause }.mapNotNull { it.message }.joinToString(" ")
            return when {
                "STATUS_LOGON_FAILURE" in text -> "Wrong username or password"
                "STATUS_ACCESS_DENIED" in text -> "Access denied"
                "STATUS_BAD_NETWORK_NAME" in text -> "Share not found"
                "STATUS_OBJECT_NAME_COLLISION" in text -> "Already exists"
                "STATUS_DISK_FULL" in text -> "The server is full"
                "STATUS_OBJECT_NAME_NOT_FOUND" in text || "STATUS_OBJECT_PATH_NOT_FOUND" in text -> "Not found"
                "UnknownHost" in (e?.javaClass?.simpleName ?: "") || "Unable to resolve" in text -> "Address not found"
                "timed out" in text.lowercase() || "timeout" in text.lowercase() -> "Server did not answer"
                "refused" in text.lowercase() -> "Connection refused"
                else -> "Could not connect"
            }
        }
    }
}
