package dev.xyzlab.mountpoint.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import javax.crypto.KeyGenerator

class SecretBoxTest {
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val box = SecretBox { key }

    @Test
    fun roundTrips() {
        val sealed = box.seal("hunter2 ünïcode", "server-1")
        assertEquals("hunter2 ünïcode", box.open(sealed, "server-1"))
    }

    @Test
    fun ciphertextDiffersEachTime() {
        assertNotEquals(box.seal("same", "a"), box.seal("same", "a"))
    }

    @Test
    fun boundToServerId() {
        val sealed = box.seal("pw", "server-1")
        assertNull(box.open(sealed, "server-2"))
    }

    @Test
    fun tamperingIsDetected() {
        val raw = java.util.Base64.getDecoder().decode(box.seal("pw", "a"))
        raw[raw.size - 1] = (raw[raw.size - 1].toInt() xor 1).toByte()
        assertNull(box.open(java.util.Base64.getEncoder().encodeToString(raw), "a"))
        assertNull(box.open("not base64 !!", "a"))
    }

    @Test
    fun otherKeysCannotOpen() {
        val other = SecretBox { KeyGenerator.getInstance("AES").apply { init(256) }.generateKey() }
        assertNull(other.open(box.seal("pw", "a"), "a"))
    }
}
