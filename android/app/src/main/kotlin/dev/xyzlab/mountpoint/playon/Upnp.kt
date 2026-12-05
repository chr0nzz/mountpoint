package dev.xyzlab.mountpoint.playon

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI

object MiniHttp {
    data class Response(val status: Int, val headers: Map<String, String>, val body: String)

    private const val MAX_BODY = 1024 * 1024

    fun request(url: String, method: String = "GET", headers: Map<String, String> = emptyMap(), body: String? = null, timeoutMs: Int = 5000): Response {
        val uri = URI(url)
        require(uri.scheme == "http") { "Only http is supported" }
        val host = uri.host ?: error("No host")
        val port = if (uri.port > 0) uri.port else 80
        val path = (uri.rawPath?.ifEmpty { "/" } ?: "/") + (uri.rawQuery?.let { "?$it" } ?: "")
        Socket().use { s ->
            s.connect(InetSocketAddress(host, port), timeoutMs)
            s.soTimeout = timeoutMs
            val payload = body?.toByteArray(Charsets.UTF_8)
            val head = StringBuilder("$method $path HTTP/1.1\r\nHost: $host:$port\r\nConnection: close\r\nUser-Agent: Mountpoint UPnP/1.0\r\n")
            headers.forEach { (k, v) -> head.append("$k: $v\r\n") }
            if (payload != null) head.append("Content-Length: ${payload.size}\r\n")
            head.append("\r\n")
            val out = s.getOutputStream()
            out.write(head.toString().toByteArray(Charsets.ISO_8859_1))
            if (payload != null) out.write(payload)
            out.flush()
            return read(s.getInputStream())
        }
    }

    fun read(input: InputStream): Response {
        val head = Request.read(input, 32 * 1024) ?: error("Bad response")
        val code = head.path.toIntOrNull() ?: error("Bad status")
        val headers = head.headers
        val raw = when {
            headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true -> chunked(input)
            headers["content-length"] != null -> exact(input, headers["content-length"]!!.trim().toInt())
            else -> rest(input)
        }
        return Response(code, headers, String(raw, Charsets.UTF_8))
    }

    private fun exact(input: InputStream, length: Int): ByteArray {
        require(length in 0..MAX_BODY) { "Body too large" }
        val buf = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = input.read(buf, read, length - read)
            if (n < 0) break
            read += n
        }
        return buf.copyOf(read)
    }

    private fun rest(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = try { input.read(buf) } catch (_: SocketTimeoutException) { -1 }
            if (n < 0) break
            out.write(buf, 0, n)
            require(out.size() <= MAX_BODY) { "Body too large" }
        }
        return out.toByteArray()
    }

    private fun line(input: InputStream): String {
        val sb = StringBuilder()
        while (true) {
            val c = input.read()
            if (c < 0 || c == '\n'.code) break
            if (c != '\r'.code) sb.append(c.toChar())
            require(sb.length < 1024) { "Bad chunk" }
        }
        return sb.toString()
    }

    private fun chunked(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        while (true) {
            val size = line(input).substringBefore(';').trim().toIntOrNull(16) ?: break
            if (size == 0) break
            out.write(exact(input, size))
            require(out.size() <= MAX_BODY) { "Body too large" }
            line(input)
        }
        return out.toByteArray()
    }
}

object Xml {
    fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&apos;")

    fun unescape(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'")
        .replace(Regex("&#(\\d+);")) { it.groupValues[1].toIntOrNull()?.let { c -> String(Character.toChars(c)) } ?: it.value }
        .replace(Regex("&#x([0-9a-fA-F]+);")) { it.groupValues[1].toIntOrNull(16)?.let { c -> String(Character.toChars(c)) } ?: it.value }
        .replace("&amp;", "&")

    fun first(xml: String, tag: String): String? =
        Regex("<(?:[A-Za-z0-9_]+:)?$tag(?:\\s[^>]*)?>(.*?)</(?:[A-Za-z0-9_]+:)?$tag>", RegexOption.DOT_MATCHES_ALL).find(xml)?.groupValues?.get(1)?.trim()?.let(::unescape)

    fun blocks(xml: String, tag: String): List<String> =
        Regex("<(?:[A-Za-z0-9_]+:)?$tag(?:\\s[^>]*)?>(.*?)</(?:[A-Za-z0-9_]+:)?$tag>", RegexOption.DOT_MATCHES_ALL).findAll(xml).map { it.groupValues[1] }.toList()
}

data class Renderer(
    val id: String,
    val name: String,
    val manufacturer: String,
    val model: String,
    val location: String,
    val avTransport: String,
    val rendering: String?,
) {
    val sonos: Boolean get() = manufacturer.contains("Sonos", ignoreCase = true)
    val kind: String get() = if (sonos) "Sonos" else "DLNA"
}

object Description {
    private const val AV = "urn:schemas-upnp-org:service:AVTransport:"
    private const val RC = "urn:schemas-upnp-org:service:RenderingControl:"

    fun parse(xml: String, location: String): Renderer? {
        val base = Xml.first(xml, "URLBase")?.takeIf { it.startsWith("http") } ?: location
        val services = Xml.blocks(xml, "service").map { (Xml.first(it, "serviceType") ?: "") to (Xml.first(it, "controlURL") ?: "") }
        val av = services.firstOrNull { it.first.startsWith(AV) }?.second?.takeIf { it.isNotEmpty() } ?: return null
        val rc = services.firstOrNull { it.first.startsWith(RC) }?.second?.takeIf { it.isNotEmpty() }
        val udn = Xml.first(xml, "UDN") ?: location
        val name = Xml.first(xml, "roomName") ?: Xml.first(xml, "friendlyName") ?: "Speaker"
        return Renderer(
            id = udn,
            name = name,
            manufacturer = Xml.first(xml, "manufacturer") ?: "",
            model = Xml.first(xml, "modelName") ?: "",
            location = location,
            avTransport = resolve(base, av),
            rendering = rc?.let { resolve(base, it) },
        )
    }

    fun resolve(base: String, path: String): String = runCatching { URI(base).resolve(path.trim()).toString() }.getOrDefault(path)
}

object Ssdp {
    const val TARGET = "urn:schemas-upnp-org:device:MediaRenderer:1"

    fun searchMessage(mx: Int = 2) = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: $mx\r\nST: $TARGET\r\n\r\n"

    fun location(response: String): String? = response.split("\r\n", "\n").firstOrNull { it.startsWith("location:", ignoreCase = true) }
        ?.substringAfter(':')?.trim()?.takeIf { it.startsWith("http://") }

    fun search(timeoutMs: Int = 2500, local: InetAddress? = null): Set<String> {
        val found = linkedSetOf<String>()
        DatagramSocket(if (local != null) InetSocketAddress(local, 0) else InetSocketAddress(0)).use { s ->
            s.soTimeout = 400
            val msg = searchMessage().toByteArray(Charsets.US_ASCII)
            val group = InetAddress.getByName("239.255.255.250")
            repeat(2) { s.send(DatagramPacket(msg, msg.size, group, 1900)) }
            val until = System.currentTimeMillis() + timeoutMs
            val buf = ByteArray(4096)
            while (System.currentTimeMillis() < until) {
                val p = DatagramPacket(buf, buf.size)
                try {
                    s.receive(p)
                } catch (_: SocketTimeoutException) {
                    continue
                }
                location(String(p.data, 0, p.length, Charsets.UTF_8))?.let { found += it }
            }
        }
        return found
    }
}

class UpnpError(message: String) : Exception(message)

class UpnpControl(private val renderer: Renderer, private val timeoutMs: Int = 5000) {
    data class Position(val positionMs: Long, val durationMs: Long, val uri: String?)

    fun call(service: String, url: String, action: String, args: List<Pair<String, String>>): String {
        val body = buildString {
            append("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
            append("<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>")
            append("<u:$action xmlns:u=\"$service\">")
            args.forEach { (k, v) -> append("<$k>${Xml.escape(v)}</$k>") }
            append("</u:$action></s:Body></s:Envelope>")
        }
        val r = MiniHttp.request(
            url, "POST",
            mapOf("Content-Type" to "text/xml; charset=\"utf-8\"", "SOAPACTION" to "\"$service#$action\""),
            body, timeoutMs,
        )
        if (r.status !in 200..299) {
            val detail = Xml.first(r.body, "errorDescription") ?: Xml.first(r.body, "errorCode") ?: "HTTP ${r.status}"
            throw UpnpError("$action failed: $detail")
        }
        return r.body
    }

    private fun av(action: String, vararg args: Pair<String, String>) = call(AV, renderer.avTransport, action, listOf("InstanceID" to "0") + args)

    fun load(url: String, metadata: String) = av("SetAVTransportURI", "CurrentURI" to url, "CurrentURIMetaData" to metadata)
    fun play() = av("Play", "Speed" to "1")
    fun pause() = av("Pause")
    fun stop() = av("Stop")
    fun seek(ms: Long) = av("Seek", "Unit" to "REL_TIME", "Target" to clock(ms))

    fun state(): String = Xml.first(av("GetTransportInfo"), "CurrentTransportState") ?: "NO_MEDIA_PRESENT"

    fun position(): Position {
        val x = av("GetPositionInfo")
        return Position(parseClock(Xml.first(x, "RelTime")), parseClock(Xml.first(x, "TrackDuration")), Xml.first(x, "TrackURI"))
    }

    fun volume(): Int? {
        val url = renderer.rendering ?: return null
        return Xml.first(call(RC, url, "GetVolume", listOf("InstanceID" to "0", "Channel" to "Master")), "CurrentVolume")?.toIntOrNull()
    }

    fun setVolume(v: Int) {
        val url = renderer.rendering ?: return
        call(RC, url, "SetVolume", listOf("InstanceID" to "0", "Channel" to "Master", "DesiredVolume" to v.coerceIn(0, 100).toString()))
    }

    companion object {
        const val AV = "urn:schemas-upnp-org:service:AVTransport:1"
        const val RC = "urn:schemas-upnp-org:service:RenderingControl:1"

        fun clock(ms: Long): String {
            val t = (ms.coerceAtLeast(0) / 1000)
            return "%d:%02d:%02d".format(t / 3600, t % 3600 / 60, t % 60)
        }

        fun parseClock(s: String?): Long {
            if (s.isNullOrBlank() || s.startsWith("NOT_IMPLEMENTED")) return 0
            val parts = s.trim().split(':')
            if (parts.size != 3) return 0
            val h = parts[0].toLongOrNull() ?: return 0
            val m = parts[1].toLongOrNull() ?: return 0
            val sec = parts[2].toDoubleOrNull() ?: return 0
            return (h * 3600 + m * 60) * 1000 + (sec * 1000).toLong()
        }
    }
}

object Didl {
    fun item(url: String, mime: String, title: String, artist: String?, album: String?, art: String?, video: Boolean, durationMs: Long = 0): String {
        val cls = if (video) "object.item.videoItem.movie" else "object.item.audioItem.musicTrack"
        val dur = if (durationMs > 0) " duration=\"${UpnpControl.clock(durationMs)}.000\"" else ""
        return buildString {
            append("<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\" xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\">")
            append("<item id=\"0\" parentID=\"-1\" restricted=\"1\">")
            append("<dc:title>${Xml.escape(title)}</dc:title>")
            if (!artist.isNullOrBlank()) append("<upnp:artist>${Xml.escape(artist)}</upnp:artist><dc:creator>${Xml.escape(artist)}</dc:creator>")
            if (!album.isNullOrBlank()) append("<upnp:album>${Xml.escape(album)}</upnp:album>")
            if (!art.isNullOrBlank()) append("<upnp:albumArtURI>${Xml.escape(art)}</upnp:albumArtURI>")
            append("<upnp:class>$cls</upnp:class>")
            append("<res protocolInfo=\"http-get:*:$mime:DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000\"$dur>${Xml.escape(url)}</res>")
            append("</item></DIDL-Lite>")
        }
    }
}
