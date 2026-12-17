package com.belcoolboys.schoolwidget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.RemoteViews
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class SchoolWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        for (id in ids) render(context, manager, id)
        scheduleMinuteUpdate(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_AUTO_UPDATE) {
            renderAll(context)
            scheduleMinuteUpdate(context)
        }
    }

    companion object {

        private const val ACTION_AUTO_UPDATE = "com.belcoolboys.schoolwidget.AUTO_UPDATE"

        fun renderAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, SchoolWidgetProvider::class.java))
            for (id in ids) render(context, manager, id)
        }

        fun render(context: Context, manager: AppWidgetManager, id: Int) {
            val views = buildViews(context)
            manager.updateAppWidget(id, views)
            maybeRefreshWeather(context)
        }

        private fun buildViews(context: Context): RemoteViews {
            val s = Prefs.load(context)
            val now = Calendar.getInstance()
            val state = Schedule.compute(now, s)
            val views = RemoteViews(context.packageName, R.layout.widget_school)

            val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
            val dateFormat = SimpleDateFormat("EEEE, d MMMM", Locale("ru"))
            views.setTextViewText(R.id.tvTime, timeFormat.format(Date()))
            views.setTextViewText(
                R.id.tvDate,
                dateFormat.format(Date()).replaceFirstChar { it.uppercase(Locale("ru")) }
            )

            val weather = Prefs.weather(context)
            views.setTextViewText(
                R.id.tvWeather,
                if (weather != null) {
                    "${WeatherFetcher.emoji(weather.second)} ${weather.first.toInt()}° ${s.city}"
                } else {
                    "${WeatherFetcher.emoji(-1)} ${s.city}"
                }
            )

            views.setTextViewText(R.id.tvStatus, state.mainLine)
            views.setTextViewText(R.id.tvCountdown, state.countdown)
            views.setTextViewText(R.id.tvNext, state.nextLine)
            return views
        }

        private fun maybeRefreshWeather(context: Context) {
            if (Prefs.weatherAge(context) < 30 * 60 * 1000L) return
            Thread {
                val s = Prefs.load(context)
                val (lat, lon) = Prefs.coords(context)
                val weather = WeatherFetcher.fetch(lat, lon, s.city) ?: WeatherFetcher.fetch(s.city)
                if (weather != null) {
                    Prefs.saveWeather(context, weather.temp, weather.code)
                    renderAll(context)
                }
            }.start()
        }

        fun refreshWeatherNow(context: Context) {
            Prefs.saveWeather(context, Prefs.weather(context)?.first ?: 0.0, -100)
            Thread {
                val s = Prefs.load(context)
                val (lat, lon) = Prefs.coords(context)
                val weather = WeatherFetcher.fetch(lat, lon, s.city) ?: WeatherFetcher.fetch(s.city)
                if (weather != null) {
                    Prefs.saveWeather(context, weather.temp, weather.code)
                }
                renderAll(context)
            }.start()
        }

        fun scheduleMinuteUpdate(context: Context) {
            val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(context, SchoolWidgetProvider::class.java).apply {
                action = ACTION_AUTO_UPDATE
            }
            val pending = PendingIntent.getBroadcast(
                context, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val nextMinute = System.currentTimeMillis() + 60_000L
            try {
                if (Build.VERSION.SDK_INT >= 31 && !alarm.canScheduleExactAlarms()) {
                    alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextMinute, pending)
                } else {
                    alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextMinute, pending)
                }
            } catch (_: SecurityException) {
                alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextMinute, pending)
            }
        }
    }
}
