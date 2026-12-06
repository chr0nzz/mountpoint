package dev.xyzlab.mountpoint

import dev.xyzlab.mountpoint.data.FolderType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FolderTypeTest {
    @Test
    fun matchesCommonNames() {
        assertEquals(FolderType.Music, FolderType.of("Music"))
        assertEquals(FolderType.Music, FolderType.of("music_library"))
        assertEquals(FolderType.Movies, FolderType.of("Movies 4K"))
        assertEquals(FolderType.Movies, FolderType.of("Kids Movies"))
        assertEquals(FolderType.Tv, FolderType.of("TV Shows"))
        assertEquals(FolderType.Tv, FolderType.of("tv-shows"))
        assertEquals(FolderType.Tv, FolderType.of("Anime"))
        assertEquals(FolderType.Photos, FolderType.of("DCIM"))
        assertEquals(FolderType.Downloads, FolderType.of("Downloads"))
        assertEquals(FolderType.Documents, FolderType.of("Docs"))
        assertEquals(FolderType.Books, FolderType.of("eBooks"))
        assertEquals(FolderType.Backups, FolderType.of("Time Machine"))
        assertEquals(FolderType.Games, FolderType.of("ROMs"))
    }

    @Test
    fun leavesOtherFoldersPlain() {
        assertNull(FolderType.of("Banff"))
        assertNull(FolderType.of("Projects 2026"))
        assertNull(FolderType.of(""))
        assertNull(FolderType.of(null))
        assertNull(FolderType.of("Musical theatre notes"))
    }
}
