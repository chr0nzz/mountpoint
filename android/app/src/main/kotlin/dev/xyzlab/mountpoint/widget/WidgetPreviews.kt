package dev.xyzlab.mountpoint.widget

import android.content.Context
import android.os.Build
import androidx.glance.appwidget.GlanceAppWidgetManager
import java.io.File

object WidgetPreviews {
    private val receivers = listOf(CoverReceiver::class, CoverWideReceiver::class, LargeReceiver::class)

    private val keep = setOf("state.json", "art.png")

    suspend fun publish(context: Context) {
        val installed = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime }.getOrDefault(0)
        val dir = WidgetStore.dir(context)
        val marker = File(dir, "previews-$installed")
        if (marker.exists()) return
        dir.listFiles { f -> f.name !in keep && !f.name.startsWith("previews-") }?.forEach { it.delete() }
        if (Build.VERSION.SDK_INT < 35) return
        val manager = GlanceAppWidgetManager(context)
        val results = receivers.map { runCatching { manager.setWidgetPreviews(it) }.getOrDefault(-1) }
        if (results.all { it == GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS }) {
            dir.listFiles { f -> f.name.startsWith("previews-") }?.forEach { it.delete() }
            marker.createNewFile()
        }
    }
}
