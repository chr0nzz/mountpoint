package dev.xyzlab.mountpoint.ui.theme

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

object AppIcon {
    fun alias(accent: Accent) = "dev.xyzlab.mountpoint.Launcher${accent.name}"

    fun current(context: Context): Accent? = Accent.entries.firstOrNull {
        context.packageManager.getComponentEnabledSetting(ComponentName(context, alias(it))).let { state ->
            state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
                (state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && it == Accent.Default)
        }
    }

    fun apply(context: Context, accent: Accent) {
        if (current(context) == accent) return
        val pm = context.packageManager
        pm.setComponentEnabledSetting(ComponentName(context, alias(accent)), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        Accent.entries.filter { it != accent }.forEach {
            pm.setComponentEnabledSetting(ComponentName(context, alias(it)), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        }
    }
}
