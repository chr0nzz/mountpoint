package dev.xyzlab.mountpoint.media

import dev.xyzlab.mountpoint.data.RemoteFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaTest {
    private fun f(name: String) = RemoteFile(name, name, false, 1, 0, false)

    @Test
    fun parsesLrcWithFractionsOffsetsAndRepeats() {
        val lines = Lyrics.parse(
            """
            [ti:Song]
            [offset:+250]
            [00:01.5]one
            [00:02.25][00:10.000]two
            [01:00]three
            not a lyric
            """.trimIndent(),
        )
        assertEquals(listOf(1750L, 2500L, 10250L, 60250L), lines.map { it.timeMs })
        assertEquals(listOf("one", "two", "two", "three"), lines.map { it.text })
    }

    @Test
    fun findsTheCurrentLine() {
        val lines = Lyrics.parse("[00:01.00]a\n[00:03.00]b\n[00:05.00]c")
        assertEquals(-1, Lyrics.current(lines, 500))
        assertEquals(0, Lyrics.current(lines, 1000))
        assertEquals(1, Lyrics.current(lines, 4999))
        assertEquals(2, Lyrics.current(lines, 99_000))
        assertEquals(-1, Lyrics.current(emptyList(), 0))
        assertEquals("01 Song.lrc", Lyrics.sidecarName("01 Song.flac"))
    }

    @Test
    fun titlesDropTrackNumbers() {
        assertEquals("Holocene", Queue.title("01 Holocene.flac"))
        assertEquals("Holocene", Queue.title("1 - Holocene.mp3"))
        assertEquals("2049", Queue.title("2049.flac"))
        assertEquals("Song", Queue.title("Song"))
    }

    @Test
    fun picksTheFolderCover() {
        assertEquals("Cover.JPG", Queue.cover(listOf(f("b.jpg"), f("Cover.JPG"), f("a.flac")))?.name)
        assertEquals("a.png", Queue.cover(listOf(f("b.jpg"), f("a.png")))?.name)
        assertEquals(null, Queue.cover(listOf(f("a.flac"))))
    }

    @Test
    fun resumesOnlyInTheMiddle() {
        assertEquals(0L, Resume.start(5_000, 600_000))
        assertEquals(300_000L, Resume.start(300_000, 600_000))
        assertEquals(0L, Resume.start(590_000, 600_000))
        assertEquals(20_000L, Resume.start(20_000, 0))
    }

    @Test
    fun formatsClockTimes() {
        assertEquals("0:05", clock(5_400))
        assertEquals("3:21", clock(201_000))
        assertEquals("1:56:02", clock(6_962_000))
        assertTrue(clock(-1).startsWith("0:00"))
    }
}
