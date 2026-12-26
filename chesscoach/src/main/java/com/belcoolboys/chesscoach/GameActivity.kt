package com.belcoolboys.chesscoach

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.AudioManager
import android.media.ToneGenerator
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
import com.belcoolboys.chesscoach.vision.DetectedBoard
import com.belcoolboys.chesscoach.vision.Detector
import com.belcoolboys.chesscoach.vision.Frame
import com.belcoolboys.chesscoach.vision.Frames
import com.belcoolboys.chesscoach.vision.MatchStatus
import com.belcoolboys.chesscoach.vision.Point
import com.belcoolboys.chesscoach.vision.Recognizer
import com.belcoolboys.chesscoach.vision.Stability
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

class GameActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_SIDE = "side"
        const val EXTRA_FRONT = "front"
        const val EXTRA_THINK_MS = "thinkMs"
        const val EXTRA_MAX_DEPTH = "maxDepth"
        const val EXTRA_ARROW = "arrow"
        const val EXTRA_FEN = "fen"
        const val EXTRA_CALIB_AUTO = "calibAuto"
        const val EXTRA_SOUND = "sound"
        private const val TARGET_WIDTH = 320
        private const val OUT_SIZE = 256
        private const val MARGIN = 7
        private const val AUTO_TIMEOUT_MS = 15000L
        private const val AUTO_DETECT_INTERVAL_MS = 300L
        private val CORNER_NAMES = listOf("a1", "h1", "h8", "a8")
        private val GREEN = Color.rgb(110, 220, 110)
        private val ORANGE = Color.rgb(0, 170, 255)
        private val RED = Color.rgb(255, 90, 90)
        private val OPP = Color.rgb(255, 200, 90)
    }

    private enum class Mode { AUTO, CALIBRATE, CONFIRM, BASELINE, TRACK }

    private lateinit var previewView: PreviewView
    private lateinit var overlay: OverlayView
    private lateinit var statusText: TextView
    private lateinit var hintText: TextView
    private lateinit var primaryButton: Button
    private lateinit var engine: Engine
    private lateinit var toneGenerator: ToneGenerator

    private val handler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()

    private var myColor: Boolean? = true
    private var frontCamera = false
    private var arrowEnabled = true
    private var calibAuto = true
    private var soundEnabled = true
    private var startFen: String? = null
    private var board = Board.start()
    private val history = ArrayList<Board>()
    private var gameOverText: String? = null

    @Volatile
    private var mode = Mode.CALIBRATE

    @Volatile
    private var geometry: BoardGeometry? = null

    @Volatile
    private var lastFrame: Frame? = null

    private val clicks = ArrayList<Point>()
    private val stability = Stability(800)
    private var ref: Frame? = null
    private var transientUntil = 0L

    private var autoSince: Long? = null
    private var autoLast = 0L
    private val autoHistory = ArrayList<List<Point>>()
    private val autoQuality = ArrayList<Float>()
    private var foundQuad: List<Point>? = null
    private var calibQuality = 0f

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) startCamera() else setStatus("Без доступа к камере приложение не работает", RED, 1000)
    }

    private val ticker = object : Runnable {
        override fun run() {
            overlay.autoMode = mode == Mode.AUTO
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
        calibAuto = intent.getBooleanExtra(EXTRA_CALIB_AUTO, true)
        soundEnabled = intent.getBooleanExtra(EXTRA_SOUND, true)
        startFen = intent.getStringExtra(EXTRA_FEN)
        board = startFen?.let { Board.fromFen(it) } ?: Board.start()
        engine = Engine(
            thinkMs = intent.getIntExtra(EXTRA_THINK_MS, 2000),
            maxDepth = intent.getIntExtra(EXTRA_MAX_DEPTH, 3),
        )
        toneGenerator = ToneGenerator(AudioManager.STREAM_MUSIC, 100)
        buildUi()
        startCalibration(manual = false)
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
        toneGenerator.release()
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
            lastFrame = frame
            when (mode) {
                Mode.AUTO -> autoCalibrate(frame)
                Mode.BASELINE, Mode.TRACK -> {
                    val g = geometry ?: return
                    val warped = Frames.warp(frame, g.topToCam, OUT_SIZE)
                    val normalized = Frames.normalize(warped)
                    val settled = stability.update(normalized, System.currentTimeMillis()) ?: return
                    val features = Frame(OUT_SIZE, OUT_SIZE, settled.gray)
                    runOnUiThread { onSettled(features) }
                }
                else -> Unit
            }
        } finally {
            proxy.close()
        }
    }

    private fun autoCalibrate(frame: Frame) {
        val now = System.currentTimeMillis()
        if (autoSince == null) autoSince = now
        if (now - autoLast >= AUTO_DETECT_INTERVAL_MS) {
            autoLast = now
            val res = Detector.detectBoard(frame, Detector.piecePolarity(board))
            val w = frame.w
            val h = frame.h
            runOnUiThread { onAutoDetected(res, w, h) }
        }
        val since = autoSince
        if (since != null && now - since > AUTO_TIMEOUT_MS) {
            runOnUiThread {
                if (mode == Mode.AUTO) {
                    mode = Mode.CALIBRATE
                    clicks.clear()
                    overlay.clicks = emptyList()
                    overlay.calibrateMode = true
                    overlay.autoMode = false
                    foundQuad = null
                    overlay.foundQuad = null
                    setStatus("Сама доску не нашла — кликните 4 угла (a1, h1, h8, a8)", ORANGE, 10)
                    updatePrimaryButton()
                }
            }
        }
    }

    private fun onAutoDetected(res: DetectedBoard?, w: Int, h: Int) {
        if (mode != Mode.AUTO) return
        if (res == null) {
            autoHistory.clear()
            foundQuad = null
            overlay.foundQuad = null
            return
        }
        val corners = res.corners
        foundQuad = corners
        overlay.foundQuad = corners
        autoQuality.add(res.quality)
        if (autoQuality.size > 3) autoQuality.removeAt(0)
        val tol = 0.015f * sqrt((w * w + h * h).toFloat())
        if (autoHistory.isNotEmpty()) {
            val prev = autoHistory.last()
            val jumped = corners.indices.any {
                abs(corners[it].x - prev[it].x) > tol || abs(corners[it].y - prev[it].y) > tol
            }
            if (jumped) autoHistory.clear()
        }
        autoHistory.add(corners)
        if (autoHistory.size >= 3) {
            val last3 = autoHistory.takeLast(3)
            val avg = List(4) { i ->
                Point(
                    last3.map { it[i].x }.average().toFloat(),
                    last3.map { it[i].y }.average().toFloat(),
                )
            }
            geometry = BoardGeometry(avg, OUT_SIZE)
            overlay.geometry = geometry
            calibQuality = autoQuality.average().toFloat()
            mode = Mode.BASELINE
            overlay.autoMode = false
            foundQuad = null
            overlay.foundQuad = null
            stability.reset()
            setStatus("Доска найдена. Если сетка легла криво — нажмите «Калибровка»", GREEN, 7)
            updatePrimaryButton()
        }
    }

    private fun tryRecalibrate() {
        if (!calibAuto || mode != Mode.TRACK) return
        val frame = lastFrame ?: return
        val current = geometry ?: return
        val w = frame.w
        val h = frame.h
        executor.execute {
            val res = Detector.detectBoard(frame, Detector.piecePolarity(board))
            runOnUiThread { onRecalibrated(res, w, h, current) }
        }
    }

    private fun onRecalibrated(res: DetectedBoard?, w: Int, h: Int, current: BoardGeometry) {
        if (mode != Mode.TRACK) return
        if (res == null || res.quality < max(0.6f * calibQuality, 12f)) return
        val tol = 0.02f * sqrt((w * w + h * h).toFloat())
        val moved = res.corners.indices.any {
            abs(res.corners[it].x - current.corners[it].x) > tol ||
                abs(res.corners[it].y - current.corners[it].y) > tol
        }
        if (!moved) return
        geometry = BoardGeometry(res.corners, OUT_SIZE)
        overlay.geometry = geometry
        mode = Mode.BASELINE
        stability.reset()
        ref = null
        setStatus(
            "Камера сдвинулась — доска найдена заново. Если после этого были ходы, введите их («Ход…»)",
            ORANGE, 10,
        )
        updatePrimaryButton()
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
                    MatchStatus.TOOMANY -> {
                        setStatus(
                            "Слишком много изменений: уберите руки; если камеру сдвинули — нажмите «Калибровка»",
                            ORANGE, 8,
                        )
                        tryRecalibrate()
                    }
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

    private fun startCalibration(manual: Boolean) {
        clicks.clear()
        overlay.clicks = emptyList()
        geometry = null
        overlay.geometry = null
        ref = null
        stability.reset()
        autoHistory.clear()
        autoQuality.clear()
        autoSince = null
        autoLast = 0L
        foundQuad = null
        overlay.foundQuad = null
        overlay.confirmMode = false
        val manualMode = manual || !calibAuto
        overlay.calibrateMode = manualMode
        mode = if (manualMode) Mode.CALIBRATE else Mode.AUTO
        overlay.autoMode = mode == Mode.AUTO
        updatePrimaryButton()
        defaultStatus()
    }

    private fun updatePrimaryButton() {
        primaryButton.text = when (mode) {
            Mode.AUTO -> "Вручную"
            Mode.CALIBRATE -> "Сбросить"
            Mode.CONFIRM -> "Начать"
            else -> "Калибровка"
        }
        primaryButton.setOnClickListener {
            when (mode) {
                Mode.AUTO -> startCalibration(manual = true)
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
                else -> startCalibration(manual = false)
            }
        }
    }

    private fun beep() {
        if (!soundEnabled) return
        try {
            toneGenerator.startTone(ToneGenerator.TONE_PROP_ACK, 150)
        } catch (e: RuntimeException) {
        }
    }

    private fun pushMove(move: Move) {
        val description = board.describeMove(move)
        val moverWhite = board.whiteTurn
        history.add(board)
        board = board.played(move)
        if (myColor != null && moverWhite != myColor) {
            setStatus("Соперник сыграл: $description", OPP, 7)
            beep()
        } else {
            setStatus(if (myColor != null) "Ваш ход: $description" else "Ход: $description", GREEN, 4)
        }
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
        mode = if (geometry != null) Mode.BASELINE else if (calibAuto) Mode.AUTO else Mode.CALIBRATE
        overlay.calibrateMode = mode == Mode.CALIBRATE
        overlay.autoMode = mode == Mode.AUTO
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
        setStatus("Ход отменён. Расставьте фигуры или введите верный ход («Ход…»)", ORANGE, 8)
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
            Mode.AUTO -> {
                val what = if (startFen != null) "фигуры — как в выбранной позиции" else "фигуры — в начальной позиции"
                text = "Ищу доску… Поставьте доску целиком в кадр, $what, руки уберите"
                color = Color.WHITE
            }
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
