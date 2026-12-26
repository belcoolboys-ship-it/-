package com.belcoolboys.chesscoach

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.belcoolboys.chesscoach.chess.Board
import com.belcoolboys.chesscoach.chess.Engine
import com.belcoolboys.chesscoach.chess.Move
import com.belcoolboys.chesscoach.vision.AndroidFrames
import com.belcoolboys.chesscoach.vision.BoardGeometry
import com.belcoolboys.chesscoach.vision.Frame
import com.belcoolboys.chesscoach.vision.Frames
import com.belcoolboys.chesscoach.vision.MatchStatus
import com.belcoolboys.chesscoach.vision.Point
import com.belcoolboys.chesscoach.vision.Recognizer
import com.belcoolboys.chesscoach.vision.Stability
import java.util.concurrent.Executors
import kotlin.math.abs

class GameActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_SIDE = "side"
        const val EXTRA_FRONT = "front"
        const val EXTRA_THINK_MS = "thinkMs"
        const val EXTRA_MAX_DEPTH = "maxDepth"
        const val EXTRA_ARROW = "arrow"
        const val EXTRA_FEN = "fen"
        private const val TARGET_WIDTH = 320
        private const val OUT_SIZE = 256
        private const val MARGIN = 7
        private val CORNER_NAMES = listOf("a1", "h1", "h8", "a8")
        private val GREEN = Color.rgb(110, 220, 110)
        private val ORANGE = Color.rgb(0, 170, 255)
        private val RED = Color.rgb(255, 90, 90)
    }

    private enum class Mode { CALIBRATE, CONFIRM, BASELINE, TRACK }

    private lateinit var previewView: PreviewView
    private lateinit var overlay: OverlayView
    private lateinit var statusText: TextView
    private lateinit var hintText: TextView
    private lateinit var primaryButton: Button
    private lateinit var engine: Engine

    private val handler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()

    private var myColor: Boolean? = true
    private var frontCamera = false
    private var arrowEnabled = true
    private var startFen: String? = null
    private var board = Board.start()
    private val history = ArrayList<Board>()
    private var gameOverText: String? = null

    private var mode = Mode.CALIBRATE
    private var geometry: BoardGeometry? = null
    private val clicks = ArrayList<Point>()
    private val stability = Stability(1000)
    private var ref: Frame? = null
    private var transientUntil = 0L

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) startCamera() else setStatus("Без доступа к камере приложение не работает", RED, 1000)
    }

    private val ticker = object : Runnable {
        override fun run() {
            refreshHint()
            if (System.currentTimeMillis() > transientUntil) defaultStatus()
            overlay.invalidate()
            handler.postDelayed(this, 300)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        myColor = when (intent.getStringExtra(EXTRA_SIDE)) {
            "black" -> false
            "both" -> null
            else -> true
        }
        frontCamera = intent.getBooleanExtra(EXTRA_FRONT, false)
        arrowEnabled = intent.getBooleanExtra(EXTRA_ARROW, true)
        startFen = intent.getStringExtra(EXTRA_FEN)
        board = startFen?.let { Board.fromFen(it) } ?: Board.start()
        engine = Engine(
            thinkMs = intent.getIntExtra(EXTRA_THINK_MS, 2000),
            maxDepth = intent.getIntExtra(EXTRA_MAX_DEPTH, 3),
        )
        buildUi()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCamera()
        } else {
            requestPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
        onPositionChanged()
        handler.post(ticker)
    }

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        engine.close()
        executor.shutdown()
        super.onDestroy()
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val cameraFrame = FrameLayout(this)
        previewView = PreviewView(this).apply { scaleType = PreviewView.ScaleType.FIT_CENTER }
        overlay = OverlayView(this, null).also { it.onCornerTapped = ::onCornerTapped }
        cameraFrame.addView(previewView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
        ))
        cameraFrame.addView(overlay, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
        ))
        root.addView(cameraFrame, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f,
        ))
        statusText = TextView(this).apply {
            textSize = 18f
            setPadding(24, 12, 24, 4)
        }
        hintText = TextView(this).apply {
            textSize = 18f
            setPadding(24, 4, 24, 12)
        }
        root.addView(statusText)
        root.addView(hintText)
        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        primaryButton = Button(this).apply {
            textSize = 14f
        }
        buttons.addView(primaryButton, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        fun addButton(text: String, action: () -> Unit) {
            buttons.addView(Button(this).apply {
                this.text = text
                textSize = 14f
                setOnClickListener { action() }
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        addButton("Новая") { newGame() }
        addButton("Отменить") { undo() }
        addButton("Ход…") { showManualMoveDialog() }
        addButton("Выход") { finish() }
        root.addView(buttons)
        setContentView(root)
        updatePrimaryButton()
        defaultStatus()
    }

    private fun startCamera() {
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            val provider = providerFuture.get()
            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analysis.setAnalyzer(executor) { proxy -> onFrame(proxy) }
            provider.unbindAll()
            val selector = if (frontCamera) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            provider.bindToLifecycle(this, selector, preview, analysis)
        }, ContextCompat.getMainExecutor(this))
    }

    private fun onFrame(proxy: ImageProxy) {
        try {
            val frame = AndroidFrames.fromImageProxy(proxy, TARGET_WIDTH) ?: return
            val size = frame.w to frame.h
            if (overlay.cameraSize != size) runOnUiThread { overlay.cameraSize = size }
            val g = geometry ?: return
            if (mode != Mode.BASELINE && mode != Mode.TRACK) return
            val warped = Frames.warp(frame, g.topToCam, OUT_SIZE)
            val normalized = Frames.normalize(warped)
            val settled = stability.update(normalized, System.currentTimeMillis()) ?: return
            val features = Frame(OUT_SIZE, OUT_SIZE, settled.gray)
            runOnUiThread { onSettled(features) }
        } finally {
            proxy.close()
        }
    }

    private fun onSettled(features: Frame) {
        when (mode) {
            Mode.BASELINE -> {
                ref = features
                mode = Mode.TRACK
                setStatus("Доска запомнена — можно играть", GREEN)
                updatePrimaryButton()
                onPositionChanged()
            }
            Mode.TRACK -> {
                val r = ref ?: return
                val scores = Frames.squareScores(r, features, MARGIN)
                val result = Recognizer.matchMove(board, scores)
                when (result.status) {
                    MatchStatus.MOVE -> {
                        pushMove(result.move!!)
                        ref = features
                    }
                    MatchStatus.UNCLEAR -> setStatus(
                        "Не понял, что изменилось. Поставьте фигуры ровно или введите ход («Ход…»)",
                        ORANGE, 8,
                    )
                    MatchStatus.TOOMANY -> setStatus(
                        "Слишком много изменений: уберите руки; если камера сдвинулась — нажмите «Калибровка»",
                        ORANGE, 8,
                    )
                    MatchStatus.NOCHANGE -> Unit
                }
            }
            else -> Unit
        }
    }

    private fun onCornerTapped(p: Point) {
        if (mode != Mode.CALIBRATE) return
        clicks.add(p)
        overlay.clicks = clicks.toList()
        if (clicks.size < 4) {
            defaultStatus()
        } else if (!clicksValid(clicks)) {
            clicks.clear()
            overlay.clicks = emptyList()
            setStatus("Точки должны идти по кругу: a1, h1, h8, a8. Попробуйте ещё раз", RED, 6)
        } else {
            geometry = BoardGeometry(clicks.toList(), OUT_SIZE)
            overlay.geometry = geometry
            overlay.calibrateMode = false
            overlay.confirmMode = true
            mode = Mode.CONFIRM
            updatePrimaryButton()
            defaultStatus()
        }
    }

    private fun clicksValid(points: List<Point>): Boolean {
        var area = 0f
        var sign = 0
        for (i in 0..3) {
            val a = points[i]
            val b = points[(i + 1) % 4]
            val c = points[(i + 2) % 4]
            area += a.x * b.y - b.x * a.y
            val cross = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
            val s = when {
                cross > 0.1f -> 1
                cross < -0.1f -> -1
                else -> 0
            }
            if (s != 0) {
                if (sign == 0) sign = s else if (s != sign) return false
            }
        }
        return abs(area) / 2 > 1000
    }

    private fun startCalibration() {
        clicks.clear()
        overlay.clicks = emptyList()
        geometry = null
        overlay.geometry = null
        overlay.confirmMode = false
        overlay.calibrateMode = true
        overlay.hint = null
        ref = null
        stability.reset()
        mode = Mode.CALIBRATE
        engine.cancel()
        updatePrimaryButton()
        defaultStatus()
    }

    private fun updatePrimaryButton() {
        primaryButton.text = when (mode) {
            Mode.CALIBRATE -> "Сбросить"
            Mode.CONFIRM -> "Начать"
            else -> "Калибровка"
        }
        primaryButton.setOnClickListener {
            when (mode) {
                Mode.CALIBRATE -> {
                    clicks.clear()
                    overlay.clicks = emptyList()
                    defaultStatus()
                }
                Mode.CONFIRM -> {
                    mode = Mode.BASELINE
                    overlay.confirmMode = false
                    stability.reset()
                    ref = null
                    onPositionChanged()
                    updatePrimaryButton()
                }
                else -> startCalibration()
            }
        }
    }

    private fun pushMove(move: Move) {
        val description = board.describeMove(move)
        history.add(board)
        board = board.played(move)
        setStatus("Ход распознан: $description", GREEN)
        onPositionChanged()
    }

    private fun onPositionChanged() {
        gameOverText = when {
            board.isCheckmate() -> "Мат. Победили " + (if (board.whiteTurn) "чёрные" else "белые")
            board.isStalemate() -> "Пат — ничья"
            board.isInsufficientMaterial() -> "Ничья: недостаточно материалов"
            board.halfmove >= 100 -> "Ничья: правило 50 ходов"
            else -> null
        }
        if (gameOverText != null) {
            engine.cancel()
            setStatus(gameOverText!!, ORANGE, 1000)
        } else if (myColor != null && board.whiteTurn != myColor) {
            engine.cancel()
        } else {
            engine.ask(board)
        }
    }

    private fun newGame() {
        board = startFen?.let { Board.fromFen(it) } ?: Board.start()
        history.clear()
        ref = null
        stability.reset()
        mode = if (geometry != null) Mode.BASELINE else Mode.CALIBRATE
        overlay.calibrateMode = mode == Mode.CALIBRATE
        overlay.confirmMode = false
        onPositionChanged()
        updatePrimaryButton()
        setStatus("Новая партия", Color.WHITE, 3)
    }

    private fun undo() {
        if (history.isEmpty()) {
            setStatus("Нечего отменять", ORANGE, 3)
            return
        }
        board = history.removeAt(history.lastIndex)
        ref = null
        stability.reset()
        mode = if (geometry != null) Mode.BASELINE else Mode.CALIBRATE
        overlay.calibrateMode = mode == Mode.CALIBRATE
        onPositionChanged()
        updatePrimaryButton()
        setStatus("Ход отменён. Расставьте фигуры или введите верный ход («Ход…» )", ORANGE, 8)
    }

    private fun showManualMoveDialog() {
        val input = EditText(this).apply { hint = "e2e4, Nf3, O-O" }
        AlertDialog.Builder(this)
            .setTitle("Введите ход")
            .setView(input)
            .setPositiveButton("OK") { _, _ ->
                val text = input.text.toString()
                val mv = board.parseMove(text)
                if (mv == null) {
                    if (text.isNotBlank()) setStatus("Такого хода нет: $text", RED, 5)
                } else {
                    pushMove(mv)
                    ref = null
                    stability.reset()
                    mode = if (geometry != null) Mode.BASELINE else Mode.CALIBRATE
                    overlay.calibrateMode = mode == Mode.CALIBRATE
                    updatePrimaryButton()
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun refreshHint() {
        val an = engine.state
        val showHint = (mode == Mode.BASELINE || mode == Mode.TRACK) &&
            an.fen == board.fen() && an.best != null && an.error.isEmpty() &&
            (an.depth >= 4 || an.done)
        if (showHint) {
            val mv = an.best!!
            overlay.hint = if (arrowEnabled) mv else null
            hintText.text = "Лучший ход: ${board.describeMove(mv)}\n" +
                "Оценка: ${formatScore(an)} · глубина ${an.depth}"
        } else {
            overlay.hint = null
            hintText.text = when {
                an.error.isNotEmpty() -> "Ошибка движка: ${an.error}"
                gameOverText != null -> ""
                myColor != null && board.whiteTurn != myColor -> "Ход соперника…"
                else -> "Думаю…"
            }
        }
    }

    private fun formatScore(an: Engine.Analysis): String {
        an.mateIn?.let { m ->
            return if (m == 0) "мат" else "мат в ${abs(m)} (${if (m > 0) "белые" else "чёрные"})"
        }
        return "%+.2f".format(an.scoreCp / 100.0)
    }

    private fun setStatus(text: String, color: Int, seconds: Int = 5) {
        statusText.text = text
        statusText.setTextColor(color)
        transientUntil = System.currentTimeMillis() + seconds * 1000L
    }

    private fun defaultStatus() {
        if (gameOverText != null) return
        val text: String
        val color: Int
        when (mode) {
            Mode.CALIBRATE -> {
                text = "Калибровка: кликните угол ${CORNER_NAMES[clicks.size]} — по кругу a1 → h1 → h8 → a8"
                color = Color.WHITE
            }
            Mode.CONFIRM -> {
                text = "Сетка легла на клетки доски? Нажмите «Начать»"
                color = GREEN
            }
            Mode.BASELINE -> {
                text = "Запоминаю доску — не двигайте руки и камеру…"
                color = Color.WHITE
            }
            Mode.TRACK -> {
                if (stability.isStill(System.currentTimeMillis())) {
                    text = "Доска неподвижна. Жду хода…"
                    color = GREEN
                } else {
                    text = "Идёт движение — жду, пока всё замрёт…"
                    color = Color.WHITE
                }
            }
        }
        statusText.text = text
        statusText.setTextColor(color)
    }
}
