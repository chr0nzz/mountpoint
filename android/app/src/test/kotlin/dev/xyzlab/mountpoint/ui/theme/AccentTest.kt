package dev.xyzlab.mountpoint.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Test

class AccentTest {
    @Test
    fun unknownNamesFallBackToDefaults() {
        assertEquals(Accent.Mint, Accent.of(null))
        assertEquals(Accent.Mint, Accent.of("Teal"))
        assertEquals(ThemeMode.System, ThemeMode.of("Sepia"))
    }

    @Test
    fun knownNamesRoundTrip() {
        Accent.entries.forEach { assertEquals(it, Accent.of(it.name)) }
        ThemeMode.entries.forEach { assertEquals(it, ThemeMode.of(it.name)) }
    }

    @Test
    fun darkSelectionFollowsMode() {
        assertEquals(true, isDark(ThemeMode.System, true))
        assertEquals(false, isDark(ThemeMode.System, false))
        assertEquals(true, isDark(ThemeMode.Dark, false))
        assertEquals(false, isDark(ThemeMode.Light, true))
    }

    @Test
    fun schemeUsesAccentAsPrimary() {
        Accent.entries.forEach {
            assertEquals(it.dark, accentScheme(it, true).primary)
            assertEquals(it.light, accentScheme(it, false).primary)
        }
    }
}
