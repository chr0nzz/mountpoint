package dev.xyzlab.mountpoint.ui.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.get
import androidx.core.graphics.scale
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object ArtColors {
    fun dominant(source: Bitmap): Color? {
        val b = source.scale(24, 24)
        var r = 0.0
        var g = 0.0
        var bl = 0.0
        var total = 0.0
        val hsv = FloatArray(3)
        for (x in 0 until b.width) for (y in 0 until b.height) {
            val p = b[x, y]
            android.graphics.Color.colorToHSV(p, hsv)
            val w = (hsv[1] * hsv[1] + 0.02) * (if (hsv[2] in 0.2f..0.95f) 1.0 else 0.15)
            r += android.graphics.Color.red(p) * w
            g += android.graphics.Color.green(p) * w
            bl += android.graphics.Color.blue(p) * w
            total += w
        }
        if (total <= 0) return null
        return Color((r / total).toInt(), (g / total).toInt(), (bl / total).toInt())
    }
}

@Composable
fun rememberArtColor(model: Any?): Color? {
    val context = LocalContext.current
    var color by remember(model) { mutableStateOf<Color?>(null) }
    LaunchedEffect(model) {
        color = withContext(Dispatchers.IO) {
            runCatching {
                val bitmap = when (model) {
                    null -> null
                    is ByteArray -> BitmapFactory.decodeByteArray(model, 0, model.size)
                    else -> (SingletonImageLoader.get(context).execute(ImageRequest.Builder(context).data(model).size(64).allowHardware(false).build()) as? SuccessResult)?.image?.toBitmap()
                }
                bitmap?.let { ArtColors.dominant(it) }
            }.getOrNull()
        }
    }
    return color
}
