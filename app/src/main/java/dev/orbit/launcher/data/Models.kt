package dev.orbit.launcher.data

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

/** A launchable activity. [key] is "package/activityClass". */
@Immutable
@Serializable
data class AppEntry(
    val key: String,
    val pkg: String,
    val cls: String,
    val label: String,
    val leanback: Boolean,
)

enum class LabelMode { Always, Focused, Never }
enum class SortMode { Custom, Alphabetical, MostUsed }
enum class WallpaperKind { Gradient, Black, Daily, Url, Picked }
enum class AnimSpeed { Off, Fast, Normal }

/** User preferences. Every field has a default so older/newer files always load. */
@Immutable
@Serializable
data class Prefs(
    val accent: Int = 0,
    val columns: Int = 5,
    val labels: LabelMode = LabelMode.Focused,
    val sort: SortMode = SortMode.Custom,
    val showRecents: Boolean = true,
    val showPhoneApps: Boolean = true,
    val amoled: Boolean = false,
    val animations: AnimSpeed = AnimSpeed.Normal,
    // Widgets
    val clock24h: Boolean = false,
    val showSeconds: Boolean = false,
    val weatherEnabled: Boolean = false,
    val weatherCity: String = "",
    val weatherLat: Double = 0.0,
    val weatherLon: Double = 0.0,
    val fahrenheit: Boolean = true,
    val showNetwork: Boolean = true,
    // Wallpaper
    val wallpaper: WallpaperKind = WallpaperKind.Gradient,
    val gradient: Int = 0,
    val wallpaperUrl: String = "",
    val dim: Int = 30,
    // Screensaver (minutes, 0 = off)
    val screensaverMinutes: Int = 0,
    // Parental lock
    val pinHash: String = "",
    val pinSalt: String = "",
    val lockSettings: Boolean = false,
)

@Immutable
@Serializable
data class Folder(val id: String, val name: String, val apps: List<String> = emptyList())

/** Everything about how apps are arranged on the home screen. */
@Immutable
@Serializable
data class LayoutState(
    val favorites: List<String> = emptyList(),
    /** Custom order of the main grid: app keys and "folder:<id>" entries. */
    val order: List<String> = emptyList(),
    val hidden: Set<String> = emptySet(),
    val locked: Set<String> = emptySet(),
    val folders: List<Folder> = emptyList(),
    val recents: List<String> = emptyList(),
    val launchCounts: Map<String, Int> = emptyMap(),
)

@Serializable
data class Backup(val version: Int = 1, val prefs: Prefs, val layout: LayoutState)

@Immutable
@Serializable
data class WeatherNow(val tempC: Double, val code: Int, val isDay: Boolean, val fetchedAt: Long)
