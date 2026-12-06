package dev.xyzlab.mountpoint

import dev.xyzlab.mountpoint.data.FileNames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FileNamesTest {
    @Test
    fun acceptsNormalNames() {
        assertNull(FileNames.problem("Holiday 2026"))
        assertNull(FileNames.problem("report.final.pdf"))
        assertNull(FileNames.problem("  spaced  "))
    }

    @Test
    fun rejectsBadNames() {
        assertEquals("Enter a name", FileNames.problem("   "))
        assertEquals("That name isn't allowed", FileNames.problem(".."))
        assertEquals("Names can't contain \\ / : * ? \" < > |", FileNames.problem("a:b"))
        assertEquals("Names can't end with a dot", FileNames.problem("name."))
        assertEquals("That name is too long", FileNames.problem("x".repeat(256)))
    }

    @Test
    fun cleansIncomingNames() {
        assertEquals("a_b_c.jpg", FileNames.clean("a/b:c.jpg"))
        assertEquals("file", FileNames.clean("..."))
        assertEquals("IMG_1.HEIC", FileNames.clean(" IMG_1.HEIC "))
    }
}
