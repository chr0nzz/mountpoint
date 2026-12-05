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
import com.rapid7.client.dcerpc.mssrvs.ServerService
import com.rapid7.client.dcerpc.transport.SMBTransportFactories
import dev.xyzlab.mountpoint.data.Location
import dev.xyzlab.mountpoint.data.RemoteFile
import dev.xyzlab.mountpoint.data.RemotePath
import dev.xyzlab.mountpoint.data.Server
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.InputStream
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

class SmbPool(private val password: (String) -> String?, connectSeconds: Long = 6) {
    private val plain = SMBClient(config(false, connectSeconds))
    private val encrypted = SMBClient(config(true, connectSeconds))
    private val probePlain = SMBClient(config(false, connectSeconds))
    private val probeEncrypted = SMBClient(config(true, connectSeconds))
    private val probeLocks = ConcurrentHashMap<String, Mutex>()
    private val thumbPlain = SMBClient(config(false, connectSeconds))
    private val thumbEncrypted = SMBClient(config(true, connectSeconds))
    private val thumbLive = ConcurrentHashMap<String, Live>()
    private val thumbLocks = ConcurrentHashMap<String, Mutex>()
    private val thumbGate = kotlinx.coroutines.sync.Semaphore(3)
    private val live = ConcurrentHashMap<String, Live>()
    private val preferred = ConcurrentHashMap<String, String>()
    private val locks = ConcurrentHashMap<String, Mutex>()

    private class Live(val connection: Connection, val session: Session, val address: String, val shares: ConcurrentHashMap<String, DiskShare> = ConcurrentHashMap())

    private fun config(encrypt: Boolean, seconds: Long) = SmbConfig.builder()
        .withTimeout(30, TimeUnit.SECONDS)
        .withEncryptData(encrypt)
        .withSigningRequired(false)
        .withDfsEnabled(false)
        .withMultiProtocolNegotiate(true)
        .withSoTimeout(0, TimeUnit.SECONDS)
        .withSocketFactory(ConnectTimeoutSocketFactory((seconds * 1000).toInt()))
        .build()

    fun addressInUse(serverId: String): String? = live[serverId]?.address ?: preferred[serverId]

    private fun auth(server: Server, secret: String?) = if (server.guest) {
        AuthenticationContext.guest()
    } else {
        AuthenticationContext(server.username.trim(), (secret ?: "").toCharArray(), server.domain.trim().ifEmpty { null })
    }

    private fun open(server: Server, secret: String?, probe: Boolean = false, thumb: Boolean = false): Live {
        val client = when {
            thumb && server.encrypt -> thumbEncrypted
            thumb -> thumbPlain
            probe && server.encrypt -> probeEncrypted
            probe -> probePlain
            server.encrypt -> encrypted
            else -> plain
        }
        var last: Throwable? = null
        for (address in AddressOrder.candidates(server.addresses, preferred[server.id])) {
            try {
                val connection = client.connect(address, server.port)
                try {
                    val session = connection.authenticate(auth(server, secret))
                    if (!server.id.startsWith("probe-")) preferred[server.id] = address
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

    private suspend fun session(server: Server): Live = locks.getOrPut(server.id) { Mutex() }.withLock {
        live[server.id]?.takeIf { it.connection.isConnected }?.let { return it }
        live.remove(server.id)?.let { runCatching { it.connection.close() } }
        open(server, password(server.id)).also { live[server.id] = it }
    }

    private suspend fun <T> retrying(server: Server, block: (Live) -> T): T = withContext(Dispatchers.IO) {
        try {
            block(session(server))
        } catch (e: SmbException) {
            throw e
        } catch (e: Exception) {
            drop(server.id)
            try { block(session(server)) } catch (again: Exception) { throw SmbException(describe(again), again) }
        }
    }

    private fun share(live: Live, name: String): DiskShare =
        live.shares[name]?.takeIf { it.isConnected } ?: (live.session.connectShare(name) as? DiskShare
            ?: throw SmbException("$name is not a file share")).also { live.shares[name] = it }

    private suspend fun <T> probing(server: Server, secret: String?, block: (Live) -> T): T =
        probeLocks.getOrPut(server.host + ":" + server.port) { Mutex() }.withLock {
            withContext(Dispatchers.IO) {
                val l = open(server.copy(id = "probe-" + server.id), secret, probe = true)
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

    suspend fun shares(server: Server): List<ShareEntry> = probing(server, password(server.id)) { l ->
        preferred[server.id] = l.address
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

    suspend fun list(server: Server, location: Location): List<RemoteFile> = retrying(server) { l ->
        share(l, location.share).list(RemotePath.toSmb(location.path))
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
    }

    suspend fun space(server: Server, shareName: String): Space = retrying(server) { l ->
        val info = share(l, shareName).shareInformation
        Space(info.totalSpace, info.freeSpace)
    }

    suspend fun read(server: Server, location: Location): RemoteStream = retrying(server) { l ->
        val file = share(l, location.share).openFile(
            RemotePath.toSmb(location.path),
            EnumSet.of(AccessMask.GENERIC_READ),
            EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL),
            SMB2ShareAccess.ALL,
            SMB2CreateDisposition.FILE_OPEN,
            EnumSet.noneOf(SMB2CreateOptions::class.java),
        )
        val size = file.fileInformation.standardInformation.endOfFile
        RemoteStream(size, file.inputStream) { runCatching { file.close() } }
    }

    suspend fun thumbnail(server: Server, location: Location, limit: Long): ByteArray = thumbGate.withPermit {
        withContext(Dispatchers.IO) {
            suspend fun attempt(): ByteArray {
                val l = thumbLocks.getOrPut(server.id) { Mutex() }.withLock {
                    thumbLive[server.id]?.takeIf { it.connection.isConnected }
                        ?: open(server, password(server.id), thumb = true).also { thumbLive[server.id] = it }
                }
                val share = l.shares[location.share]?.takeIf { it.isConnected }
                    ?: (l.session.connectShare(location.share) as DiskShare).also { l.shares[location.share] = it }
                share.openFile(
                    RemotePath.toSmb(location.path),
                    EnumSet.of(AccessMask.GENERIC_READ),
                    EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL),
                    SMB2ShareAccess.ALL,
                    SMB2CreateDisposition.FILE_OPEN,
                    EnumSet.noneOf(SMB2CreateOptions::class.java),
                ).use { file ->
                    val size = file.fileInformation.standardInformation.endOfFile
                    if (size > limit) throw SmbException("Too large for a thumbnail")
                    val out = ByteArray(size.toInt())
                    var offset = 0
                    while (offset < out.size) {
                        val n = file.read(out, offset.toLong(), offset, minOf(CHUNK, out.size - offset))
                        if (n <= 0) break
                        offset += n
                    }
                    return if (offset == out.size) out else out.copyOf(offset)
                }
            }
            try {
                attempt()
            } catch (e: SmbException) {
                throw e
            } catch (e: Exception) {
                thumbLive.remove(server.id)?.let { runCatching { it.connection.close(true) } }
                try { attempt() } catch (again: Exception) { throw SmbException(describe(again), again) }
            }
        }
    }

    fun drop(serverId: String) {
        live.remove(serverId)?.let { l ->
            l.shares.values.forEach { runCatching { it.close() } }
            runCatching { l.session.close() }
            runCatching { l.connection.close() }
        }
    }

    fun forget(serverId: String) {
        drop(serverId)
        thumbLive.remove(serverId)?.let { runCatching { it.connection.close(true) } }
        preferred.remove(serverId)
    }

    fun closeAll() {
        live.keys.toList().forEach(::drop)
    }

    companion object {
        const val CHUNK = 1024 * 1024

        fun describe(e: Throwable?): String {
            val text = generateSequence(e) { it.cause }.mapNotNull { it.message }.joinToString(" ")
            return when {
                "STATUS_LOGON_FAILURE" in text -> "Wrong username or password"
                "STATUS_ACCESS_DENIED" in text -> "Access denied"
                "STATUS_BAD_NETWORK_NAME" in text -> "Share not found"
                "STATUS_OBJECT_NAME_NOT_FOUND" in text || "STATUS_OBJECT_PATH_NOT_FOUND" in text -> "Not found"
                "UnknownHost" in (e?.javaClass?.simpleName ?: "") || "Unable to resolve" in text -> "Address not found"
                "timed out" in text.lowercase() || "timeout" in text.lowercase() -> "Server did not answer"
                "refused" in text.lowercase() -> "Connection refused"
                else -> "Could not connect"
            }
        }
    }
}
