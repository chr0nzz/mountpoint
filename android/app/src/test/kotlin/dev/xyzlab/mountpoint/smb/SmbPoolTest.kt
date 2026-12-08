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
        assertTrue(text.startsWith("[00:00.50]first line"))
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
    fun uploadsDownloadsAndCleansUp() = runBlocking<Unit> {
        val s = server("ok")
        val dir = Location("ok", "Media", "mp-test-${System.nanoTime()}")
        pool.mkdirs(s, dir.copy(path = dir.path + "/a/b"))
        assertTrue(pool.exists(s, dir.copy(path = dir.path + "/a/b")))
        val data = ByteArray(3 * SmbPool.CHUNK + 123) { (it % 251).toByte() }
        val target = dir.copy(path = dir.path + "/a/b/blob.bin")
        var seen = 0L
        assertEquals(data.size.toLong(), pool.upload(s, target, data.inputStream()) { seen = it })
        assertEquals(data.size.toLong(), seen)
        val out = java.io.ByteArrayOutputStream()
        assertEquals(data.size.toLong(), pool.download(s, target, out))
        assertTrue(data.contentEquals(out.toByteArray()))
        assertEquals(data.size.toLong(), pool.stat(s, target)?.size)
        val e = runCatching { pool.upload(s, target, "x".byteInputStream()) }.exceptionOrNull()
        assertEquals("Already exists", e?.message)
        val walked = pool.walk(s, dir)
        assertEquals(listOf("a/b/blob.bin"), walked.map { it.first })
        pool.delete(s, dir)
        assertFalse(pool.exists(s, dir))
    }

    @Test
    fun failedUploadLeavesNothingBehind() = runBlocking<Unit> {
        val s = server("ok")
        val target = Location("ok", "Media", "mp-broken-${System.nanoTime()}.bin")
        val broken = object : java.io.InputStream() {
            var n = 0
            override fun read() = if (n++ < 5000) 1 else throw java.io.IOException("gone")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (n > 0) throw java.io.IOException("gone")
                n++
                return len
            }
        }
        assertTrue(runCatching { pool.upload(s, target, broken) }.isFailure)
        assertFalse(pool.exists(s, target))
    }

    @Test
    fun walksSkippingHiddenFiles() = runBlocking<Unit> {
        val s = server("ok")
        val all = pool.walk(s, Location("ok", "Photos")).map { it.first }.sorted()
        assertEquals(listOf("Banff/IMG_0001.jpg", "Banff/IMG_0002.jpg", "Banff/IMG_0003.jpg", "Banff/clip.mov"), all)
        assertTrue(pool.walk(s, Location("ok", "Photos"), includeHidden = true).any { it.first == ".hidden" })
    }

    @Test
    fun uniqueNamesAvoidCollisions() {
        val taken = setOf("a.jpg", "a (1).jpg", "notes")
        assertEquals("b.jpg", SmbPool.uniqueName("b.jpg") { it in taken })
        assertEquals("a (2).jpg", SmbPool.uniqueName("a.jpg") { it in taken })
        assertEquals("notes (1)", SmbPool.uniqueName("notes") { it in taken })
        assertEquals(".env (1)", SmbPool.uniqueName(".env") { it == ".env" })
    }

    @Test
    fun statsSidecarFiles() = runBlocking<Unit> {
        val s = server("ok")
        val lrc = pool.stat(s, Location("ok", "Media", "Music/Album/01 Song.lrc"))
        assertEquals(64L, lrc?.size)
        assertFalse(lrc!!.isDirectory)
        assertEquals(null, pool.stat(s, Location("ok", "Media", "Music/Album/02 Song.lrc")))
        assertTrue(pool.stat(s, Location("ok", "Media", "Music"))!!.isDirectory)
    }

    @Test
    fun keepsSharesApartOnOneConnection() = runBlocking<Unit> {
        val s = server("ok")
        assertEquals(listOf("Books", "Movies", "Music"), pool.list(s, Location("ok", "Media")).map { it.name }.sorted())
        assertEquals(listOf(".hidden", "Banff"), pool.list(s, Location("ok", "Photos")).map { it.name }.sorted())
        assertEquals(listOf("Books", "Movies", "Music"), pool.list(s, Location("ok", "Media")).map { it.name }.sorted())
        pool.read(s, Location("ok", "Media", "Movies/Clip.en.srt")).use { it.readBytes() }
        assertEquals(listOf(".hidden", "Banff"), pool.list(s, Location("ok", "Photos")).map { it.name }.sorted())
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

    @Test
    fun createsRenamesAndDeletesFolders() = runBlocking<Unit> {
        val s = server("ok")
        val root = Location("ok", "Media", "mp-edit-${System.nanoTime()}")
        pool.mkdirs(s, root)
        val made = pool.createFolder(s, root, " Holiday 2026 ")
        assertEquals(root.path + "/Holiday 2026", made.path)
        assertTrue(pool.exists(s, made))
        assertEquals("Something called Holiday 2026 is already here", runCatching { pool.createFolder(s, root, "Holiday 2026") }.exceptionOrNull()?.message)
        assertEquals("Names can't contain \\ / : * ? \" < > |", runCatching { pool.createFolder(s, root, "a/b") }.exceptionOrNull()?.message)
        val file = root.copy(path = made.path + "/note.txt")
        pool.upload(s, file, "hello".byteInputStream())
        val renamed = pool.rename(s, file, "notes.txt")
        assertTrue(pool.exists(s, renamed))
        assertFalse(pool.exists(s, file))
        val cased = pool.rename(s, made, "holiday 2026")
        assertEquals(listOf("holiday 2026"), pool.list(s, root).map { it.name })
        pool.upload(s, root.copy(path = root.path + "/other.txt"), "x".byteInputStream())
        assertEquals("Something called other.txt is already here", runCatching { pool.rename(s, cased, "other.txt") }.exceptionOrNull()?.message)
        pool.delete(s, cased)
        assertFalse(pool.exists(s, cased))
        pool.delete(s, root)
        assertFalse(pool.exists(s, root))
    }
}
