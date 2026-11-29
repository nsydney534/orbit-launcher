package dev.orbit.launcher.ui

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import dev.orbit.launcher.data.AnimSpeed
import dev.orbit.launcher.data.IconCache
import dev.orbit.launcher.data.Prefs

val AccentColors = listOf(
    Color(0xFF4F8CFF), Color(0xFF2EC4B6), Color(0xFF5BD46A), Color(0xFFFFB020),
    Color(0xFFFF7A45), Color(0xFFFF4D6D), Color(0xFFFF5FC1), Color(0xFF9B6BFF), Color(0xFFE8E8E8),
)

/** Gradient wallpaper presets: (top-left, bottom-right, glow). */
val GradientPresets = listOf(
    Triple(Color(0xFF0B1026), Color(0xFF1B2A4A), Color(0xFF4F8CFF)),
    Triple(Color(0xFF041B1F), Color(0xFF0D3B3A), Color(0xFF2EC4B6)),
    Triple(Color(0xFF1A0B0B), Color(0xFF3A1414), Color(0xFFFF7A45)),
    Triple(Color(0xFF140B24), Color(0xFF2B1650), Color(0xFF9B6BFF)),
    Triple(Color(0xFF07140B), Color(0xFF14301C), Color(0xFF5BD46A)),
    Triple(Color(0xFF111317), Color(0xFF23272F), Color(0xFF8A9BB5)),
)

@Immutable
data class TvStyle(
    val accent: Color = AccentColors[0],
    val anim: AnimSpeed = AnimSpeed.Normal,
    val amoled: Boolean = false,
) {
    val panel: Color get() = if (amoled) Color.Black else Color(0xFF16181D)
    val panelHigh: Color get() = if (amoled) Color(0xFF0E0E0E) else Color(0xFF22252C)
}

val LocalTvStyle = staticCompositionLocalOf { TvStyle() }
val LocalIconCache = staticCompositionLocalOf<IconCache> { error("IconCache not provided") }

val TextDark = Color(0xFF101114)
val DangerRed = Color(0xFFFF6B6B)

fun <T> focusSpec(anim: AnimSpeed): AnimationSpec<T> = when (anim) {
    AnimSpeed.Off -> snap()
    AnimSpeed.Fast -> tween(durationMillis = 90)
    AnimSpeed.Normal -> spring(dampingRatio = 0.78f, stiffness = 700f)
}

@Composable
fun OrbitTheme(prefs: Prefs, icons: IconCache, content: @Composable () -> Unit) {
    val accent = AccentColors[prefs.accent.coerceIn(0, AccentColors.lastIndex)]
    val style = remember(accent, prefs.animations, prefs.amoled) { TvStyle(accent, prefs.animations, prefs.amoled) }
    val scheme = remember(style) {
        darkColorScheme(
            primary = accent,
            onPrimary = Color.Black,
            secondary = accent,
            background = Color.Black,
            onBackground = Color.White,
            surface = style.panel,
            onSurface = Color.White,
            surfaceVariant = style.panelHigh,
            onSurfaceVariant = Color.White.copy(alpha = 0.7f),
            outline = Color.White.copy(alpha = 0.3f),
        )
    }
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(
            LocalTvStyle provides style,
            LocalIconCache provides icons,
            LocalContentColor provides Color.White,
            content = content,
        )
    }
}
