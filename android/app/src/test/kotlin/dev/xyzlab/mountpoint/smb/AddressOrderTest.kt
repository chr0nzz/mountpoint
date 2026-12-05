package dev.xyzlab.mountpoint.smb

import org.junit.Assert.assertEquals
import org.junit.Test

class AddressOrderTest {
    @Test
    fun preferredGoesFirst() {
        assertEquals(listOf("b", "a"), AddressOrder.candidates(listOf("a", "b"), "b"))
        assertEquals(listOf("a", "b"), AddressOrder.candidates(listOf("a", "b"), null))
        assertEquals(listOf("a", "b"), AddressOrder.candidates(listOf("a", "b"), "gone"))
    }

    @Test
    fun errorsReadPlainly() {
        assertEquals("Wrong username or password", SmbPool.describe(RuntimeException("STATUS_LOGON_FAILURE (0xc000006d)")))
        assertEquals("Share not found", SmbPool.describe(RuntimeException("x", RuntimeException("STATUS_BAD_NETWORK_NAME"))))
        assertEquals("Could not connect", SmbPool.describe(null))
    }
}
