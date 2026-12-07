package dev.xyzlab.mountpoint

import dev.xyzlab.mountpoint.media.M3u
import dev.xyzlab.mountpoint.media.M3uEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.serialization.json.jsonArray

class M3uTest {
    @Test
    fun parsesExtendedAndPlainLists() {
        val text = "\uFEFF#EXTM3U\r\n#EXTINF:237,The Night Office - Paper Moons\r\n../Album/01 Paper Moons.flac\r\n\r\n# a comment\r\nLoose.mp3\r\n#EXTINF:-1,\r\nhttp://radio/stream\r\n"
        val e = M3u.parse(text)
        assertEquals(3, e.size)
        assertEquals(M3uEntry("../Album/01 Paper Moons.flac", "The Night Office - Paper Moons", 237), e[0])
        assertEquals(M3uEntry("Loose.mp3"), e[1])
        assertEquals(M3uEntry("http://radio/stream", null, -1), e[2])
    }

    @Test
    fun resolvesPaths() {
        val list = "Music/Playlists/Road.m3u8"
        assertEquals("Music/Album/01.flac", M3u.resolve(list, "../Album/01.flac"))
        assertEquals("Music/Playlists/a.mp3", M3u.resolve(list, "a.mp3"))
        assertEquals("Music/Album/02.flac", M3u.resolve(list, "..\\Album\\02.flac"))
        assertEquals("Other/x.mp3", M3u.resolve(list, "/Other/x.mp3"))
        assertEquals("Music/Album/a b.flac", M3u.resolve(list, "file:///Music/Album/a%20b.flac"))
        assertNull(M3u.resolve(list, "../../../x.mp3"))
        assertNull(M3u.resolve(list, "http://radio/stream"))
        assertNull(M3u.resolve(list, "C:\\Music\\x.mp3"))
        assertEquals("x.mp3", M3u.resolve("Top.m3u", "x.mp3"))
    }

    @Test
    fun writesRelativePathsThatResolveBack() {
        val list = "Music/Playlists/Road.m3u8"
        for (target in listOf("Music/Album/01.flac", "Music/Playlists/a.mp3", "Other/x.mp3", "top.mp3")) {
            assertEquals(target, M3u.resolve(list, M3u.relative(list, target)))
        }
        assertEquals("../Album/01.flac", M3u.relative(list, "Music/Album/01.flac"))
        assertEquals("Album/01.flac", M3u.relative("Road.m3u8", "Album/01.flac"))
        val text = M3u.write(listOf(M3uEntry("../Album/01.flac", "Artist - Song", 200), M3uEntry("b.mp3")))
        assertEquals("#EXTM3U\n#EXTINF:200,Artist - Song\n../Album/01.flac\nb.mp3\n", text)
        assertEquals(M3u.parse(text), listOf(M3uEntry("../Album/01.flac", "Artist - Song", 200), M3uEntry("b.mp3")))
    }

    @Test
    fun decodesUtf8AndLatin1() {
        assertEquals("Café.mp3", M3u.decode("Café.mp3".toByteArray(Charsets.UTF_8)))
        assertEquals("Café.mp3", M3u.decode(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "Café.mp3".toByteArray(Charsets.UTF_8)))
        assertEquals("Café.mp3", M3u.decode("Café.mp3".toByteArray(Charsets.ISO_8859_1)))
        assertTrue(M3u.isPlaylist("Road.M3U8"))
        assertFalse(M3u.isPlaylist("Road.txt"))
    }
}

class LyricsFetchTest {
    @org.junit.Test
    fun picksSyncedLyricsCloseToTheSongLength() {
        val list = kotlinx.serialization.json.Json.parseToJsonElement(
            """[{"duration":300,"syncedLyrics":"[00:01.00]wrong"},{"duration":201,"syncedLyrics":null,"plainLyrics":"a\nb"},{"duration":199,"syncedLyrics":"[00:02.00]right"}]""",
        ).jsonArray
        org.junit.Assert.assertEquals("[00:02.00]right", dev.xyzlab.mountpoint.media.LrcLib.pick(list, 200))
        val plain = dev.xyzlab.mountpoint.media.LrcLib.read("""{"syncedLyrics":"","plainLyrics":"one\ntwo"}""")!!
        val lines = dev.xyzlab.mountpoint.media.Lyrics.parse(plain)
        org.junit.Assert.assertEquals(listOf("one", "two"), lines.map { it.text })
        org.junit.Assert.assertFalse(dev.xyzlab.mountpoint.media.Lyrics.synced(lines))
        org.junit.Assert.assertTrue(dev.xyzlab.mountpoint.media.Lyrics.synced(dev.xyzlab.mountpoint.media.Lyrics.parse("[00:01.00]hi")))
    }
}
