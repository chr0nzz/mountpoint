package dev.xyzlab.mountpoint.ui

import dev.xyzlab.mountpoint.ui.browse.ServerForm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ServerFormTest {
    @Test
    fun acceptsUsualAddresses() {
        listOf("nas.local", "192.168.1.20", "nas.tail3f2a.ts.net", "100.92.4.17", "fe80::1").forEach {
            assertNull(it, ServerForm.validate("", it, "445"))
        }
    }

    @Test
    fun rejectsBadInput() {
        assertNotNull(ServerForm.validate("", " ", "445"))
        assertNotNull(ServerForm.validate("", "nas/share", "445"))
        assertNotNull(ServerForm.validate("", "nas local", "445"))
        assertNotNull(ServerForm.validate("", "nas", "0"))
        assertNotNull(ServerForm.validate("", "nas", "70000"))
        assertNotNull(ServerForm.validate("x".repeat(61), "nas", "445"))
    }

    @Test
    fun cleansPastedUrls() {
        assertEquals("nas.local", ServerForm.cleanHost(" smb://nas.local/ "))
    }
}
