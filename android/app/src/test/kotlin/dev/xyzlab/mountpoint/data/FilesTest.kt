package dev.xyzlab.mountpoint.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FilesTest {
    private fun f(name: String, dir: Boolean = false, size: Long = 0, modified: Long = 0, hidden: Boolean = false) =
        RemoteFile(name, name, dir, size, modified, hidden)

    @Test
    fun kindsFollowExtensionsCaseInsensitively() {
        assertEquals(FileKind.Image, FileKind.of("IMG_1.HEIC", false))
        assertEquals(FileKind.Video, FileKind.of("a.MkV", false))
        assertEquals(FileKind.Audio, FileKind.of("01 Song.flac", false))
        assertEquals(FileKind.Document, FileKind.of("lease.pdf", false))
        assertEquals(FileKind.Archive, FileKind.of("x.tar.gz", false))
        assertEquals(FileKind.Other, FileKind.of("README", false))
        assertEquals(FileKind.Folder, FileKind.of("photos.jpg", true))
    }

    @Test
    fun foldersComeFirstThenSortOrder() {
        val files = listOf(f("b.jpg", size = 3), f("Zed", true), f("a.jpg", size = 9), f("alpha", true))
        assertEquals(listOf("alpha", "Zed", "a.jpg", "b.jpg"), Listing.arrange(files, SortOrder.Name, false, true, KindFilter.All).map { it.name })
        assertEquals(listOf("Zed", "alpha", "b.jpg", "a.jpg"), Listing.arrange(files, SortOrder.Name, true, true, KindFilter.All).map { it.name })
        assertEquals(listOf("alpha", "Zed", "b.jpg", "a.jpg"), Listing.arrange(files, SortOrder.Size, false, true, KindFilter.All).map { it.name })
    }

    @Test
    fun hiddenFilesAndFiltersApply() {
        val files = listOf(f(".secret", hidden = true), f("song.mp3"), f("pic.png"), f("Folder", true))
        assertEquals(listOf("Folder", "pic.png", "song.mp3"), Listing.arrange(files, SortOrder.Name, false, false, KindFilter.All).map { it.name })
        assertEquals(listOf("Folder", "song.mp3"), Listing.arrange(files, SortOrder.Name, false, false, KindFilter.Audio).map { it.name })
        assertTrue(Listing.arrange(files, SortOrder.Name, false, true, KindFilter.All).any { it.name == ".secret" })
    }

    @Test
    fun locationsNavigate() {
        val root = Location("s", "Photos")
        val banff = root.child("Banff")
        assertEquals("Banff", banff.path)
        assertEquals("Banff/x", banff.child("x").path)
        assertEquals(root, banff.parent())
        assertNull(root.parent())
        assertEquals(listOf("Photos", "Banff"), banff.crumbs)
        assertEquals("Photos", root.name)
    }

    @Test
    fun pathsRejectTraversal() {
        listOf("..", ".", "a/b", "a\\b", "").forEach { bad ->
            assertThrows(IllegalArgumentException::class.java) { RemotePath.join("x", bad) }
        }
        assertEquals("a\\b\\c", RemotePath.toSmb("a/b/c"))
    }

    @Test
    fun sizesAreReadable() {
        assertEquals("999 B", Listing.size(999))
        assertEquals("1.5 KB", Listing.size(1500))
        assertEquals("3.1 TB", Listing.size(3_100_000_000_000))
        assertEquals("412 MB", Listing.size(412_000_000))
    }

    @Test
    fun serverAddressesSkipBlanksAndDuplicates() {
        assertEquals(listOf("nas.local", "100.1.2.3"), Server("1", "n", " nas.local ", "100.1.2.3").addresses)
        assertEquals(listOf("nas.local"), Server("1", "n", "nas.local", "nas.local").addresses)
        assertTrue(Server("1", "n", "h").guest)
        assertFalse(Server("1", "n", "h", username = "me").guest)
    }
}
