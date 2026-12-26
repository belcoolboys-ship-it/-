package com.belcoolboys.chesscoach

import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.belcoolboys.chesscoach.chess.Board

class MainActivity : AppCompatActivity() {
    private var side = "white"
    private var frontCamera = false
    private var thinkMs = 2000
    private var maxDepth = 3
    private var useFen = false
    private var arrowEnabled = true
    private var calibAuto = true
    private var soundEnabled = true
    private lateinit var fenInput: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 40, 48, 40)
        }
        val scroll = ScrollView(this)
        scroll.addView(layout, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ))

        layout.addView(TextView(this).apply {
            text = "Шахматный помощник"
            textSize = 28f
            setTypeface(null, Typeface.BOLD)
        })
        layout.addView(TextView(this).apply {
            text = "Камера на реальную доску + движок: лучший ход со стрелкой"
            textSize = 16f
            setPadding(0, 8, 0, 16)
        })

        layout.addView(label("Я играю за"))
        layout.addView(radioGroup(
            listOf("Белые" to "white", "Чёрные" to "black", "Обе стороны" to "both"),
            side, horizontal = true, onSelected = { side = it },
        ))

        layout.addView(label("Камера"))
        layout.addView(radioGroup(
            listOf("Основная" to false, "Фронтальная" to true),
            frontCamera, horizontal = true, onSelected = { frontCamera = it },
        ))

        layout.addView(label("Калибровка доски"))
        layout.addView(radioGroup(
            listOf("Авто" to true, "Вручную" to false),
            calibAuto, horizontal = true, onSelected = { calibAuto = it },
        ))

        layout.addView(label("Время на ход"))
        layout.addView(radioGroup(
            listOf("1 с" to 1000, "2 с" to 2000, "5 с" to 5000, "10 с" to 10000),
            thinkMs, horizontal = true, onSelected = { thinkMs = it },
        ))

        layout.addView(label("Сила движка"))
        layout.addView(radioGroup(
            listOf("Максимум" to 4, "Сильная" to 3, "Средняя" to 2, "Слабая" to 1),
            maxDepth, horizontal = true, onSelected = { maxDepth = it },
        ))

        layout.addView(CheckBox(this).apply {
            text = "Стрелка на камере"
            isChecked = true
            setOnCheckedChangeListener { _, checked -> arrowEnabled = checked }
        })
        layout.addView(CheckBox(this).apply {
            text = "Звук при ходе соперника"
            isChecked = true
            setOnCheckedChangeListener { _, checked -> soundEnabled = checked }
        })

        layout.addView(label("Начальная позиция"))
        layout.addView(radioGroup(
            listOf("Стандартная" to false, "Из FEN" to true),
            useFen, horizontal = true, onSelected = { useFen = it },
        ))
        fenInput = EditText(this).apply {
            hint = "FEN, например rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
            textSize = 14f
        }
        layout.addView(fenInput, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ))

        layout.addView(Button(this).apply {
            text = "Начать"
            setPadding(0, 32, 0, 0)
            setOnClickListener { start() }
        })

        setContentView(scroll)
    }

    private fun label(text: String) = TextView(this).apply {
        this.text = text
        textSize = 18f
        setTypeface(null, Typeface.BOLD)
        setPadding(0, 24, 0, 8)
    }

    private fun <T> radioGroup(
        options: List<Pair<String, T>>,
        initial: T,
        horizontal: Boolean = false,
        onSelected: (T) -> Unit,
    ): RadioGroup {
        val group = RadioGroup(this).apply {
            orientation = if (horizontal) RadioGroup.HORIZONTAL else RadioGroup.VERTICAL
        }
        for ((name, value) in options) {
            val button = RadioButton(this).apply {
                text = name
                id = View.generateViewId()
                isChecked = value == initial
            }
            button.setOnCheckedChangeListener { _, checked -> if (checked) onSelected(value) }
            group.addView(button)
        }
        return group
    }

    private fun start() {
        val fen = fenInput.text.toString().trim()
        if (useFen) {
            try {
                Board.fromFen(fen)
            } catch (e: IllegalArgumentException) {
                Toast.makeText(this, "FEN не распознан — проверьте строку", Toast.LENGTH_LONG).show()
                return
            }
        }
        val intent = Intent(this, GameActivity::class.java).apply {
            putExtra(GameActivity.EXTRA_SIDE, side)
            putExtra(GameActivity.EXTRA_FRONT, frontCamera)
            putExtra(GameActivity.EXTRA_THINK_MS, thinkMs)
            putExtra(GameActivity.EXTRA_MAX_DEPTH, maxDepth)
            putExtra(GameActivity.EXTRA_ARROW, arrowEnabled)
            putExtra(GameActivity.EXTRA_CALIB_AUTO, calibAuto)
            putExtra(GameActivity.EXTRA_SOUND, soundEnabled)
            putExtra(GameActivity.EXTRA_FEN, if (useFen) fen else null)
        }
        startActivity(intent)
    }
}
