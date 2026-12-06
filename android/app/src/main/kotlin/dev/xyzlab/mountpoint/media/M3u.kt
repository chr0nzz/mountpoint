package dev.xyzlab.mountpoint.media

import java.net.URLDecoder
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

data class M3uEntry(val path: String, val title: String? = null, val seconds: Int = -1)

object M3u {
    val extensions = setOf("m3u", "m3u8")

    fun isPlaylist(name: String) = name.substringAfterLast('.', "").lowercase() in extensions

    fun decode(bytes: ByteArray): String {
        val body = if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) bytes.copyOfRange(3, bytes.size) else bytes
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(body))
                .toString()
        } catch (e: CharacterCodingException) {
            String(body, Charsets.ISO_8859_1)
        }
    }

    fun parse(text: String): List<M3uEntry> {
        val out = mutableListOf<M3uEntry>()
        var title: String? = null
        var seconds = -1
        for (raw in text.lineSequence()) {
            val line = raw.trim().trimStart('\uFEFF')
            when {
                line.isEmpty() -> continue
                line.startsWith("#EXTINF:", ignoreCase = true) -> {
                    val body = line.substring(8)
                    val comma = body.indexOf(',')
                    seconds = (if (comma >= 0) body.substring(0, comma) else body).trim().substringBefore(' ').toDoubleOrNull()?.toInt() ?: -1
                    title = if (comma >= 0) body.substring(comma + 1).trim().ifEmpty { null } else null
                }
                line.startsWith("#") -> continue
                else -> {
                    out += M3uEntry(line, title, seconds)
                    title = null
                    seconds = -1
                }
            }
        }
        return out
    }

    fun write(entries: List<M3uEntry>): String = buildString {
        append("#EXTM3U\n")
        for (e in entries) {
            if (e.title != null || e.seconds >= 0) append("#EXTINF:").append(e.seconds).append(',').append(e.title.orEmpty().replace('\n', ' ')).append('\n')
            append(e.path).append('\n')
        }
    }

    fun resolve(playlistPath: String, entry: String): String? {
        var p = entry.trim()
        if (p.startsWith("file://", ignoreCase = true)) p = runCatching { URLDecoder.decode(p.substring(7).replace("+", "%2B"), "UTF-8") }.getOrNull() ?: return null
        else if (p.contains("://")) return null
        p = p.replace('\\', '/')
        if (Regex("^[A-Za-z]:/").containsMatchIn(p)) return null
        val base = if (p.startsWith("/")) emptyList() else playlistPath.split('/').dropLast(1)
        return normalize(base + p.split('/'))
    }

    fun relative(playlistPath: String, target: String): String {
        val from = playlistPath.split('/').dropLast(1).filter { it.isNotEmpty() }
        val to = target.split('/').filter { it.isNotEmpty() }
        var common = 0
        while (common < from.size && common < to.size - 1 && from[common].equals(to[common], ignoreCase = true)) common++
        return (List(from.size - common) { ".." } + to.drop(common)).joinToString("/")
    }

    private fun normalize(parts: List<String>): String? {
        val out = ArrayDeque<String>()
        for (s in parts) {
            when (s) {
                "", "." -> continue
                ".." -> if (out.isEmpty()) return null else out.removeLast()
                else -> out.addLast(s)
            }
        }
        return out.joinToString("/").ifEmpty { null }
    }
}
