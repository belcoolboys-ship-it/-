package com.belcoolboys.schoolwidget

import android.content.Context
import android.content.SharedPreferences

data class Settings(
    val startHour: Int,
    val startMinute: Int,
    val lessonCount: Int,
    val lessonDuration: Int,
    val breakDuration: Int,
    val city: String
)

object Prefs {

    private const val NAME = "school_widget"

    private const val KEY_START = "start"
    private const val KEY_COUNT = "lesson_count"
    private const val KEY_DURATION = "lesson_duration"
    private const val KEY_BREAK = "break_duration"
    private const val KEY_CITY = "city"
    private const val KEY_LAT = "lat"
    private const val KEY_LON = "lon"
    private const val KEY_W_TEMP = "weather_temp"
    private const val KEY_W_CODE = "weather_code"
    private const val KEY_W_AT = "weather_at"

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun load(context: Context): Settings {
        val p = prefs(context)
        val start = p.getString(KEY_START, "08:30") ?: "08:30"
        val parts = start.split(":")
        return Settings(
            startHour = parts.getOrNull(0)?.toIntOrNull() ?: 8,
            startMinute = parts.getOrNull(1)?.toIntOrNull() ?: 30,
            lessonCount = p.getInt(KEY_COUNT, 6),
            lessonDuration = p.getInt(KEY_DURATION, 45),
            breakDuration = p.getInt(KEY_BREAK, 10),
            city = p.getString(KEY_CITY, "Минск") ?: "Минск"
        )
    }

    fun save(context: Context, s: Settings) {
        prefs(context).edit()
            .putString(KEY_START, "%02d:%02d".format(s.startHour, s.startMinute))
            .putInt(KEY_COUNT, s.lessonCount)
            .putInt(KEY_DURATION, s.lessonDuration)
            .putInt(KEY_BREAK, s.breakDuration)
            .putString(KEY_CITY, s.city)
            .apply()
    }

    fun saveCoords(context: Context, lat: Double, lon: Double) {
        prefs(context).edit().putLong(KEY_LAT, java.lang.Double.doubleToRawLongBits(lat))
            .putLong(KEY_LON, java.lang.Double.doubleToRawLongBits(lon)).apply()
    }

    fun coords(context: Context): Pair<Double, Double> {
        val p = prefs(context)
        val lat = java.lang.Double.longBitsToDouble(p.getLong(KEY_LAT, 0L))
        val lon = java.lang.Double.longBitsToDouble(p.getLong(KEY_LON, 0L))
        return if (lat == 0.0 && lon == 0.0) 53.9 to 27.5667 else lat to lon
    }

    fun saveWeather(context: Context, temp: Double, code: Int) {
        prefs(context).edit()
            .putString(KEY_W_TEMP, temp.toString())
            .putInt(KEY_W_CODE, code)
            .putLong(KEY_W_AT, System.currentTimeMillis())
            .apply()
    }

    fun weather(context: Context): Pair<Double, Int>? {
        val p = prefs(context)
        val temp = p.getString(KEY_W_TEMP, null)?.toDoubleOrNull() ?: return null
        return temp to p.getInt(KEY_W_CODE, 0)
    }

    fun weatherAge(context: Context): Long =
        System.currentTimeMillis() - prefs(context).getLong(KEY_W_AT, 0L)
}
