package dev.orbit.launcher.data

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** A decoded, display-ready app image. */
@Immutable
class AppVisual(
    val image: ImageBitmap,
    val isBanner: Boolean,
    val background: Color,
    val bytes: Int,
)

/**
 * Decodes banners/icons off the main thread at exactly the size they are drawn,
 * de-duplicates concurrent requests and keeps them in a memory-bounded LRU cache.
 * Scrolling never decodes on the UI thread.
 */
class IconCache(context: Context) {
    private val pm = context.packageManager
    private val density = context.resources.displayMetrics.density
    private val bannerW = (200 * density).toInt().coerceIn(240, 480)
    private val bannerH = bannerW * 9 / 16
    private val iconPx = (72 * density).toInt().coerceIn(72, 192)

    private val cache = object : LruCache<String, AppVisual>((Runtime.getRuntime().maxMemory() / 6).toInt()) {
        override fun sizeOf(key: String, value: AppVisual) = value.bytes
    }
    private val inflight = HashMap<String, Deferred<AppVisual?>>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val permits = Semaphore(4)

    private val _version = MutableStateFlow(0)
    /** Bumped when cached images become stale (e.g. an app was updated). */
    val version: StateFlow<Int> = _version.asStateFlow()

    fun peek(key: String): AppVisual? = cache.get(key)

    suspend fun load(app: AppEntry): AppVisual? {
        cache.get(app.key)?.let { return it }
        val deferred = synchronized(inflight) {
            inflight[app.key] ?: scope.async(start = CoroutineStart.LAZY) {
                try {
                    permits.withPermit { decode(app) }?.also { cache.put(app.key, it) }
                } finally {
                    synchronized(inflight) { inflight.remove(app.key) }
                }
            }.also { inflight[app.key] = it }
        }
        deferred.start()
        return deferred.await()
    }

    fun prefetch(apps: List<AppEntry>) {
        for (app in apps) {
            if (cache.get(app.key) == null) scope.launch { load(app) }
        }
    }

    fun invalidatePackage(pkg: String) {
        val prefix = "$pkg/"
        cache.snapshot().keys.filter { it.startsWith(prefix) }.forEach { cache.remove(it) }
        _version.value = _version.value + 1
    }

    fun trimToHalf() = cache.trimToSize(cache.maxSize() / 2)

    fun clear() = cache.evictAll()

    @Suppress("DEPRECATION")
    private fun decode(app: AppEntry): AppVisual? {
        return try {
            val info = pm.getActivityInfo(ComponentName(app.pkg, app.cls), 0)
            // ActivityInfo.loadBanner falls back to the application banner.
            val banner = info.loadBanner(pm)
            if (banner != null) {
                val bmp = banner.toBitmap(bannerW, bannerH, Bitmap.Config.ARGB_8888)
                AppVisual(bmp.asImageBitmap(), true, Color.Black, bmp.allocationByteCount)
            } else {
                val bmp = info.loadIcon(pm).toBitmap(iconPx, iconPx, Bitmap.Config.ARGB_8888)
                AppVisual(bmp.asImageBitmap(), false, tileColorFor(bmp), bmp.allocationByteCount)
            }
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            cache.evictAll()
            null
        }
    }

    /** A darkened average of the icon's opaque pixels, used behind icon-only tiles. */
    private fun tileColorFor(bmp: Bitmap): Color {
        val small = Bitmap.createScaledBitmap(bmp, 8, 8, true)
        var r = 0L
        var g = 0L
        var b = 0L
        var n = 0
        for (y in 0 until 8) for (x in 0 until 8) {
            val p = small.getPixel(x, y)
            if ((p ushr 24) > 160) {
                r += (p shr 16) and 0xFF
                g += (p shr 8) and 0xFF
                b += p and 0xFF
                n++
            }
        }
        if (small !== bmp) small.recycle()
        if (n == 0) return Color(0xFF2A2E37)
        val base = Color((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
        return lerp(base, Color.Black, 0.45f)
    }
}
