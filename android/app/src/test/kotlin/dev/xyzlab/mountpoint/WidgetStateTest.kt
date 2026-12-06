package dev.xyzlab.mountpoint

import dev.xyzlab.mountpoint.widget.WidgetState
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class WidgetStateTest {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun roundTripsAndToleratesOldFiles() {
        val s = WidgetState.sample
        assertEquals(s, json.decodeFromString(WidgetState.serializer(), json.encodeToString(WidgetState.serializer(), s)))
        val old = json.decodeFromString(WidgetState.serializer(), """{"hasMedia":true,"title":"x","unknown":1}""")
        assertEquals("x", old.title)
        assertEquals("Phone", old.output)
        assertFalse(WidgetState().hasMedia)
    }

    @Test
    fun formatsClock() {
        assertEquals("0:00", dev.xyzlab.mountpoint.widget.clock(0))
        assertEquals("1:54", dev.xyzlab.mountpoint.widget.clock(114_000))
        assertEquals("1:02:05", dev.xyzlab.mountpoint.widget.clock(3_725_000))
    }

    @Test
    fun clampsProgress() {
        assertEquals(0f, WidgetState(durationMs = 0, positionMs = 5).fraction)
        assertEquals(0.5f, WidgetState(durationMs = 100, positionMs = 50).fraction)
        assertEquals(1f, WidgetState(durationMs = 100, positionMs = 500).fraction)
    }
}
