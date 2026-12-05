package dev.xyzlab.mountpoint.ui.icons

import org.junit.Assert.assertEquals
import org.junit.Test

class ServerIconTest {
    @Test
    fun storedNamesRoundTripAndUnknownFallsBack() {
        ServerIcon.entries.forEach { assertEquals(it, ServerIcon.of(it.name.lowercase())) }
        assertEquals(ServerIcon.Nas, ServerIcon.of(null))
        assertEquals(ServerIcon.Nas, ServerIcon.of("toaster"))
    }
}
