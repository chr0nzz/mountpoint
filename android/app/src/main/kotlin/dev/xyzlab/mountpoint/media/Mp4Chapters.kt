package dev.xyzlab.mountpoint.media

import java.nio.ByteBuffer

data class Chapter(val startMs: Long, val title: String)

object Mp4Chapters {
    interface Source {
        val size: Long
        fun read(position: Long, length: Int): ByteArray
    }

    private const val MAX_MOOV = 48L * 1024 * 1024

    fun read(src: Source, preferNero: Boolean = true): List<Chapter> {
        val moov = findTop(src, "moov") ?: return emptyList()
        if (moov.second > MAX_MOOV) return emptyList()
        val bytes = ByteBuffer.wrap(src.read(moov.first, moov.second.toInt()))
        val body = boxes(bytes, 8, bytes.limit())
        val nero = body["udta"]?.firstOrNull()?.let { (s, e) -> boxes(bytes, s, e)["chpl"]?.firstOrNull() }?.let { nero(bytes, it.first, it.second) }.orEmpty()
        if (preferNero && nero.isNotEmpty()) return nero
        return textTrack(src, bytes, body["trak"].orEmpty()).ifEmpty { nero }
    }

    private fun findTop(src: Source, type: String): Pair<Long, Long>? {
        var off = 0L
        while (off + 8 <= src.size) {
            val h = ByteBuffer.wrap(src.read(off, 16.coerceAtMost((src.size - off).toInt())))
            var size = h.int.toLong() and 0xFFFFFFFFL
            val name = ByteArray(4).also { h.get(it) }.toString(Charsets.ISO_8859_1)
            if (size == 1L && h.remaining() >= 8) size = h.long
            if (size == 0L) size = src.size - off
            if (size < 8) return null
            if (name == type) return off to size
            off += size
        }
        return null
    }

    private fun boxes(b: ByteBuffer, start: Int, end: Int): Map<String, List<Pair<Int, Int>>> {
        val out = LinkedHashMap<String, MutableList<Pair<Int, Int>>>()
        var off = start
        while (off + 8 <= end) {
            var size = b.getInt(off).toLong() and 0xFFFFFFFFL
            val name = String(ByteArray(4) { b.get(off + 4 + it) }, Charsets.ISO_8859_1)
            var header = 8
            if (size == 1L) { size = b.getLong(off + 8); header = 16 }
            if (size == 0L) size = (end - off).toLong()
            if (size < header || off + size > end) break
            out.getOrPut(name) { mutableListOf() } += (off + header) to (off + size.toInt())
            off += size.toInt()
        }
        return out
    }

    private fun nero(b: ByteBuffer, start: Int, end: Int): List<Chapter> {
        if (end - start < 9) return emptyList()
        val version = b.get(start).toInt()
        var off = start + 4
        if (version >= 1) off += 4
        val count = if (version >= 1) b.get(off).toInt() and 0xFF else b.getInt(off)
        off += if (version >= 1) 1 else 4
        val out = mutableListOf<Chapter>()
        repeat(count) {
            if (off + 9 > end) return out
            val start100ns = b.getLong(off)
            val len = b.get(off + 8).toInt() and 0xFF
            if (off + 9 + len > end) return out
            val title = String(ByteArray(len) { b.get(off + 9 + it) }, Charsets.UTF_8)
            out += Chapter(start100ns / 10_000, title)
            off += 9 + len
        }
        return out.sortedBy { it.startMs }
    }

    private fun textTrack(src: Source, b: ByteBuffer, traks: List<Pair<Int, Int>>): List<Chapter> {
        val refs = traks.flatMap { (s, e) ->
            boxes(b, s, e)["tref"]?.flatMap { (ts, te) -> boxes(b, ts, te)["chap"].orEmpty() }.orEmpty()
                .flatMap { (cs, ce) -> (cs until ce step 4).map { b.getInt(it) } }
        }.toSet()
        for ((s, e) in traks) {
            val trak = boxes(b, s, e)
            val tkhd = trak["tkhd"]?.firstOrNull() ?: continue
            val version = b.get(tkhd.first).toInt()
            val id = b.getInt(tkhd.first + if (version == 1) 20 else 12)
            val mdia = trak["mdia"]?.firstOrNull()?.let { boxes(b, it.first, it.second) } ?: continue
            val handler = mdia["hdlr"]?.firstOrNull()?.let { String(ByteArray(4) { i -> b.get(it.first + 8 + i) }, Charsets.ISO_8859_1) }
            if (id !in refs && handler != "text") continue
            if (handler != "text" && handler != "sbtl") continue
            val mdhd = mdia["mdhd"]?.firstOrNull() ?: continue
            val mv = b.get(mdhd.first).toInt()
            val timescale = b.getInt(mdhd.first + if (mv == 1) 20 else 12).toLong().coerceAtLeast(1)
            val stbl = mdia["minf"]?.firstOrNull()?.let { boxes(b, it.first, it.second) }?.get("stbl")?.firstOrNull()?.let { boxes(b, it.first, it.second) } ?: continue
            val times = stts(b, stbl["stts"]?.firstOrNull() ?: continue)
            val sizes = stsz(b, stbl["stsz"]?.firstOrNull() ?: continue)
            val chunks = stbl["stco"]?.firstOrNull()?.let { stco(b, it, false) } ?: stbl["co64"]?.firstOrNull()?.let { stco(b, it, true) } ?: continue
            val perChunk = stsc(b, stbl["stsc"]?.firstOrNull() ?: continue, chunks.size)
            val offsets = mutableListOf<Long>()
            var sample = 0
            for ((ci, chunk) in chunks.withIndex()) {
                var pos = chunk
                repeat(perChunk.getOrElse(ci) { 1 }) {
                    if (sample < sizes.size) { offsets += pos; pos += sizes[sample]; sample++ }
                }
            }
            val out = mutableListOf<Chapter>()
            var t = 0L
            for (i in offsets.indices) {
                val size = sizes[i].toInt()
                val title = if (size >= 2) {
                    val raw = src.read(offsets[i], size)
                    val len = ((raw[0].toInt() and 0xFF) shl 8) or (raw[1].toInt() and 0xFF)
                    String(raw, 2, len.coerceAtMost(size - 2), Charsets.UTF_8)
                } else ""
                out += Chapter(t * 1000 / timescale, title)
                t += times.getOrElse(i) { 0L }
            }
            if (out.isNotEmpty()) return out
        }
        return emptyList()
    }

    private fun stts(b: ByteBuffer, box: Pair<Int, Int>): List<Long> {
        val n = b.getInt(box.first + 4)
        val out = mutableListOf<Long>()
        for (i in 0 until n) {
            val count = b.getInt(box.first + 8 + i * 8)
            val delta = b.getInt(box.first + 12 + i * 8).toLong() and 0xFFFFFFFFL
            repeat(count.coerceAtMost(10_000)) { out += delta }
        }
        return out
    }

    private fun stsz(b: ByteBuffer, box: Pair<Int, Int>): List<Long> {
        val fixed = b.getInt(box.first + 4).toLong() and 0xFFFFFFFFL
        val n = b.getInt(box.first + 8)
        return if (fixed != 0L) List(n) { fixed } else List(n) { b.getInt(box.first + 12 + it * 4).toLong() and 0xFFFFFFFFL }
    }

    private fun stco(b: ByteBuffer, box: Pair<Int, Int>, wide: Boolean): List<Long> {
        val n = b.getInt(box.first + 4)
        return List(n) { if (wide) b.getLong(box.first + 8 + it * 8) else b.getInt(box.first + 8 + it * 4).toLong() and 0xFFFFFFFFL }
    }

    private fun stsc(b: ByteBuffer, box: Pair<Int, Int>, chunks: Int): List<Int> {
        val n = b.getInt(box.first + 4)
        val entries = List(n) { Triple(b.getInt(box.first + 8 + it * 12), b.getInt(box.first + 12 + it * 12), 0) }
        return List(chunks) { c ->
            entries.lastOrNull { it.first <= c + 1 }?.second ?: 1
        }
    }

    fun current(chapters: List<Chapter>, positionMs: Long): Int = chapters.indexOfLast { it.startMs <= positionMs }
}
