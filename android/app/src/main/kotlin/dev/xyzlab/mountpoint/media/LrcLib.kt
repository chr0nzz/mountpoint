package dev.xyzlab.mountpoint.media

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

object LrcLib {
    const val AGENT = "Mountpoint (https://mountpoint.xyzlab.dev)"
    private const val MISS_DAYS = 7L
    private val json = Json { ignoreUnknownKeys = true }

    data class Query(val title: String, val artist: String, val album: String?, val seconds: Int)

    fun pick(results: JsonArray, seconds: Int): String? {
        val objects = results.mapNotNull { it as? JsonObject }
        fun duration(o: JsonObject) = o["duration"]?.jsonPrimitive?.doubleOrNull ?: -1.0
        fun synced(o: JsonObject) = o["syncedLyrics"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        fun plain(o: JsonObject) = o["plainLyrics"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val close = objects.filter { seconds <= 0 || kotlin.math.abs(duration(it) - seconds) <= 3 }
        return close.firstNotNullOfOrNull { synced(it) } ?: close.firstNotNullOfOrNull { plain(it)?.let(::plainToLrc) }
    }

    fun read(body: String): String? {
        val o = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        return o["syncedLyrics"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: o["plainLyrics"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let(::plainToLrc)
    }

    fun plainToLrc(text: String): String = text.lines().joinToString("\n") { "[--]$it" }

    suspend fun find(cacheDir: File, key: String, q: Query): String? = withContext(Dispatchers.IO) {
        val dir = File(cacheDir, "lyrics").apply { mkdirs() }
        val name = MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }
        val hit = File(dir, "$name.lrc")
        val miss = File(dir, "$name.none")
        if (hit.exists()) return@withContext hit.readText()
        if (miss.exists() && System.currentTimeMillis() - miss.lastModified() < MISS_DAYS * 86_400_000L) return@withContext null
        val text = runCatching { lookup(q) }.getOrElse { return@withContext null }
        if (text == null) miss.writeText("") else { hit.writeText(text); miss.delete() }
        text
    }

    private fun lookup(q: Query): String? {
        fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
        val exact = buildString {
            append("https://lrclib.net/api/get?track_name=").append(enc(q.title)).append("&artist_name=").append(enc(q.artist))
            if (!q.album.isNullOrBlank()) append("&album_name=").append(enc(q.album))
            if (q.seconds > 0) append("&duration=").append(q.seconds)
        }
        get(exact)?.let { body -> read(body)?.let { return it } }
        val search = "https://lrclib.net/api/search?track_name=${enc(q.title)}&artist_name=${enc(q.artist)}"
        val body = get(search) ?: return null
        val list = runCatching { json.parseToJsonElement(body).jsonArray }.getOrNull() ?: return null
        return pick(list, q.seconds)
    }

    private fun get(url: String): String? {
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = 8000
            c.readTimeout = 10000
            c.setRequestProperty("User-Agent", AGENT)
            c.setRequestProperty("Accept", "application/json")
            if (c.responseCode == 200) c.inputStream.use { String(it.readBytes()) } else null
        } finally {
            c.disconnect()
        }
    }
}
