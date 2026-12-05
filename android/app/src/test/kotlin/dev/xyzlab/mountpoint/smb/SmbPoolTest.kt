package dev.xyzlab.mountpoint.smb

import dev.xyzlab.mountpoint.data.Location
import dev.xyzlab.mountpoint.data.Server
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

class SmbPoolTest {
    private val target = System.getenv("MOUNTPOINT_SMB_TEST").orEmpty()
    private lateinit var pool: SmbPool
    private val passwords = mutableMapOf<String, String>()

    private fun server(id: String, host: String = target.substringBefore(':'), alt: String = "", user: String = "tester") =
        Server(id, id, host, alt, target.substringAfter(':', "445").toInt(), username = user)

    @Before
    fun setUp() {
        assumeTrue("Set MOUNTPOINT_SMB_TEST to run SMB tests", target.isNotEmpty())
        pool = SmbPool({ passwords[it] }, connectSeconds = 3)
        passwords["ok"] = "mountpoint-test"
        passwords["alt"] = "mountpoint-test"
        passwords["bad"] = "wrong"
    }

    @After
    fun tearDown() {
        if (::pool.isInitialized) pool.closeAll()
    }

    @Test
    fun listsSharesWithoutAdminShares() = runBlocking<Unit> {
        val names = pool.shares(server("ok")).map { it.name }
        assertTrue(names.containsAll(listOf("Media", "Photos", "Public")))
        assertFalse(names.any { it.endsWith("$") })
    }

    @Test
    fun listsSharesAgainAndInParallel() = runBlocking<Unit> {
        val s = server("ok")
        repeat(3) { assertTrue(pool.shares(s).isNotEmpty()) }
        val results = (1..4).map { async(kotlinx.coroutines.Dispatchers.IO) { pool.shares(s).size } }.map { it.await() }
        assertTrue(results.all { it == results.first() })
        pool.list(s, Location("ok", "Media"))
        assertTrue(pool.shares(s).isNotEmpty())
    }

    @Test
    fun listsFoldersAndMarksHiddenFiles() = runBlocking<Unit> {
        val root = pool.list(server("ok"), Location("ok", "Photos"))
        assertTrue(root.single { it.name == "Banff" }.isDirectory)
        assertTrue(root.single { it.name == ".hidden" }.hidden)
        val banff = pool.list(server("ok"), Location("ok", "Photos", "Banff"))
        assertEquals(listOf("IMG_0001.jpg", "IMG_0002.jpg", "IMG_0003.jpg", "clip.mov"), banff.map { it.name }.sorted())
        assertEquals(java.io.File("../../testing/samba/fixtures/IMG_0001.jpg").length(), banff.first { it.name == "IMG_0001.jpg" }.size)
        assertEquals("Banff/clip.mov", banff.first { it.name == "clip.mov" }.path)
    }

    @Test
    fun readsFiles() = runBlocking<Unit> {
        val stream = pool.read(server("ok"), Location("ok", "Media", "Music/Album/01 Song.lrc"))
        val text = stream.use { String(it.readBytes()) }
        assertEquals(stream.size, text.length.toLong())
        assertTrue(text.startsWith("[00:01.00]first line"))
    }

    @Test
    fun survivesAnIdleConnection() = runBlocking<Unit> {
        val s = server("ok")
        pool.list(s, Location("ok", "Media"))
        Thread.sleep(6000)
        val started = System.currentTimeMillis()
        assertTrue(pool.list(s, Location("ok", "Photos", "Banff")).isNotEmpty())
        assertTrue(System.currentTimeMillis() - started < 3000)
    }

    @Test
    fun readsThumbnailsInParallelWhileBrowsing() = runBlocking<Unit> {
        val s = server("ok")
        val names = listOf("IMG_0001.jpg", "IMG_0002.jpg", "IMG_0003.jpg")
        val jobs = (names + names).map { n -> async(kotlinx.coroutines.Dispatchers.IO) { pool.thumbnail(s, Location("ok", "Photos", "Banff/$n"), 1_000_000).size } }
        assertTrue(pool.list(s, Location("ok", "Media")).isNotEmpty())
        val sizes = jobs.map { it.await() }
        assertEquals(java.io.File("../../testing/samba/fixtures/IMG_0001.jpg").length().toInt(), sizes.first())
        val e = runCatching { pool.thumbnail(s, Location("ok", "Media", "Movies/Arrival.mkv"), 10) }.exceptionOrNull()
        assertEquals("Too large for a thumbnail", e?.message)
    }

    @Test
    fun reportsSpace() = runBlocking<Unit> {
        val space = pool.space(server("ok"), "Media")
        assertTrue(space.total > 0)
        assertTrue(space.fraction in 0f..1f)
    }

    @Test
    fun guestCanOpenPublicShare() = runBlocking<Unit> {
        val guest = server("guest", user = "")
        val files = pool.list(guest, Location("guest", "Public"))
        assertEquals(listOf("readme.txt"), files.map { it.name })
    }

    @Test
    fun wrongPasswordSaysSo() = runBlocking<Unit> {
        val e = runCatching { pool.list(server("bad"), Location("bad", "Media")) }.exceptionOrNull()
        assertEquals("Wrong username or password", e?.message)
    }

    @Test
    fun missingShareSaysSo() = runBlocking<Unit> {
        val e = runCatching { pool.list(server("ok"), Location("ok", "Nope")) }.exceptionOrNull()
        assertEquals("Share not found", e?.message)
    }

    @Test
    fun fallsBackToAlternateAddressAndRemembersIt() = runBlocking<Unit> {
        val s = server("alt", host = "mountpoint-nowhere.invalid", alt = target.substringBefore(':'))
        pool.list(s, Location("alt", "Media"))
        assertEquals(target.substringBefore(':'), pool.addressInUse("alt"))
        pool.drop("alt")
        assertEquals(target.substringBefore(':'), pool.addressInUse("alt"))
        pool.list(s, Location("alt", "Media"))
    }

    @Test
    fun unreachableServerFailsCleanly() = runBlocking<Unit> {
        val s = server("ok", host = "mountpoint-nowhere.invalid")
        val e = runCatching { pool.list(s, Location("ok", "Media")) }.exceptionOrNull()
        assertTrue(e is SmbException)
    }

    @Test
    fun testDoesNotLeaveASession() = runBlocking<Unit> {
        val s = server("ok").copy(share = "Media")
        assertEquals(target.substringBefore(':'), pool.test(s, "mountpoint-test"))
        assertEquals(null, pool.addressInUse("ok"))
    }
}
