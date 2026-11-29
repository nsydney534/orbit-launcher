package dev.orbit.launcher.data

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

/** Downloads, caches and decodes photo wallpapers at screen resolution. */
class Wallpapers(private val ctx: Context) {
    private val dir = File(ctx.filesDir, "wallpapers").apply { mkdirs() }
    private val _image = MutableStateFlow<ImageBitmap?>(null)
    val image: StateFlow<ImageBitmap?> = _image.asStateFlow()
    private var appliedKey: String? = null
    private val mutex = Mutex()

    /** Returns false if a photo wallpaper was requested but couldn't be loaded. */
    suspend fun apply(kind: WallpaperKind, url: String): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            val file = when (kind) {
                WallpaperKind.Daily -> ensureDaily()
                WallpaperKind.Url -> ensureUrl(url)
                WallpaperKind.Picked -> File(dir, PICKED).takeIf { it.exists() }
                WallpaperKind.Gradient, WallpaperKind.Black -> null
            }
            if (file == null) {
                appliedKey = null
                _image.value = null
                return@withLock kind == WallpaperKind.Gradient || kind == WallpaperKind.Black
            }
            val key = "${file.path}:${file.lastModified()}:${file.length()}"
            if (key == appliedKey && _image.value != null) return@withLock true
            val bmp = decode(file) ?: return@withLock false
            appliedKey = key
            _image.value = bmp
            true
        }
    }

    suspend fun importPicked(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        val tmp = File(dir, "$PICKED.tmp")
        try {
            val input = ctx.contentResolver.openInputStream(uri) ?: return@withContext false
            input.use { i -> tmp.outputStream().use { i.copyTo(it) } }
            commit(tmp, File(dir, PICKED))
        } catch (e: Exception) {
            tmp.delete()
            false
        }
    }

    private fun ensureDaily(): File? {
        val file = File(dir, DAILY)
        val stamp = File(dir, "$DAILY.stamp")
        val today = LocalDate.now().toString()
        if (file.exists() && stamp.exists() && stamp.readText() == today) return file
        return try {
            val tmp = File(dir, "$DAILY.tmp")
            Http.download("https://picsum.photos/seed/orbit-$today/1920/1080", tmp)
            if (commit(tmp, file)) {
                stamp.writeText(today)
                file
            } else {
                file.takeIf { it.exists() }
            }
        } catch (e: Exception) {
            file.takeIf { it.exists() } // offline: keep yesterday's photo
        }
    }

    private fun ensureUrl(url: String): File? {
        if (url.isBlank()) return null
        val file = File(dir, URL_FILE)
        val src = File(dir, "$URL_FILE.src")
        if (file.exists() && src.exists() && src.readText() == url) return file
        return try {
            val tmp = File(dir, "$URL_FILE.tmp")
            Http.download(url, tmp)
            if (commit(tmp, file)) {
                src.writeText(url)
                file
            } else {
                null
            }
        } catch (e: Exception) {
            null
        }
    }

    /** Moves [tmp] over [dest] only if it is a decodable image. */
    private fun commit(tmp: File, dest: File): Boolean {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(tmp.path, o)
        if (o.outWidth <= 0 || o.outHeight <= 0) {
            tmp.delete()
            return false
        }
        if (!tmp.renameTo(dest)) {
            dest.delete()
            if (!tmp.renameTo(dest)) return false
        }
        return true
    }

    private fun decode(file: File): ImageBitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            if (bounds.outWidth <= 0) return null
            val dm = ctx.resources.displayMetrics
            val target = maxOf(dm.widthPixels, dm.heightPixels).coerceIn(960, 1920)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= target) sample *= 2
            BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
                ?.asImageBitmap()
        } catch (e: Throwable) {
            null
        }
    }

    private companion object {
        const val DAILY = "daily.img"
        const val URL_FILE = "url.img"
        const val PICKED = "picked.img"
    }
}
