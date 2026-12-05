package dev.xyzlab.mountpoint.transfer

import dev.xyzlab.mountpoint.data.Location
import dev.xyzlab.mountpoint.data.RemoteFile
import dev.xyzlab.mountpoint.data.Server
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PlanTest {
    private val s = Server("s", "Home", "nas")
    private fun pick(name: String, dir: Boolean = false) = Pick(s, Location("s", "Photos", name), RemoteFile(name, name, dir, 1, 0, false))

    @Test
    fun titlesDescribeTheSelection() {
        assertEquals("a.jpg", Plan.title(listOf(pick("a.jpg"))))
        assertEquals("3 photos", Plan.title(listOf(pick("a.jpg"), pick("b.png"), pick("c.heic"))))
        assertEquals("2 videos", Plan.title(listOf(pick("a.mp4"), pick("b.mkv"))))
        assertEquals("2 folders", Plan.title(listOf(pick("A", true), pick("B", true))))
        assertEquals("2 items", Plan.title(listOf(pick("a.jpg"), pick("b.pdf"))))
    }

    @Test
    fun sharedMimeIsAsNarrowAsPossible() {
        val m = mapOf("a.jpg" to "image/jpeg", "b.png" to "image/png", "c.mp4" to "video/mp4")
        assertEquals("image/jpeg", Plan.sharedMime(listOf("a.jpg")) { m.getValue(it) })
        assertEquals("image/*", Plan.sharedMime(listOf("a.jpg", "b.png")) { m.getValue(it) })
        assertEquals("*/*", Plan.sharedMime(listOf("a.jpg", "c.mp4")) { m.getValue(it) })
    }

    @Test
    fun offlinePathsStayInsideTheRoot() {
        val root = File("/data/offline")
        assertEquals(File("/data/offline/s/Photos/Banff/a.jpg"), Plan.offlineFile(root, Location("s", "Photos", "Banff/a.jpg")))
        val sneaky = Plan.offlineFile(root, Location("s", "Photos", "../../etc/passwd"))
        assertTrue(sneaky.canonicalPath.startsWith(root.canonicalPath))
    }
}
