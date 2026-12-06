package dev.xyzlab.mountpoint.ui.theme

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import dev.xyzlab.mountpoint.R

object AppIcon {
    fun hueSat(argb: Int): Pair<Float, Float> {
        val r = (argb shr 16 and 0xFF) / 255f
        val g = (argb shr 8 and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val d = max - min
        val sat = if (max == 0f) 0f else d / max
        if (d == 0f) return 0f to sat
        val h = when (max) {
            r -> 60f * (((g - b) / d) % 6f)
            g -> 60f * ((b - r) / d + 2f)
            else -> 60f * ((r - g) / d + 4f)
        }
        return (if (h < 0) h + 360f else h) to sat
    }

    fun nearest(argb: Int): Accent {
        val (hue, sat) = hueSat(argb)
        if (sat < 0.18f) return Accent.Graphite
        return Accent.entries.filter { it != Accent.Graphite }.minBy { accent ->
            val c = accent.light
            val other = hueSat((0xFF shl 24) or ((c.red * 255).toInt() shl 16) or ((c.green * 255).toInt() shl 8) or (c.blue * 255).toInt()).first
            val d = kotlin.math.abs(hue - other)
            minOf(d, 360f - d)
        }
    }

    fun wallpaperAccent(context: Context): Accent = nearest(context.getColor(android.R.color.system_accent1_500))

    fun target(context: Context, appearance: Appearance): Accent = when {
        !appearance.matchIcon -> Accent.Default
        appearance.dynamicColor -> wallpaperAccent(context)
        else -> appearance.accent
    }

    fun sync(context: Context, appearance: Appearance) = apply(context, target(context, appearance))

    fun splashTheme(accent: Accent): Int = when (accent) {
        Accent.Mint -> R.style.Theme_Mountpoint_Start_Mint
        Accent.Blue -> R.style.Theme_Mountpoint_Start_Blue
        Accent.Indigo -> R.style.Theme_Mountpoint_Start_Indigo
        Accent.Violet -> R.style.Theme_Mountpoint_Start_Violet
        Accent.Coral -> R.style.Theme_Mountpoint_Start_Coral
        Accent.Amber -> R.style.Theme_Mountpoint_Start_Amber
        Accent.Lime -> R.style.Theme_Mountpoint_Start_Lime
        Accent.Graphite -> R.style.Theme_Mountpoint_Start_Graphite
    }

    fun splash(activity: Activity, appearance: Appearance) {
        runCatching { activity.splashScreen.setSplashScreenTheme(splashTheme(target(activity, appearance))) }
    }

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
