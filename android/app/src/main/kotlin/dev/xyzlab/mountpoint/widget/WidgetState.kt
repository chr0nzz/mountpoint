package dev.xyzlab.mountpoint.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.core.graphics.withTranslation
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class WidgetUpNext(val title: String, val length: String = "", val id: String = "")

@Serializable
data class WidgetState(
    val hasMedia: Boolean = false,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val playing: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val updatedAt: Long = 0,
    val output: String = "Phone",
    val outputKind: String = "phone",
    val upNext: List<WidgetUpNext> = emptyList(),
    val artVersion: Long = 0,
    val song: String = "",
    val favorite: Boolean = false,
    val book: Boolean = false,
) {
    val fraction: Float get() = if (durationMs <= 0) 0f else (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)

    companion object {
        val sample = WidgetState(
            hasMedia = true, title = "Paper Moons", artist = "The Night Office", album = "Small Hours",
            playing = true, positionMs = 114_000, durationMs = 237_000, output = "Kitchen", outputKind = "speaker",
            upNext = listOf("Porch Light", "Slow Signal", "Last Train", "Northern Line", "Quiet Rooms", "Harbour Lights", "Late Bloom").mapIndexed { i, t -> WidgetUpNext(t, id = "sample$i") },
        )
    }
}

object WidgetStore {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private const val ART = "art.png"

    fun dir(context: Context) = File(context.filesDir, "widget").apply { mkdirs() }

    fun read(context: Context): WidgetState =
        runCatching { json.decodeFromString(WidgetState.serializer(), File(dir(context), "state.json").readText()) }.getOrDefault(WidgetState())

    fun write(context: Context, state: WidgetState) {
        val f = File(dir(context), "state.json")
        val tmp = File(dir(context), "state.json.tmp")
        tmp.writeText(json.encodeToString(WidgetState.serializer(), state))
        tmp.renameTo(f)
    }

    fun art(context: Context): Bitmap? = File(dir(context), ART).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.absolutePath) }

    fun saveArt(context: Context, bitmap: Bitmap?) {
        val target = File(dir(context), ART)
        if (bitmap == null) {
            target.delete()
            return
        }
        val tmp = File(dir(context), "$ART.tmp")
        tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        tmp.renameTo(target)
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

    fun sample(context: Context, size: Int = SIZE): Bitmap? = runCatching {
        val top = context.getColor(android.R.color.system_accent1_300)
        val bottom = context.getColor(android.R.color.system_accent3_700)
        val b = createBitmap(size, size)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), top, bottom, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, size.toFloat(), size.toFloat(), p)
        p.shader = null
        p.color = Color.argb(210, 255, 255, 255)
        p.style = Paint.Style.STROKE
        p.strokeWidth = size * 0.035f
        p.strokeCap = Paint.Cap.ROUND
        val s = size / 24f
        val note = Path().apply {
            moveTo(9 * s, 18 * s); lineTo(9 * s, 5 * s); lineTo(21 * s, 3 * s); lineTo(21 * s, 16 * s)
        }
        c.withTranslation(size * 0.22f, size * 0.22f) {
            scale(0.56f, 0.56f)
            drawPath(note, p)
            drawCircle(6 * s, 18 * s, 3 * s, p)
            drawCircle(18 * s, 16 * s, 3 * s, p)
        }
        b
    }.getOrNull()
}
