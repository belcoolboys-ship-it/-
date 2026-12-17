package com.belcoolboys.schoolwidget

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import java.util.Calendar

class MainActivity : AppCompatActivity() {

    private lateinit var etStart: EditText
    private lateinit var etCount: EditText
    private lateinit var etDuration: EditText
    private lateinit var etBreak: EditText
    private lateinit var etCity: EditText
    private lateinit var tvPreview: TextView
    private lateinit var tvPreviewStatus: TextView
    private lateinit var tvPreviewCountdown: TextView
    private lateinit var tvPreviewNext: TextView

    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            updatePreview()
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        etStart = findViewById(R.id.etStart)
        etCount = findViewById(R.id.etCount)
        etDuration = findViewById(R.id.etDuration)
        etBreak = findViewById(R.id.etBreak)
        etCity = findViewById(R.id.etCity)
        tvPreview = findViewById(R.id.tvPreview)
        tvPreviewStatus = findViewById(R.id.tvPreviewStatus)
        tvPreviewCountdown = findViewById(R.id.tvPreviewCountdown)
        tvPreviewNext = findViewById(R.id.tvPreviewNext)

        val s = Prefs.load(this)
        etStart.setText("%02d:%02d".format(s.startHour, s.startMinute))
        etCount.setText(s.lessonCount.toString())
        etDuration.setText(s.lessonDuration.toString())
        etBreak.setText(s.breakDuration.toString())
        etCity.setText(s.city)

        findViewById<Button>(R.id.btnSave).setOnClickListener { onSave() }

        handler.post(ticker)
    }

    override fun onResume() {
        super.onResume()
        SchoolWidgetProvider.renderAll(this)
        SchoolWidgetProvider.scheduleMinuteUpdate(this)
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(ticker)
    }

    private fun readSettings(): Settings? {
        val startText = etStart.text.toString().trim()
        val startParts = startText.split(":")
        val hour = startParts.getOrNull(0)?.toIntOrNull() ?: -1
        val minute = startParts.getOrNull(1)?.toIntOrNull() ?: 0
        val count = etCount.text.toString().toIntOrNull() ?: -1
        val duration = etDuration.text.toString().toIntOrNull() ?: -1
        val breakMin = etBreak.text.toString().toIntOrNull() ?: -1
        val city = etCity.text.toString().trim()

        if (hour !in 0..23 || minute !in 0..59) {
            Toast.makeText(this, "Время начала: формат ЧЧ:ММ", Toast.LENGTH_SHORT).show()
            return null
        }
        if (count !in 1..12) {
            Toast.makeText(this, "Уроков: от 1 до 12", Toast.LENGTH_SHORT).show()
            return null
        }
        if (duration !in 20..120) {
            Toast.makeText(this, "Длина урока: от 20 до 120 минут", Toast.LENGTH_SHORT).show()
            return null
        }
        if (breakMin !in 0..60) {
            Toast.makeText(this, "Перемена: от 0 до 60 минут", Toast.LENGTH_SHORT).show()
            return null
        }
        if (city.isEmpty()) {
            Toast.makeText(this, "Введи город для погоды", Toast.LENGTH_SHORT).show()
            return null
        }
        return Settings(hour, minute, count, duration, breakMin, city)
    }

    private fun onSave() {
        val s = readSettings() ?: return
        Prefs.save(this, s)
        Toast.makeText(this, "Сохранено!", Toast.LENGTH_SHORT).show()
        SchoolWidgetProvider.refreshWeatherNow(this)
        updatePreview()
    }

    private fun updatePreview() {
        val s = readSettingsSilently() ?: return
        val now = Calendar.getInstance()
        val state = Schedule.compute(now, s)
        val timeFormat = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault())
        tvPreview.text = timeFormat.format(java.util.Date())
        tvPreviewStatus.text = state.mainLine
        tvPreviewCountdown.text = state.countdown
        tvPreviewCountdown.visibility = if (state.countdown.isEmpty()) View.GONE else View.VISIBLE
        tvPreviewNext.text = state.nextLine
    }

    private fun readSettingsSilently(): Settings? {
        val startParts = etStart.text.toString().trim().split(":")
        val hour = startParts.getOrNull(0)?.toIntOrNull() ?: return null
        val minute = startParts.getOrNull(1)?.toIntOrNull() ?: 0
        val count = etCount.text.toString().toIntOrNull() ?: return null
        val duration = etDuration.text.toString().toIntOrNull() ?: return null
        val breakMin = etBreak.text.toString().toIntOrNull() ?: return null
        val city = etCity.text.toString().trim().ifEmpty { "Минск" }
        if (hour !in 0..23 || minute !in 0..59 || count !in 1..12) return null
        return Settings(hour, minute, count, duration, breakMin, city)
    }
}
