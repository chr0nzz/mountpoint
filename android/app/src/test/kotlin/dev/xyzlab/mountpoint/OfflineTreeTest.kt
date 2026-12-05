package dev.xyzlab.mountpoint

import dev.xyzlab.mountpoint.data.OfflineFile
import dev.xyzlab.mountpoint.data.OfflineFolder
import dev.xyzlab.mountpoint.data.OfflineNode
import dev.xyzlab.mountpoint.data.OfflineTree
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineTreeTest {
    private var next = 1L
    private fun f(path: String, root: String?, share: String = "Media", size: Long = 10) =
        OfflineFile(next++, "s", share, path, path.substringAfterLast('/'), size, 0, "/x/$path", root = root)

    private val files = listOf(
        f("Music/Album/01 Song.flac", "Music/Album"),
        f("Music/Album/02 Song.flac", "Music/Album"),
        f("Music/Album/cover.jpg", "Music/Album"),
        f("Music/Album/Disc 2/01 Bonus.flac", "Music/Album"),
        f("Movies/Clip.mp4", "Movies/Clip.mp4"),
        f("Docs/old.pdf", null),
        f("Banff/IMG_0001.jpg", "", share = "Photos"),
        f("Banff/IMG_0002.jpg", "", share = "Photos"),
    )

    @Test
    fun keptFoldersStayFolders() {
        val top = OfflineTree.top(files)
        assertEquals(listOf("Album", "Photos", "Clip.mp4", "old.pdf"), top.map { it.name })
        val album = top[0] as OfflineNode.Folder
        assertEquals("Music/Album", album.path)
        assertEquals(4, album.files.size)
        assertEquals(40L, album.size)
        assertTrue(top[1] is OfflineNode.Folder && (top[1] as OfflineNode.Folder).path == "")
        assertTrue(top[2] is OfflineNode.Item)
        assertTrue(top[3] is OfflineNode.Item)
    }

    @Test
    fun browsesInsideFolders() {
        val inside = OfflineTree.children(files, OfflineFolder("s", "Media", "Music/Album"))
        assertEquals(listOf("Disc 2", "01 Song.flac", "02 Song.flac", "cover.jpg"), inside.map { it.name })
        val disc = inside[0] as OfflineNode.Folder
        assertEquals("Music/Album/Disc 2", disc.path)
        assertEquals(listOf("01 Bonus.flac"), OfflineTree.children(files, OfflineFolder("s", "Media", disc.path)).map { it.name })
        assertEquals(listOf("Banff"), OfflineTree.children(files, OfflineFolder("s", "Photos", "")).map { it.name })
    }

    @Test
    fun siblingsShareAFolder() {
        val song = files[1]
        assertEquals(listOf("01 Song.flac", "02 Song.flac", "cover.jpg"), OfflineTree.siblings(files, song).map { it.name })
    }

    @Test
    fun legacyRowsShowAsFiles() {
        val legacy = listOf(f("A/one.mp3", null), f("A/two.mp3", null))
        assertEquals(listOf("one.mp3", "two.mp3"), OfflineTree.top(legacy).map { it.name })
        val stale = listOf(f("B/x.mp3", "Elsewhere"))
        assertEquals(listOf("x.mp3"), OfflineTree.top(stale).map { it.name })
    }
}
