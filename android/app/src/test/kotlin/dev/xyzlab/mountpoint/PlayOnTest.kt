package dev.xyzlab.mountpoint

import dev.xyzlab.mountpoint.data.Location
import dev.xyzlab.mountpoint.playon.ByteRange
import dev.xyzlab.mountpoint.playon.Description
import dev.xyzlab.mountpoint.playon.Didl
import dev.xyzlab.mountpoint.playon.LanServer
import dev.xyzlab.mountpoint.playon.MediaFiles
import dev.xyzlab.mountpoint.playon.Mime
import dev.xyzlab.mountpoint.playon.MiniHttp
import dev.xyzlab.mountpoint.playon.Renderer
import dev.xyzlab.mountpoint.playon.Request
import dev.xyzlab.mountpoint.playon.Ssdp
import dev.xyzlab.mountpoint.playon.Subtitles
import dev.xyzlab.mountpoint.playon.Tags
import dev.xyzlab.mountpoint.playon.UpnpControl
import dev.xyzlab.mountpoint.playon.UpnpError
import dev.xyzlab.mountpoint.playon.Xml
import androidx.media3.common.MediaMetadata
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import kotlin.concurrent.thread

class PlayOnTest {
    private val bytes = ByteArray(300_000) { (it % 251).toByte() }

    private val files = object : MediaFiles {
        override suspend fun open(location: Location): MediaFiles.Opened {
            val data = when {
                location.path.endsWith(".srt") -> "1\r\n00:00:00,500 --> 00:00:02,000\r\nHello\r\n".toByteArray()
                location.path == "missing.mp3" -> error("gone")
                else -> bytes
            }
            return object : MediaFiles.Opened {
                override val size = data.size.toLong()
                override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
                    if (position >= data.size) return -1
                    val n = minOf(length, data.size - position.toInt())
                    System.arraycopy(data, position.toInt(), buffer, offset, n)
                    return n
                }
                override fun close() {}
            }
        }
    }

    private fun raw(url: String, extra: String = "", method: String = "GET"): Pair<String, ByteArray> {
        val u = java.net.URI(url)
        Socket(u.host, u.port).use { s ->
            s.getOutputStream().write("$method ${u.rawPath} HTTP/1.1\r\nHost: x\r\n$extra\r\n".toByteArray())
            val all = s.getInputStream().readBytes()
            val split = String(all, Charsets.ISO_8859_1).indexOf("\r\n\r\n")
            return String(all, 0, split, Charsets.ISO_8859_1) to all.copyOfRange(split + 4, all.size)
        }
    }

    @Test
    fun parsesRanges() {
        assertEquals(ByteRange.Companion.Parsed.Whole, ByteRange.parse(null, 100))
        assertEquals(ByteRange.Companion.Parsed.Part(ByteRange(0, 9)), ByteRange.parse("bytes=0-9", 100))
        assertEquals(ByteRange.Companion.Parsed.Part(ByteRange(90, 99)), ByteRange.parse("bytes=90-", 100))
        assertEquals(ByteRange.Companion.Parsed.Part(ByteRange(90, 99)), ByteRange.parse("bytes=-10", 100))
        assertEquals(ByteRange.Companion.Parsed.Part(ByteRange(50, 99)), ByteRange.parse("bytes=50-500", 100))
        listOf("bytes=100-", "bytes=9-3", "bytes=0-1,4-5", "items=0-1", "bytes=-0", "bytes=x-").forEach {
            assertEquals(it, ByteRange.Companion.Parsed.Invalid, ByteRange.parse(it, 100))
        }
    }

    @Test
    fun parsesRequestsAndHelpers() {
        val r = Request.read(ByteArrayInputStream("GET /a/b HTTP/1.1\r\nRange: bytes=0-1\r\nHost: x\r\n\r\nBODY".toByteArray()))
        assertEquals("GET", r?.method)
        assertEquals("/a/b", r?.path)
        assertEquals("bytes=0-1", r?.headers?.get("range"))
        assertNull(Request.read(ByteArrayInputStream("GET / HTTP/1.1\r\n".toByteArray())))
        assertEquals("WEBVTT\n\n1\n00:00:00.500 --> 00:00:02.000\nHello\n", Subtitles.srtToVtt("\uFEFF1\r\n00:00:00,500 --> 00:00:02,000\r\nHello\r\n"))
        assertEquals("audio/flac", Mime.of("01 Song.FLAC"))
        assertEquals("video/x-matroska", Mime.of("a.mkv"))
        assertEquals("application/octet-stream", Mime.of("noext"))
        assertEquals("a &amp; &lt;b&gt;", Xml.escape("a & <b>"))
        assertEquals("a & <b> é", Xml.unescape("a &amp; &lt;b&gt; &#233;"))
        assertEquals("1:02:05", UpnpControl.clock(3_725_000))
        assertEquals(3_725_500, UpnpControl.parseClock("1:02:05.500"))
        assertEquals(0, UpnpControl.parseClock("NOT_IMPLEMENTED"))
    }

    @Test
    fun servesRangesSubtitlesAndRejectsStrangers() {
        val server = LanServer(files) { InetAddress.getLoopbackAddress() }
        try {
            val url = server.url(Location("s", "Media", "Movies/Clip.mp4"))!!
            assertTrue(url.startsWith("http://127.0.0.1:"))
            assertTrue(url.endsWith("/Clip.mp4"))
            assertEquals(Location("s", "Media", "Movies/Clip.mp4"), server.location(url))

            val (head, body) = raw(url, "Range: bytes=1000-1999\r\n")
            assertTrue(head, head.startsWith("HTTP/1.1 206"))
            assertTrue(head.contains("Content-Range: bytes 1000-1999/300000"))
            assertTrue(head.contains("Content-Type: video/mp4"))
            assertTrue(head.contains("Access-Control-Allow-Origin: *"))
            assertTrue(body.contentEquals(bytes.copyOfRange(1000, 2000)))

            val (fullHead, full) = raw(url)
            assertTrue(fullHead.startsWith("HTTP/1.1 200"))
            assertTrue(full.contentEquals(bytes))

            val (headOnly, empty) = raw(url, method = "HEAD")
            assertTrue(headOnly.contains("Content-Length: 300000"))
            assertEquals(0, empty.size)

            assertTrue(raw(url, "Range: bytes=300000-\r\n").first.startsWith("HTTP/1.1 416"))
            assertTrue(raw(url, method = "POST").first.startsWith("HTTP/1.1 405"))
            assertTrue(raw(url.replace(Regex("/[0-9a-f]{48}/"), "/" + "0".repeat(48) + "/")).first.startsWith("HTTP/1.1 404"))
            assertTrue(raw(server.url(Location("s", "Media", "missing.mp3"))!!).first.startsWith("HTTP/1.1 404"))

            val vtt = server.url(Location("s", "Media", "Movies/Clip.en.srt"), LanServer.Kind.Vtt)!!
            assertTrue(vtt.endsWith("/Clip.en.vtt"))
            val (vh, vb) = raw(vtt)
            assertTrue(vh.contains("Content-Type: text/vtt"))
            assertTrue(String(vb).startsWith("WEBVTT\n\n1\n00:00:00.500 --> 00:00:02.000"))
        } finally {
            server.stop()
        }
        assertFalse(server.running)
    }

    @Test
    fun servesEmbeddedCoverArt() {
        val png = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 1, 2, 3)
        val song = Location("s", "Media", "Music/01 Song.flac")
        val server = LanServer(files, art = { if (it == song) png else null }) { InetAddress.getLoopbackAddress() }
        try {
            val url = server.url(song, LanServer.Kind.Art)!!
            assertTrue(url.endsWith("/cover"))
            val (head, body) = raw(url)
            assertTrue(head, head.startsWith("HTTP/1.1 200"))
            assertTrue(head.contains("Content-Type: image/png"))
            assertArrayEquals(png, body)
            assertTrue(raw(server.url(Location("s", "Media", "Music/02 Other.flac"), LanServer.Kind.Art)!!).first.startsWith("HTTP/1.1 404"))
        } finally {
            server.stop()
        }
    }

    @Test
    fun mergesTagsUnderQueueMetadata() {
        val art = byteArrayOf(1, 2, 3)
        val item = MediaMetadata.Builder().setDisplayTitle("01 Song").setAlbumTitle("Folder").build()
        val tags = MediaMetadata.Builder().setTitle("Song").setArtist("Artist").setAlbumTitle("Album")
            .setArtworkData(art, MediaMetadata.PICTURE_TYPE_FRONT_COVER).build()
        val merged = Tags.merge(item, tags)
        assertEquals("Song", merged.title)
        assertEquals("01 Song", merged.displayTitle)
        assertEquals("Artist", merged.artist)
        assertEquals("Folder", merged.albumTitle)
        assertArrayEquals(art, merged.artworkData)
        assertEquals(item, Tags.merge(item, null))
        assertEquals("image/jpeg", Tags.imageType(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0)))
        assertEquals("image/webp", Tags.imageType("RIFF0000WEBPVP8 ".toByteArray()))
    }

    @Test
    fun refusesWithoutNetwork() {
        val server = LanServer(files) { null }
        assertNull(server.url(Location("s", "Media", "a.mp3")))
        assertFalse(server.running)
    }

    @Test
    fun parsesSsdpAndDescriptions() {
        val reply = "HTTP/1.1 200 OK\r\nCACHE-CONTROL: max-age=1800\r\nLOCATION: http://192.168.1.20:1400/xml/device_description.xml\r\nST: ${Ssdp.TARGET}\r\n\r\n"
        assertEquals("http://192.168.1.20:1400/xml/device_description.xml", Ssdp.location(reply))
        assertNull(Ssdp.location("HTTP/1.1 200 OK\r\nLocation: https://x/\r\n\r\n"))
        assertTrue(Ssdp.searchMessage().contains("ST: urn:schemas-upnp-org:device:MediaRenderer:1"))

        val sonos = """<?xml version="1.0"?><root xmlns="urn:schemas-upnp-org:device-1-0"><device>
            <friendlyName>192.168.1.20 - Sonos One</friendlyName><manufacturer>Sonos, Inc.</manufacturer><modelName>Sonos One</modelName>
            <roomName>Kitchen &amp; Dining</roomName><UDN>uuid:RINCON_1</UDN>
            <serviceList><service><serviceType>urn:schemas-upnp-org:service:AlarmClock:1</serviceType><controlURL>/AlarmClock/Control</controlURL></service></serviceList>
            <deviceList><device><deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType><serviceList>
            <service><serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType><controlURL>/MediaRenderer/RenderingControl/Control</controlURL></service>
            <service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType><controlURL>/MediaRenderer/AVTransport/Control</controlURL></service>
            </serviceList></device></deviceList></device></root>"""
        val r = Description.parse(sonos, "http://192.168.1.20:1400/xml/device_description.xml")!!
        assertEquals("Kitchen & Dining", r.name)
        assertEquals("uuid:RINCON_1", r.id)
        assertEquals("http://192.168.1.20:1400/MediaRenderer/AVTransport/Control", r.avTransport)
        assertEquals("http://192.168.1.20:1400/MediaRenderer/RenderingControl/Control", r.rendering)
        assertTrue(r.sonos)
        assertEquals("Sonos", r.kind)

        val tv = """<root><URLBase>http://10.0.0.5:9197/</URLBase><device><friendlyName>Office TV</friendlyName><manufacturer>Acme</manufacturer>
            <modelName>Acme TV 55</modelName><UDN>uuid:tv</UDN><serviceList><service><serviceType>urn:schemas-upnp-org:service:AVTransport:2</serviceType>
            <controlURL>upnp/control/AVTransport1</controlURL></service></serviceList></device></root>"""
        val t = Description.parse(tv, "http://10.0.0.5:9197/dmr")!!
        assertEquals("Office TV", t.name)
        assertEquals("http://10.0.0.5:9197/upnp/control/AVTransport1", t.avTransport)
        assertNull(t.rendering)
        assertEquals("DLNA", t.kind)

        assertNull(Description.parse("<root><device><friendlyName>Printer</friendlyName></device></root>", "http://x/"))
        assertNull(Description.parse("<!DOCTYPE x [<!ENTITY e SYSTEM \"file:///etc/passwd\">]><root>&e;</root>", "http://x/"))
    }

    @Test
    fun buildsDidl() {
        val d = Didl.item("http://1.2.3.4:5/t/i/a b.flac", "audio/flac", "Song <1> & co", "Artist", "Album", "http://1.2.3.4:5/t/j/cover.jpg", false, 61_000)
        assertTrue(d.contains("<dc:title>Song &lt;1&gt; &amp; co</dc:title>"))
        assertTrue(d.contains("<upnp:class>object.item.audioItem.musicTrack</upnp:class>"))
        assertTrue(d.contains("protocolInfo=\"http-get:*:audio/flac:DLNA.ORG_OP=01"))
        assertTrue(d.contains("duration=\"0:01:01.000\""))
        assertTrue(d.contains("<upnp:albumArtURI>http://1.2.3.4:5/t/j/cover.jpg</upnp:albumArtURI>"))
        assertTrue(Didl.item("u", "video/mp4", "Clip", null, null, null, true).contains("object.item.videoItem.movie"))
    }

    @Test
    fun controlsARenderer() {
        val calls = Collections.synchronizedList(mutableListOf<Pair<String, String>>())
        val socket = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
        val t = thread(isDaemon = true) {
            while (!socket.isClosed) {
                val c = runCatching { socket.accept() }.getOrNull() ?: break
                c.use {
                    val input = it.getInputStream()
                    val req = Request.read(input) ?: return@use
                    val len = req.headers["content-length"]?.toInt() ?: 0
                    val body = String(input.readNBytes(len))
                    val action = req.headers["soapaction"]!!.trim('"').substringAfter('#')
                    calls += action to body
                    val (status, xml) = when (action) {
                        "GetTransportInfo" -> 200 to "<CurrentTransportState>PLAYING</CurrentTransportState>"
                        "GetPositionInfo" -> 200 to "<TrackURI>http://a/b</TrackURI><RelTime>0:00:42</RelTime><TrackDuration>0:03:10</TrackDuration>"
                        "GetVolume" -> 200 to "<CurrentVolume>37</CurrentVolume>"
                        "Seek" -> 500 to "<UPnPError><errorCode>710</errorCode><errorDescription>Seek mode not supported</errorDescription></UPnPError>"
                        else -> 200 to ""
                    }
                    val payload = "<s:Envelope><s:Body><u:${action}Response>$xml</u:${action}Response></s:Body></s:Envelope>"
                    val chunk = Integer.toHexString(payload.toByteArray().size)
                    it.getOutputStream().write("HTTP/1.1 $status X\r\nTransfer-Encoding: chunked\r\n\r\n$chunk\r\n$payload\r\n0\r\n\r\n".toByteArray())
                }
            }
        }
        try {
            val base = "http://127.0.0.1:${socket.localPort}"
            val c = UpnpControl(Renderer("id", "TV", "Acme", "M", "$base/d.xml", "$base/av", "$base/rc"))
            c.load("http://x/a&b.mp3", "<DIDL-Lite/>")
            c.play()
            assertEquals("PLAYING", c.state())
            val p = c.position()
            assertEquals(42_000, p.positionMs)
            assertEquals(190_000, p.durationMs)
            assertEquals(37, c.volume())
            c.setVolume(150)
            val error = runCatching { c.seek(5000) }.exceptionOrNull()
            assertTrue(error is UpnpError && error.message!!.contains("Seek mode not supported"))
            val load = calls.first { it.first == "SetAVTransportURI" }.second
            assertTrue(load.contains("<CurrentURI>http://x/a&amp;b.mp3</CurrentURI>"))
            assertTrue(load.contains("<CurrentURIMetaData>&lt;DIDL-Lite/&gt;</CurrentURIMetaData>"))
            assertTrue(calls.first { it.first == "SetVolume" }.second.contains("<DesiredVolume>100</DesiredVolume>"))
            assertTrue(calls.first { it.first == "Seek" }.second.contains("<Target>0:00:05</Target>"))
        } finally {
            socket.close()
            t.join(1000)
        }
    }

    @Test
    fun readsHttpBodies() {
        val plain = MiniHttp.read(ByteArrayInputStream("HTTP/1.1 200 OK\r\nContent-Length: 5\r\n\r\nhello world".toByteArray()))
        assertEquals(200, plain.status)
        assertEquals("hello", plain.body)
        val chunked = MiniHttp.read(ByteArrayInputStream("HTTP/1.1 404 NF\r\nTransfer-Encoding: chunked\r\n\r\n3\r\nabc\r\n2;x=y\r\nde\r\n0\r\n\r\n".toByteArray()))
        assertEquals(404, chunked.status)
        assertEquals("abcde", chunked.body)
        assertNotNull(MiniHttp.read(ByteArrayInputStream("HTTP/1.0 200 OK\r\n\r\nuntil close".toByteArray())).body)
    }
}
