package dev.xyzlab.mountpoint.ui.theme

import androidx.compose.ui.graphics.Color

enum class Accent(val label: String, val dark: Color, val light: Color, val onDark: Color) {
    Mint("Mint", Color(0xFF5EEAD4), Color(0xFF0D9488), Color(0xFF04211C)),
    Blue("Blue", Color(0xFF4DA3FF), Color(0xFF0A6CFF), Color(0xFF001933)),
    Indigo("Indigo", Color(0xFF8B9BFF), Color(0xFF4F46E5), Color(0xFF0D1040)),
    Violet("Violet", Color(0xFFC3A3FF), Color(0xFF7C3AED), Color(0xFF240A52)),
    Coral("Coral", Color(0xFFFF8F80), Color(0xFFE5484D), Color(0xFF3D0905)),
    Amber("Amber", Color(0xFFFFC53D), Color(0xFFB45309), Color(0xFF3A2400)),
    Lime("Lime", Color(0xFFB8E65A), Color(0xFF4D7C0F), Color(0xFF1C2B00)),
    Graphite("Graphite", Color(0xFFE4E6EA), Color(0xFF1F2328), Color(0xFF111111));

    fun color(dark: Boolean) = if (dark) this.dark else light
    fun on(dark: Boolean) = if (dark) onDark else Color.White

    companion object {
        val Default = Mint
        fun of(name: String?) = entries.firstOrNull { it.name == name } ?: Default
    }
}

enum class ThemeMode(val label: String) {
    System("System default"),
    Light("Light"),
    Dark("Dark");

    companion object {
        fun of(name: String?) = entries.firstOrNull { it.name == name } ?: System
    }
}

data class Appearance(
    val mode: ThemeMode = ThemeMode.System,
    val accent: Accent = Accent.Default,
    val dynamicColor: Boolean = false,
    val fileColors: Boolean = true,
    val matchIcon: Boolean = true,
)
