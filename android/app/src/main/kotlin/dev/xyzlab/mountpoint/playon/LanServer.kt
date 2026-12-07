package dev.xyzlab.mountpoint.playon

import dev.xyzlab.mountpoint.data.Location
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.BufferedOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class ByteRange(val start: Long, val end: Long) {
    val length: Long get() = end - start + 1

    companion object {
        sealed interface Parsed {
            data object Whole : Parsed
            data class Part(val range: ByteRange) : Parsed
            data object Invalid : Parsed
        }

        fun parse(header: String?, size: Long): Parsed {
            if (header == null || size <= 0) return Parsed.Whole
            val value = header.trim()
            if (!value.startsWith("bytes=", ignoreCase = true) || value.contains(',')) return Parsed.Invalid
            val spec = value.substring(6)
            val dash = spec.indexOf('-')
            if (dash < 0) return Parsed.Invalid
            val a = spec.substring(0, dash).trim()
            val b = spec.substring(dash + 1).trim()
            if (a.isEmpty()) {
                val suffix = b.toLongOrNull() ?: return Parsed.Invalid
                if (suffix <= 0) return Parsed.Invalid
                return Parsed.Part(ByteRange(maxOf(0, size - suffix), size - 1))
            }
            val start = a.toLongOrNull() ?: return Parsed.Invalid
            if (start < 0 || start >= size) return Parsed.Invalid
            val end = if (b.isEmpty()) size - 1 else minOf(b.toLongOrNull() ?: return Parsed.Invalid, size - 1)
            if (end < start) return Parsed.Invalid
            return Parsed.Part(ByteRange(start, end))
        }
    }
}

data class Request(val method: String, val path: String, val headers: Map<String, String>) {
    companion object {
        fun read(input: InputStream, limit: Int = 16 * 1024): Request? {
            val head = StringBuilder()
            var last4 = 0
            while (head.length < limit) {
                val c = input.read()
                if (c < 0) return null
                head.append(c.toChar())
                last4 = (last4 shl 8) or c
                if (last4 == 0x0D0A0D0A) break
            }
            if (last4 != 0x0D0A0D0A) return null
            return parse(head.toString())
        }

        fun parse(text: String): Request? {
            val lines = text.split("\r\n")
            val first = lines.firstOrNull()?.split(' ') ?: return null
            if (first.size < 2) return null
            val headers = lines.drop(1).mapNotNull { line ->
                val i = line.indexOf(':')
                if (i <= 0) null else line.substring(0, i).trim().lowercase() to line.substring(i + 1).trim()
            }.toMap()
            return Request(first[0], first[1], headers)
        }
    }
}

object Subtitles {
    private val stamp = Regex("""(\d{1,2}:\d{2}:\d{2}),(\d{3})""")

    fun srtToVtt(srt: String): String {
        val body = srt.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
        return "WEBVTT\n\n" + stamp.replace(body) { "${it.groupValues[1]}.${it.groupValues[2]}" }.trim() + "\n"
    }
}

object Mime {
    private val map = mapOf(
        "mp3" to "audio/mpeg", "flac" to "audio/flac", "m4a" to "audio/mp4", "aac" to "audio/aac",
        "ogg" to "audio/ogg", "oga" to "audio/ogg", "opus" to "audio/ogg", "wav" to "audio/wav", "aif" to "audio/aiff", "aiff" to "audio/aiff",
        "mp4" to "video/mp4", "m4v" to "video/mp4", "mov" to "video/quicktime", "mkv" to "video/x-matroska", "webm" to "video/webm",
        "avi" to "video/x-msvideo", "ts" to "video/mp2t", "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png",
        "webp" to "image/webp", "gif" to "image/gif", "heic" to "image/heic", "srt" to "application/x-subrip", "vtt" to "text/vtt",
    )

    fun of(name: String): String = map[name.substringAfterLast('.', "").lowercase()] ?: "application/octet-stream"
}

interface MediaFiles {
    interface Opened : AutoCloseable {
        val size: Long
        fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int
    }

    suspend fun open(location: Location): Opened
}

class LanServer(
    private val files: MediaFiles,
    private val art: suspend (Location) -> ByteArray? = { null },
    private val address: () -> InetAddress?,
) {
    enum class Kind { File, Vtt, Art }
    private data class Route(val location: Location, val kind: Kind)

    private val token: String = ByteArray(24).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
    private val routes = ConcurrentHashMap<String, Route>()
    private val reverse = ConcurrentHashMap<String, Location>()
    private var socket: ServerSocket? = null
    private var scope: CoroutineScope? = null
    private var host: InetAddress? = null

    val running: Boolean get() = socket?.isClosed == false

    @Synchronized
    fun start(): Boolean {
        if (running) return true
        val bind = address() ?: return false
        val s = ServerSocket()
        s.reuseAddress = true
        s.bind(InetSocketAddress(bind, 0))
        socket = s
        host = bind
        val sc = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = sc
        sc.launch {
            while (!s.isClosed) {
                val client = runCatching { s.accept() }.getOrNull() ?: break
                sc.launch { runCatching { client.use { serve(it) } } }
            }
        }
        return true
    }

    @Synchronized
    fun stop() {
        runCatching { socket?.close() }
        socket = null
        scope?.cancel()
        scope = null
        routes.clear()
        reverse.clear()
    }

    fun url(location: Location, kind: Kind = Kind.File): String? {
        if (!start()) return null
        val s = socket ?: return null
        val id = UUID.randomUUID().toString()
        routes[id] = Route(location, kind)
        val name = location.path.substringAfterLast('/').let {
            when (kind) {
                Kind.Vtt -> it.substringBeforeLast('.') + ".vtt"
                Kind.Art -> "cover"
                Kind.File -> it
            }
        }
        val encoded = URLEncoder.encode(name, "UTF-8").replace("+", "%20")
        val ip = host?.hostAddress ?: return null
        val url = "http://$ip:${s.localPort}/$token/$id/$encoded"
        reverse[url] = location
        return url
    }

    fun location(url: String): Location? = reverse[url]

    private fun route(path: String): Route? {
        val parts = path.substringBefore('?').split('/').filter { it.isNotEmpty() }
        if (parts.size < 2 || parts[0] != token) return null
        return routes[parts[1]]
    }

    private fun serve(client: Socket) {
        client.soTimeout = 30_000
        val input = client.getInputStream()
        val out = BufferedOutputStream(client.getOutputStream(), 64 * 1024)
        val request = Request.read(input) ?: return
        if (request.method != "GET" && request.method != "HEAD") return status(out, 405, "Method Not Allowed")
        val route = route(request.path) ?: return status(out, 404, "Not Found")
        if (route.kind == Kind.Art) return cover(out, request, route.location)
        val opened = runCatching { runBlocking { files.open(route.location) } }.getOrNull() ?: return status(out, 404, "Not Found")
        opened.use { file ->
            if (route.kind == Kind.Vtt) return vtt(out, request, file)
            val size = file.size
            val parsed = ByteRange.parse(request.headers["range"], size)
            if (parsed is ByteRange.Companion.Parsed.Invalid) {
                write(out, "HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$size\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                return out.flush()
            }
            val range = (parsed as? ByteRange.Companion.Parsed.Part)?.range ?: ByteRange(0, maxOf(0, size - 1))
            val head = StringBuilder()
            if (parsed is ByteRange.Companion.Parsed.Part) {
                head.append("HTTP/1.1 206 Partial Content\r\nContent-Range: bytes ${range.start}-${range.end}/$size\r\n")
            } else {
                head.append("HTTP/1.1 200 OK\r\n")
            }
            head.append("Content-Type: ${Mime.of(route.location.path)}\r\n")
            head.append("Content-Length: ${if (size == 0L) 0 else range.length}\r\n")
            head.append(COMMON)
            write(out, head.toString())
            if (request.method == "HEAD" || size == 0L) return out.flush()
            val buffer = ByteArray(256 * 1024)
            var position = range.start
            while (position <= range.end) {
                val want = minOf(buffer.size.toLong(), range.end - position + 1).toInt()
                val n = file.read(position, buffer, 0, want)
                if (n <= 0) break
                out.write(buffer, 0, n)
                position += n
            }
            out.flush()
        }
    }

    private fun cover(out: OutputStream, request: Request, location: Location) {
        val bytes = runCatching { runBlocking { art(location) } }.getOrNull() ?: return status(out, 404, "Not Found")
        write(out, "HTTP/1.1 200 OK\r\nContent-Type: ${Tags.imageType(bytes)}\r\nContent-Length: ${bytes.size}\r\n$COMMON")
        if (request.method == "GET") out.write(bytes)
        out.flush()
    }

    private fun vtt(out: OutputStream, request: Request, file: MediaFiles.Opened) {
        if (file.size > MAX_SUBTITLE) return status(out, 413, "Payload Too Large")
        val bytes = ByteArray(file.size.toInt())
        var read = 0
        while (read < bytes.size) {
            val n = file.read(read.toLong(), bytes, read, bytes.size - read)
            if (n <= 0) break
            read += n
        }
        val text = String(bytes, 0, read, Charsets.UTF_8)
        val body = (if (text.trimStart('\uFEFF').startsWith("WEBVTT")) text else Subtitles.srtToVtt(text)).toByteArray()
        write(out, "HTTP/1.1 200 OK\r\nContent-Type: text/vtt; charset=utf-8\r\nContent-Length: ${body.size}\r\n$COMMON")
        if (request.method == "GET") out.write(body)
        out.flush()
    }

    private fun status(out: OutputStream, code: Int, text: String) {
        write(out, "HTTP/1.1 $code $text\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
        out.flush()
    }

    private fun write(out: OutputStream, text: String) = out.write(text.toByteArray(Charsets.ISO_8859_1))

    companion object {
        const val MAX_SUBTITLE = 4L * 1024 * 1024
        private const val COMMON = "Accept-Ranges: bytes\r\n" +
            "Access-Control-Allow-Origin: *\r\n" +
            "Cache-Control: no-store\r\n" +
            "transferMode.dlna.org: Streaming\r\n" +
            "contentFeatures.dlna.org: DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000\r\n" +
            "Connection: close\r\n\r\n"
    }
}
