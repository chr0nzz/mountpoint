package dev.xyzlab.mountpoint

import dev.xyzlab.mountpoint.media.Chapter
import dev.xyzlab.mountpoint.media.Mp4Chapters
import org.junit.Assert.assertEquals
import org.junit.Test

class Mp4ChaptersTest {
    private val bytes = javaClass.classLoader!!.getResourceAsStream("book.m4b")!!.readBytes()
    private val src = object : Mp4Chapters.Source {
        override val size = bytes.size.toLong()
        override fun read(position: Long, length: Int) = bytes.copyOfRange(position.toInt(), (position + length).toInt().coerceAtMost(bytes.size))
    }
    private val expected = listOf(Chapter(0, "Opening"), Chapter(30_000, "The Middle Part"), Chapter(60_000, "Ending"))

    @Test
    fun readsNeroChapters() {
        assertEquals(expected, Mp4Chapters.read(src))
    }

    @Test
    fun readsTheQuickTimeChapterTrack() {
        assertEquals(expected, Mp4Chapters.read(src, preferNero = false))
    }

    @Test
    fun findsTheCurrentChapter() {
        assertEquals(-1, Mp4Chapters.current(emptyList(), 5))
        assertEquals(0, Mp4Chapters.current(expected, 29_999))
        assertEquals(1, Mp4Chapters.current(expected, 30_000))
        assertEquals(2, Mp4Chapters.current(expected, 95_000))
    }
}
