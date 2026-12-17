package com.belcoolboys.schoolwidget

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class Weather(
    val temp: Double,
    val code: Int,
    val city: String
)

object WeatherFetcher {

    private const val GEO_URL = "https://geocoding-api.open-meteo.com/v1/search?name=%s&count=1&language=ru"
    private const val FORECAST_URL =
        "https://api.open-meteo.com/v1/forecast?latitude=%s&longitude=%s&current=temperature_2m,weather_code&timezone=auto"

    fun fetch(city: String): Weather? {
        val coords = geocode(city) ?: return null
        return fetch(coords.first, coords.second, city)
    }

    fun fetch(lat: Double, lon: Double, city: String): Weather? {
        return try {
            val url = URL(String.format(FORECAST_URL, lat, lon))
            val json = read(url)
            val current = JSONObject(json).getJSONObject("current")
            Weather(
                temp = current.getDouble("temperature_2m"),
                code = current.getInt("weather_code"),
                city = city
            )
        } catch (_: Exception) {
            null
        }
    }

    fun geocode(city: String): Pair<Double, Double>? {
        return try {
            val url = URL(String.format(GEO_URL, URLEncoder.encode(city, "UTF-8")))
            val json = read(url)
            val results = JSONObject(json).optJSONArray("results") ?: return null
            if (results.length() == 0) return null
            val first = results.getJSONObject(0)
            first.getDouble("latitude") to first.getDouble("longitude")
        } catch (_: Exception) {
            null
        }
    }

    private fun read(url: URL): String {
        val conn = url.openConnection() as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        try {
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    fun emoji(code: Int): String = when (code) {
        0 -> "☀️"
        1, 2 -> "🌤️"
        3 -> "☁️"
        45, 48 -> "🌫️"
        in 51..57 -> "🌦️"
        in 61..67 -> "🌧️"
        in 71..77 -> "🌨️"
        in 80..82 -> "🌧️"
        in 85..86 -> "🌨️"
        in 95..99 -> "⛈️"
        else -> "☁️"
    }
}
