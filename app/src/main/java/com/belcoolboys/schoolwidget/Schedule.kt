package com.belcoolboys.schoolwidget

import java.util.Calendar
import java.util.concurrent.TimeUnit

object Schedule {

    data class State(
        val mainLine: String,
        val countdown: String,
        val nextLine: String
    )

    private data class Window(val index: Int, val startMs: Long, val endMs: Long)

    private fun windows(now: Calendar, s: Settings): List<Window> {
        val midnight = (now.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val base = midnight.timeInMillis +
            TimeUnit.HOURS.toMillis(s.startHour.toLong()) +
            TimeUnit.MINUTES.toMillis(s.startMinute.toLong())
        val step = TimeUnit.MINUTES.toMillis((s.lessonDuration + s.breakDuration).toLong())
        val lesson = TimeUnit.MINUTES.toMillis(s.lessonDuration.toLong())
        return (0 until s.lessonCount).map { i ->
            val start = base + i * step
            Window(i + 1, start, start + lesson)
        }
    }

    fun compute(now: Calendar, s: Settings): State {
        val list = windows(now, s)
        val nowMs = now.timeInMillis
        val first = list.first()
        val last = list.last()

        if (nowMs < first.startMs) {
            return State(
                mainLine = "До начала уроков",
                countdown = formatLong(first.startMs - nowMs),
                nextLine = "Первый урок в ${formatClock(first.startMs)}"
            )
        }

        for (i in list.indices) {
            val w = list[i]
            if (nowMs < w.startMs) {
                val prev = list[i - 1]
                return State(
                    mainLine = "Перемена",
                    countdown = formatCountdown(w.startMs - nowMs),
                    nextLine = "Урок ${w.index} в ${formatClock(w.startMs)}"
                )
            }
            if (nowMs < w.endMs) {
                val main = "Урок ${w.index} из ${s.lessonCount}"
                val next = when {
                    i + 1 < list.size -> {
                        val n = list[i + 1]
                        "Далее: урок ${n.index} в ${formatClock(n.startMs)}"
                    }
                    else -> "Дальше уроков нет"
                }
                return State(main, formatCountdown(w.endMs - nowMs), next)
            }
        }

        return State(
            mainLine = "Уроки закончились 🎉",
            countdown = "",
            nextLine = "Свободен до завтра"
        )
    }

    private fun formatCountdown(ms: Long): String {
        val totalSec = ms / 1000
        val m = totalSec / 60
        val sec = totalSec % 60
        return "%02d:%02d".format(m, sec)
    }

    private fun formatLong(ms: Long): String {
        val totalMin = ms / 60000
        val h = totalMin / 60
        val m = totalMin % 60
        return when {
            h > 0 -> "$h ч $m мин"
            else -> "$m мин"
        }
    }

    private fun formatClock(ms: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = ms }
        return "%02d:%02d".format(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
    }
}
