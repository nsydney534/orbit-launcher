package dev.orbit.launcher.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object Http {
    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 15_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "OrbitLauncher/1.0 (Android TV)")
        }

    fun getText(url: String): String {
        val c = open(url)
        try {
            if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    fun download(url: String, dest: File) {
        val c = open(url)
        try {
            if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
            c.inputStream.use { input -> dest.outputStream().use { input.copyTo(it) } }
        } finally {
            c.disconnect()
        }
    }
}

data class GeoResult(val name: String, val lat: Double, val lon: Double)

/** Open-Meteo: free, no API key. */
object WeatherApi {
    suspend fun geocode(query: String): GeoResult? = withContext(Dispatchers.IO) {
        runCatching {
            val url = "https://geocoding-api.open-meteo.com/v1/search?count=1&language=en&format=json&name=" +
                URLEncoder.encode(query.trim(), "UTF-8")
            val root = Json.parseToJsonElement(Http.getText(url)).jsonObject
            val r = root["results"]?.jsonArray?.firstOrNull()?.jsonObject ?: return@runCatching null
            val name = listOfNotNull(
                r["name"]?.jsonPrimitive?.contentOrNull,
                r["admin1"]?.jsonPrimitive?.contentOrNull,
            ).distinct().joinToString(", ")
            GeoResult(name, r["latitude"]!!.jsonPrimitive.double, r["longitude"]!!.jsonPrimitive.double)
        }.getOrNull()
    }

    suspend fun current(lat: Double, lon: Double): WeatherNow? = withContext(Dispatchers.IO) {
        runCatching {
            val url = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                "&current=temperature_2m,weather_code,is_day&timezone=auto"
            val c = Json.parseToJsonElement(Http.getText(url)).jsonObject["current"]!!.jsonObject
            WeatherNow(
                tempC = c["temperature_2m"]!!.jsonPrimitive.double,
                code = c["weather_code"]!!.jsonPrimitive.int,
                isDay = c["is_day"]?.jsonPrimitive?.intOrNull != 0,
                fetchedAt = System.currentTimeMillis(),
            )
        }.getOrNull()
    }
}

fun weatherEmoji(code: Int, isDay: Boolean): String = when (code) {
    0 -> if (isDay) "☀️" else "🌙"
    1, 2 -> if (isDay) "🌤️" else "☁️"
    3 -> "☁️"
    45, 48 -> "🌫️"
    in 51..57 -> "🌦️"
    in 61..67, in 80..82 -> "🌧️"
    in 71..77, 85, 86 -> "🌨️"
    in 95..99 -> "⛈️"
    else -> "🌡️"
}

fun weatherLabel(code: Int): String = when (code) {
    0 -> "Clear"
    1 -> "Mostly clear"
    2 -> "Partly cloudy"
    3 -> "Cloudy"
    45, 48 -> "Fog"
    in 51..57 -> "Drizzle"
    in 61..67 -> "Rain"
    in 71..77 -> "Snow"
    in 80..82 -> "Showers"
    85, 86 -> "Snow showers"
    in 95..99 -> "Thunderstorm"
    else -> ""
}
