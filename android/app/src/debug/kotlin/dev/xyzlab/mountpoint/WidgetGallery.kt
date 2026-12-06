package dev.xyzlab.mountpoint

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.graphics.Color
import android.os.Bundle
import android.util.TypedValue
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class WidgetGallery : Activity() {
    private lateinit var host: AppWidgetHost

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        host = AppWidgetHost(this, 4242)
        host.deleteHost()
        val manager = AppWidgetManager.getInstance(this)
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 120, 24, 120) }
        val only = intent.getStringExtra("only")
        val density = resources.displayMetrics.density
        for (info in manager.getInstalledProvidersForPackage(packageName, null).sortedBy { it.provider.className }) {
            val name = info.provider.className.substringAfterLast('.').removeSuffix("Receiver")
            if (only != null && !only.split(',').contains(name)) continue
            val cellsW = info.targetCellWidth.coerceAtLeast(1)
            val cellsH = info.targetCellHeight.coerceAtLeast(1)
            val w = if (cellsW >= 4) 352 else 168
            val h = when (cellsH) { 1 -> 78; 2 -> 168; else -> 352 }
            val id = host.allocateAppWidgetId()
            val options = Bundle().apply {
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, w)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, w)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, h)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, h)
            }
            if (!manager.bindAppWidgetIdIfAllowed(id, info.provider, options)) {
                column.addView(TextView(this).apply { text = getString(android.R.string.unknownName); contentDescription = name; setTextColor(Color.RED) })
                continue
            }
            column.addView(TextView(this).apply { text = name; setTextColor(Color.GRAY); setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f); setPadding(8, 24, 0, 8) })
            val view = host.createView(this, id, info)
            view.setPadding(0, 0, 0, 0)
            column.addView(view, LinearLayout.LayoutParams((w * density).toInt(), (h * density).toInt()))
            manager.updateAppWidgetOptions(id, options)
        }
        setContentView(ScrollView(this).apply { setBackgroundColor(Color.rgb(40, 44, 52)); addView(column) })
    }

    override fun onStart() {
        super.onStart()
        host.startListening()
    }

    override fun onStop() {
        super.onStop()
        host.stopListening()
    }
}
