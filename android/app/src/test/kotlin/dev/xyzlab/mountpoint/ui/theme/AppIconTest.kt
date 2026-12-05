package dev.xyzlab.mountpoint.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Test

class AppIconTest {
    @Test
    fun wallpaperColoursMapToTheClosestAccent() {
        assertEquals(Accent.Coral, AppIcon.nearest(0xFFD04A40.toInt()))
        assertEquals(Accent.Blue, AppIcon.nearest(0xFF2F6FE0.toInt()))
        assertEquals(Accent.Mint, AppIcon.nearest(0xFF1A9E8C.toInt()))
        assertEquals(Accent.Amber, AppIcon.nearest(0xFFC27A12.toInt()))
        assertEquals(Accent.Violet, AppIcon.nearest(0xFF7E44E8.toInt()))
        assertEquals(Accent.Lime, AppIcon.nearest(0xFF6A9A1A.toInt()))
        assertEquals(Accent.Graphite, AppIcon.nearest(0xFF8A8C90.toInt()))
    }

    @Test
    fun everyAccentHasALauncherAlias() {
        Accent.entries.forEach { assertEquals("dev.xyzlab.mountpoint.Launcher${it.name}", AppIcon.alias(it)) }
    }
}
