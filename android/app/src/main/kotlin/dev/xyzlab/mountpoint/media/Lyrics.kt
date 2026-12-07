package dev.xyzlab.mountpoint.media

data class LyricLine(val timeMs: Long, val text: String)

object Lyrics {
    private val tag = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    private val offset = Regex("""\[offset:\s*([+-]?\d+)]""", RegexOption.IGNORE_CASE)

    fun parse(text: String): List<LyricLine> {
        val shift = offset.find(text)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val out = mutableListOf<LyricLine>()
        text.lineSequence().forEach { raw ->
            val tags = tag.findAll(raw).toList()
            if (tags.isEmpty()) return@forEach
            val words = raw.substring(tags.last().range.last + 1).trim()
            tags.forEach { m ->
                val min = m.groupValues[1].toLong()
                val sec = m.groupValues[2].toLong()
                val frac = m.groupValues[3]
                val ms = when (frac.length) {
                    0 -> 0L
                    1 -> frac.toLong() * 100
                    2 -> frac.toLong() * 10
                    else -> frac.take(3).toLong()
                }
                out += LyricLine((min * 60 + sec) * 1000 + ms + shift, words)
            }
        }
        val timed = out.filter { it.timeMs >= 0 }.sortedBy { it.timeMs }
        if (timed.isNotEmpty()) return timed
        return text.lines().map { it.removePrefix("[--]").trim() }
            .filterNot { Regex("""^\[[a-zA-Z]+:.*]$""").matches(it) }
            .dropWhile { it.isEmpty() }.dropLastWhile { it.isEmpty() }
            .map { LyricLine(-1, it) }
    }

    fun synced(lines: List<LyricLine>) = lines.any { it.timeMs >= 0 }

    fun current(lines: List<LyricLine>, positionMs: Long): Int {
        var lo = 0
        var hi = lines.size - 1
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) / 2
            if (lines[mid].timeMs <= positionMs) { found = mid; lo = mid + 1 } else hi = mid - 1
        }
        return found
    }

    fun sidecarName(audioName: String) = audioName.substringBeforeLast('.', audioName) + ".lrc"
}
