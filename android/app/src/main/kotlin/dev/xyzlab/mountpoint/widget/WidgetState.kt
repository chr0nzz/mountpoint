package dev.xyzlab.mountpoint.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.core.graphics.withClip
import androidx.core.graphics.withRotation
import androidx.core.graphics.withTranslation
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Serializable
data class WidgetOutput(val id: String, val name: String, val detail: String, val kind: String, val active: Boolean = false)

@Serializable
data class WidgetUpNext(val title: String, val length: String = "")

@Serializable
data class WidgetState(
    val hasMedia: Boolean = false,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val format: String = "",
    val playing: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val updatedAt: Long = 0,
    val output: String = "Phone",
    val outputKind: String = "phone",
    val outputs: List<WidgetOutput> = emptyList(),
    val upNext: List<WidgetUpNext> = emptyList(),
    val lyricBefore: String = "",
    val lyric: String = "",
    val lyricAfter: String = "",
    val accent: String = "Mint",
    val artVersion: Long = 0,
) {
    val fraction: Float get() = if (durationMs <= 0) 0f else (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)

    companion object {
        val sample = WidgetState(
            hasMedia = true, title = "Holocene", artist = "Bon Iver", album = "Bon Iver, Bon Iver", format = "FLAC",
            playing = true, positionMs = 114_000, durationMs = 337_000, output = "Kitchen", outputKind = "speaker",
            outputs = listOf(
                WidgetOutput("phone", "This phone", "", "phone"),
                WidgetOutput("upnp:k", "Kitchen", "Sonos", "speaker", true),
                WidgetOutput("cast:t", "Office TV", "Chromecast", "tv"),
            ),
            upNext = listOf(WidgetUpNext("Perth", "4:22"), WidgetUpNext("Minnesota, WI", "3:52"), WidgetUpNext("Towers", "3:08")),
            lyricBefore = "the porch light hums a song", lyric = "we walked home under paper moons", lyricAfter = "and nobody knew the words",
        )
    }
}

object WidgetStore {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun dir(context: Context) = File(context.filesDir, "widget").apply { mkdirs() }

    fun read(context: Context): WidgetState =
        runCatching { json.decodeFromString(WidgetState.serializer(), File(dir(context), "state.json").readText()) }.getOrDefault(WidgetState())

    fun write(context: Context, state: WidgetState) {
        val f = File(dir(context), "state.json")
        val tmp = File(dir(context), "state.json.tmp")
        tmp.writeText(json.encodeToString(WidgetState.serializer(), state))
        tmp.renameTo(f)
    }

    fun art(context: Context, name: String): Bitmap? = File(dir(context), "$name.png").takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.absolutePath) }

    fun saveArt(context: Context, name: String, bitmap: Bitmap) {
        val tmp = File(dir(context), "$name.png.tmp")
        tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        tmp.renameTo(File(dir(context), "$name.png"))
    }

    fun clearArt(context: Context) {
        dir(context).listFiles { f -> f.name.endsWith(".png") }?.forEach { it.delete() }
    }
}

object WidgetArt {
    const val SIZE = 360

    fun square(src: Bitmap, size: Int = SIZE): Bitmap {
        val side = minOf(src.width, src.height)
        val x = (src.width - side) / 2
        val y = (src.height - side) / 2
        return Bitmap.createBitmap(src, x, y, side, side).scale(size, size)
    }

    fun placeholder(accent: Int, size: Int = SIZE): Bitmap {
        val b = createBitmap(size, size)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), accent, darken(accent, 0.45f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, size.toFloat(), size.toFloat(), p)
        p.shader = null
        p.color = Color.argb(200, 255, 255, 255)
        p.style = Paint.Style.STROKE
        p.strokeWidth = size * 0.035f
        p.strokeCap = Paint.Cap.ROUND
        val s = size / 24f
        val note = Path().apply {
            moveTo(9 * s, 18 * s); lineTo(9 * s, 5 * s); lineTo(21 * s, 3 * s); lineTo(21 * s, 16 * s)
        }
        c.withTranslation(size * 0.12f, size * 0.12f) {
            scale(0.76f, 0.76f)
            drawPath(note, p)
            drawCircle(6 * s, 18 * s, 3 * s, p)
            drawCircle(18 * s, 16 * s, 3 * s, p)
        }
        return b
    }

    fun darken(color: Int, f: Float) = Color.rgb((Color.red(color) * f).toInt(), (Color.green(color) * f).toInt(), (Color.blue(color) * f).toInt())

    fun cookiePath(size: Float, n: Int = 9, amp: Float = 0.07f): Path {
        val path = Path()
        for (i in 0..240) {
            val t = i / 240.0 * 2 * PI
            val r = 0.5 * (1 - amp + amp * cos(n * t))
            val x = (size / 2 + size * r * cos(t)).toFloat()
            val y = (size / 2 + size * r * sin(t)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        return path
    }

    fun masked(art: Bitmap, path: Path, size: Int = SIZE): Bitmap {
        val out = createBitmap(size, size)
        val c = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        c.drawPath(path, p)
        p.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        c.drawBitmap(art.scale(size, size), 0f, 0f, p)
        return out
    }

    fun cookie(art: Bitmap) = masked(art, cookiePath(SIZE.toFloat()))

    fun circle(art: Bitmap, size: Int = 200) = masked(art, Path().apply { addCircle(size / 2f, size / 2f, size / 2f, Path.Direction.CW) }, size)

    fun vinyl(art: Bitmap, size: Int): Bitmap {
        val b = createBitmap(size, size)
        val c = Canvas(b)
        val r = size / 2f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Color.rgb(18, 18, 18)
        c.drawCircle(r, r, r, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = size / 300f
        var g = r * 0.98f
        var dark = true
        while (g > r * 0.36f) {
            p.color = if (dark) Color.rgb(29, 29, 29) else Color.rgb(20, 20, 20)
            c.drawCircle(r, r, g, p)
            g -= size / 110f
            dark = !dark
        }
        p.style = Paint.Style.FILL
        p.shader = SweepGradient(r, r, intArrayOf(0x00FFFFFF, 0x22FFFFFF, 0x00FFFFFF, 0x00FFFFFF, 0x18FFFFFF, 0x00FFFFFF), floatArrayOf(0f, 0.13f, 0.2f, 0.58f, 0.63f, 0.7f))
        c.drawCircle(r, r, r, p)
        p.shader = null
        p.color = Color.rgb(5, 5, 5)
        c.drawCircle(r, r, r * 0.34f, p)
        val label = circle(art, (size * 0.34f * 2 * 0.97f).toInt())
        c.drawBitmap(label, r - label.width / 2f, r - label.height / 2f, null)
        p.color = Color.rgb(11, 11, 11)
        c.drawCircle(r, r, size * 0.02f, p)
        return b
    }

    fun turntable(art: Bitmap, playing: Boolean, size: Int = SIZE): Bitmap {
        val b = createBitmap(size, size)
        val c = Canvas(b)
        val disc = vinyl(art, (size * 0.8f).toInt())
        c.drawBitmap(disc, size * 0.02f, size * 0.06f, null)
        val pivotX = size * 0.9f
        val pivotY = size * 0.1f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        c.withRotation(if (playing) 26f else 6f, pivotX, pivotY) {
            p.shader = LinearGradient(pivotX, pivotY, pivotX, pivotY + size * 0.5f, Color.rgb(228, 228, 231), Color.rgb(161, 161, 170), Shader.TileMode.CLAMP)
            drawRoundRect(RectF(pivotX - size * 0.012f, pivotY, pivotX + size * 0.012f, pivotY + size * 0.5f), 6f, 6f, p)
            p.shader = null
            p.color = Color.rgb(212, 212, 216)
            drawRoundRect(RectF(pivotX - size * 0.035f, pivotY + size * 0.48f, pivotX + size * 0.035f, pivotY + size * 0.57f), 6f, 6f, p)
        }
        p.color = Color.rgb(212, 212, 216)
        c.drawCircle(pivotX, pivotY, size * 0.042f, p)
        p.color = Color.rgb(161, 161, 170)
        p.style = Paint.Style.STROKE
        p.strokeWidth = size * 0.018f
        c.drawCircle(pivotX, pivotY, size * 0.03f, p)
        return b
    }

    fun sleeve(art: Bitmap, playing: Boolean, height: Int = SIZE): Bitmap {
        val width = (height * 1.55f).toInt()
        val b = createBitmap(width, height)
        val c = Canvas(b)
        val disc = vinyl(art, (height * 0.96f).toInt())
        c.drawBitmap(disc, if (playing) height * 0.55f else height * 0.22f, height * 0.02f, null)
        val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(110, 0, 0, 0) }
        c.drawRoundRect(RectF(height * 0.03f, height * 0.02f, height * 1.02f, height * 0.99f), 14f, 14f, shadow)
        val cover = art.scale(height - height / 25, height - height / 25)
        val rounded = masked(cover, Path().apply { addRoundRect(RectF(0f, 0f, cover.width.toFloat(), cover.height.toFloat()), 12f, 12f, Path.Direction.CW) }, cover.width)
        c.drawBitmap(rounded, 0f, height / 50f, null)
        return b
    }

    fun cassette(title: String, artist: String, format: String, accent: Int, playing: Boolean, width: Int = 640): Bitmap {
        val height = (width * 0.31f).toInt()
        val b = createBitmap(width, height)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val rect = RectF(0f, 0f, width.toFloat(), height.toFloat())
        p.color = Color.rgb(247, 243, 234)
        c.drawRoundRect(rect, width * 0.03f, width * 0.03f, p)
        c.withClip(0f, 0f, width.toFloat(), height * 0.11f) {
            p.color = accent
            drawRoundRect(rect, width * 0.03f, width * 0.03f, p)
        }
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD)
            textSize = height * 0.12f
            color = Color.rgb(42, 42, 42)
            letterSpacing = 0.06f
        }
        val top = height * 0.3f
        p.color = Color.rgb(42, 42, 42)
        c.drawCircle(width * 0.05f, top - text.textSize * 0.35f, height * 0.08f, p)
        val side = Paint(text).apply { color = Color.rgb(247, 243, 234); textSize = height * 0.1f; textAlign = Paint.Align.CENTER }
        c.drawText("A", width * 0.05f, top - text.textSize * 0.35f + side.textSize * 0.36f, side)
        val label = listOf(title, artist).filter { it.isNotBlank() }.joinToString(" / ").uppercase()
        val fmt = Paint(text).apply { alpha = 150; textAlign = Paint.Align.RIGHT }
        val room = width * 0.86f - fmt.measureText(format) - width * 0.1f
        var shown = label
        while (shown.length > 1 && text.measureText(shown) > room) shown = shown.dropLast(2) + "…"
        c.drawText(shown, width * 0.1f, top, text)
        c.drawText(format.uppercase(), width * 0.96f, top, fmt)
        val win = RectF(width * 0.22f, height * 0.48f, width * 0.78f, height * 0.9f)
        p.color = Color.rgb(24, 24, 27)
        c.drawRoundRect(win, win.height() / 2, win.height() / 2, p)
        val left = win.left + win.height() / 2 + width * 0.02f
        val right = win.right - win.height() / 2 - width * 0.02f
        val cy = win.centerY()
        val reel = win.height() * 0.27f
        p.color = Color.rgb(59, 36, 22)
        c.drawCircle(left, cy, reel + (if (playing) win.height() * 0.08f else win.height() * 0.16f), p)
        c.drawCircle(right, cy, reel + (if (playing) win.height() * 0.13f else win.height() * 0.05f), p)
        c.drawRect(left, cy + win.height() * 0.28f, right, cy + win.height() * 0.36f, p)
        for (x in listOf(left, right)) {
            p.shader = SweepGradient(x, cy, intArrayOf(Color.rgb(244, 244, 245), Color.rgb(161, 161, 170), Color.rgb(244, 244, 245), Color.rgb(161, 161, 170), Color.rgb(244, 244, 245), Color.rgb(161, 161, 170), Color.rgb(244, 244, 245)), null)
            c.drawCircle(x, cy, reel, p)
            p.shader = null
            p.color = Color.rgb(24, 24, 27)
            c.drawCircle(x, cy, reel * 0.36f, p)
        }
        return b
    }

    fun wave(fraction: Float, accent: Int, track: Int, width: Int = 600, height: Int = 48): Bitmap {
        val b = createBitmap(width, height)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = height * 0.22f; strokeCap = Paint.Cap.ROUND }
        val mid = height / 2f
        val on = (width - height) * fraction + height / 2f
        val wave = Path()
        val period = height * 1.1f
        var x = height / 2f
        wave.moveTo(x, mid)
        while (x < on && on - height / 2f > period / 2) {
            val nx = minOf(x + period / 8, on)
            wave.lineTo(nx, mid + (height * 0.22f) * sin((nx / period) * 2 * PI).toFloat())
            x = nx
        }
        p.color = accent
        c.drawPath(wave, p)
        p.color = track
        if (on + height * 0.5f < width - height / 2f) c.drawLine(on + height * 0.5f, mid, width - height / 2f, mid, p)
        p.style = Paint.Style.FILL
        p.color = accent
        c.drawRoundRect(RectF(on - height * 0.09f, height * 0.05f, on + height * 0.09f, height * 0.95f), height * 0.09f, height * 0.09f, p)
        return b
    }

    fun lyricsBackground(width: Int = 640, height: Int = 300): Bitmap {
        val b = createBitmap(width, height)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Color.rgb(59, 7, 100)
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p)
        p.shader = RadialGradient(0f, 0f, width * 0.75f, Color.rgb(249, 115, 22), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p)
        p.shader = RadialGradient(width.toFloat(), height.toFloat(), width * 0.75f, Color.rgb(190, 18, 60), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p)
        return b
    }
}
