package dev.xyzlab.mountpoint.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.FileNotFoundException

class DocIdTest {
    @Test
    fun roundTrips() {
        val id = DocId("srv-1", "Photos", "Banff/IMG 1.jpg")
        assertEquals(id, DocId.parse(id.toString()))
        assertEquals(DocId("srv-1", "", ""), DocId.parse("srv-1::"))
        assertEquals("Banff/a:b.txt", DocId.parse("s:Media:Banff/a:b.txt").path)
    }

    @Test
    fun rejectsTraversalAndBadIds() {
        listOf("", "s", "s:Media", ":Media:x", "s::path", "s:Media:../etc", "s:Media:a/./b").forEach {
            assertThrows(FileNotFoundException::class.java) { DocId.parse(it) }
        }
    }

    @Test
    fun childrenStayInsideTheirParent() {
        assertTrue(DocId.isChild("s::", "s:Media:a"))
        assertTrue(DocId.isChild("s:Media:", "s:Media:a/b"))
        assertTrue(DocId.isChild("s:Media:a", "s:Media:a/b"))
        assertFalse(DocId.isChild("s:Media:a", "s:Media:ab"))
        assertFalse(DocId.isChild("s:Media:", "s:Photos:a"))
        assertFalse(DocId.isChild("s::", "t:Media:a"))
    }
}
