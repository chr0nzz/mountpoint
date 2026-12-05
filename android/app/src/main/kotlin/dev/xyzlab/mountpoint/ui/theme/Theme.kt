package dev.xyzlab.mountpoint.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext

@Immutable
data class FileColors(
    val image: Color,
    val video: Color,
    val audio: Color,
    val document: Color,
    val archive: Color,
    val ok: Color,
    val danger: Color,
    val enabled: Boolean,
)

val LocalFileColors = staticCompositionLocalOf {
    FileColors(Color.Magenta, Color.Magenta, Color.Magenta, Color.Magenta, Color.Magenta, Color.Green, Color.Red, true)
}

fun fileColors(dark: Boolean, enabled: Boolean) = if (dark) {
    FileColors(Color(0xFFF472B6), Color(0xFFA78BFA), Color(0xFFFBBF24), Color(0xFF60A5FA), Color(0xFF94A3B8), Color(0xFF4ADE80), Color(0xFFF87171), enabled)
} else {
    FileColors(Color(0xFFDB2777), Color(0xFF7C3AED), Color(0xFFD97706), Color(0xFF2563EB), Color(0xFF64748B), Color(0xFF16A34A), Color(0xFFDC2626), enabled)
}

fun accentScheme(accent: Accent, dark: Boolean): ColorScheme {
    val a = accent.color(dark)
    return if (dark) {
        val base = Color(0xFF0A0B0D)
        val s1 = Color(0xFF16181C)
        val s2 = Color(0xFF202328)
        val s3 = Color(0xFF2C3036)
        darkColorScheme(
            primary = a,
            onPrimary = accent.on(true),
            primaryContainer = lerp(s1, a, 0.30f),
            onPrimaryContainer = lerp(a, Color.White, 0.45f),
            secondary = a,
            onSecondary = accent.on(true),
            secondaryContainer = lerp(s1, a, 0.30f),
            onSecondaryContainer = lerp(a, Color.White, 0.45f),
            tertiary = a,
            background = lerp(base, a, 0.05f),
            onBackground = Color(0xFFF3F4F6),
            surface = lerp(base, a, 0.05f),
            onSurface = Color(0xFFF3F4F6),
            surfaceVariant = lerp(s2, a, 0.12f),
            onSurfaceVariant = Color(0xFF8D95A0),
            surfaceContainerLowest = lerp(base, a, 0.04f),
            surfaceContainerLow = lerp(s1, a, 0.06f),
            surfaceContainer = lerp(s1, a, 0.08f),
            surfaceContainerHigh = lerp(s2, a, 0.12f),
            surfaceContainerHighest = lerp(s3, a, 0.14f),
            outline = Color(0xFF5B626C),
            outlineVariant = Color(0xFF2C3036),
            error = Color(0xFFF87171),
        )
    } else {
        val base = Color(0xFFFBFBFD)
        val s2 = Color(0xFFE8EAEE)
        val s3 = Color(0xFFD9DCE2)
        lightColorScheme(
            primary = a,
            onPrimary = Color.White,
            primaryContainer = lerp(Color.White, a, 0.22f),
            onPrimaryContainer = lerp(a, Color.Black, 0.30f),
            secondary = a,
            onSecondary = Color.White,
            secondaryContainer = lerp(Color.White, a, 0.22f),
            onSecondaryContainer = lerp(a, Color.Black, 0.30f),
            tertiary = a,
            background = lerp(base, a, 0.05f),
            onBackground = Color(0xFF111317),
            surface = lerp(base, a, 0.05f),
            onSurface = Color(0xFF111317),
            surfaceVariant = lerp(s2, a, 0.10f),
            onSurfaceVariant = Color(0xFF6B7280),
            surfaceContainerLowest = Color.White,
            surfaceContainerLow = lerp(Color.White, a, 0.05f),
            surfaceContainer = lerp(Color.White, a, 0.07f),
            surfaceContainerHigh = lerp(s2, a, 0.10f),
            surfaceContainerHighest = lerp(s3, a, 0.12f),
            outline = Color(0xFF9CA3AF),
            outlineVariant = Color(0xFFE5E7EB),
            error = Color(0xFFDC2626),
        )
    }
}

fun isDark(mode: ThemeMode, system: Boolean) = when (mode) {
    ThemeMode.System -> system
    ThemeMode.Light -> false
    ThemeMode.Dark -> true
}

@Composable
fun MountpointTheme(appearance: Appearance, forceDark: Boolean = false, content: @Composable () -> Unit) {
    val dark = forceDark || isDark(appearance.mode, isSystemInDarkTheme())
    val context = LocalContext.current
    val scheme = if (appearance.dynamicColor) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        accentScheme(appearance.accent, dark)
    }
    CompositionLocalProvider(LocalFileColors provides fileColors(dark, appearance.fileColors)) {
        MaterialExpressiveTheme(colorScheme = scheme, motionScheme = MotionScheme.expressive(), content = content)
    }
}
