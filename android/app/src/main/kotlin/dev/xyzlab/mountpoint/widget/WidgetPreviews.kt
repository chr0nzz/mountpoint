package dev.xyzlab.mountpoint.widget

import android.content.Context
import android.os.Build
import androidx.glance.appwidget.GlanceAppWidgetManager
import java.io.File

object WidgetPreviews {
    private val receivers = listOf(
        CoverReceiver::class, CoverWideReceiver::class, TurntableReceiver::class, SleeveReceiver::class, CassetteReceiver::class,
        WheelReceiver::class, BigTypeReceiver::class, LyricsReceiver::class, PlayOnReceiver::class, LargeReceiver::class, PillReceiver::class,
    )

    suspend fun publish(context: Context) {
        if (Build.VERSION.SDK_INT < 35) return
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode }.getOrDefault(0)
        val marker = File(WidgetStore.dir(context), "previews-$version")
        if (marker.exists()) return
        val manager = GlanceAppWidgetManager(context)
        val ok = receivers.all { runCatching { manager.setWidgetPreviews(it) }.isSuccess }
        if (ok) marker.createNewFile()
    }
}
