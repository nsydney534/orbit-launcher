package dev.orbit.launcher.data

import android.util.AtomicFile
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer
import java.io.File

/**
 * Tiny JSON file store. Files are a few KB, so reads are fast enough to do
 * synchronously at startup (which avoids any "empty home screen" flash).
 * Writes are atomic, so a power cut can never leave a half-written layout.
 */
class Store(val dir: File) {
    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
        isLenient = true
    }

    inline fun <reified T> read(name: String, default: T): T = try {
        val bytes = AtomicFile(File(dir, name)).readFully()
        json.decodeFromString(serializer<T>(), String(bytes, Charsets.UTF_8))
    } catch (e: Exception) {
        default
    }

    @Synchronized
    fun <T> write(name: String, serializer: KSerializer<T>, value: T) {
        val file = AtomicFile(File(dir, name))
        val out = try {
            file.startWrite()
        } catch (e: Exception) {
            return
        }
        try {
            out.write(json.encodeToString(serializer, value).toByteArray(Charsets.UTF_8))
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
        }
    }
}
