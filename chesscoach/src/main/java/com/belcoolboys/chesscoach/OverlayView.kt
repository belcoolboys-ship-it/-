package com.belcoolboys.chesscoach

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.belcoolboys.chesscoach.chess.Move
import com.belcoolboys.chesscoach.vision.BoardGeometry
import com.belcoolboys.chesscoach.vision.Point
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class OverlayView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    var geometry: BoardGeometry? = null
    var clicks: List<Point> = emptyList()
    var calibrateMode: Boolean = false
    var confirmMode: Boolean = false
    var autoMode: Boolean = false
    var foundQuad: List<Point>? = null
    var hint: Move? = null
    var cameraSize: Pair<Int, Int>? = null
    var onCornerTapped: ((Point) -> Unit)? = null

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.YELLOW
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val pointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.RED
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.RED
        textSize = 44f
    }
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(0, 160, 0)
        style = Paint.Style.STROKE
        strokeWidth = 14f
        strokeCap = Paint.Cap.ROUND
    }
    private val fromFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(0, 215, 255)
        alpha = 90
    }
    private val toFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(0, 200, 0)
        alpha = 90
    }

    private fun scaleAndOffset(): Triple<Float, Float, Float> {
        val cs = cameraSize ?: return Triple(1f, 0f, 0f)
        val scale = min(width.toFloat() / cs.first, height.toFloat() / cs.second)
        val offX = (width - cs.first * scale) / 2
        val offY = (height - cs.second * scale) / 2
        return Triple(scale, offX, offY)
    }

    private fun viewToCamera(x: Float, y: Float): Point? {
        val cs = cameraSize ?: return null
        val (scale, offX, offY) = scaleAndOffset()
        val px = (x - offX) / scale
        val py = (y - offY) / scale
        if (px !in 0f..cs.first.toFloat() || py !in 0f..cs.second.toFloat()) return null
        return Point(px, py)
    }

    private fun cameraToView(p: Point): Point {
        val (scale, offX, offY) = scaleAndOffset()
        return Point(p.x * scale + offX, p.y * scale + offY)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_DOWN && calibrateMode) {
            val p = viewToCamera(event.x, event.y)
            if (p != null) onCornerTapped?.invoke(p)
        }
        return true
    }

    private fun polyPath(points: List<Point>): Path {
        val path = Path()
        points.forEachIndexed { i, p ->
            if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
        }
        path.close()
        return path
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (autoMode) {
            val quad = foundQuad
            if (quad != null && quad.size == 4) {
                canvas.drawPath(polyPath(quad.map { cameraToView(it) }), gridPaint)
            }
            return
        }
        val geo = geometry
        if (geo != null) {
            for ((a, b) in geo.gridLines()) {
                val va = cameraToView(a)
                val vb = cameraToView(b)
                canvas.drawLine(va.x, va.y, vb.x, vb.y, gridPaint)
            }
            if (confirmMode) {
                val names = listOf("a1", "h1", "h8", "a8")
                for ((i, c) in geo.corners.withIndex()) {
                    val v = cameraToView(c)
                    canvas.drawText(names[i], v.x + 16, v.y - 16, textPaint)
                }
            }
            val mv = hint
            if (mv != null) {
                val fromPoly = geo.squarePolygon(mv.from).map { cameraToView(it) }
                val toPoly = geo.squarePolygon(mv.to).map { cameraToView(it) }
                canvas.drawPath(polyPath(fromPoly), fromFill)
                canvas.drawPath(polyPath(toPoly), toFill)
                val from = cameraToView(geo.squareCenter(mv.from))
                val to = cameraToView(geo.squareCenter(mv.to))
                canvas.drawLine(from.x, from.y, to.x, to.y, arrowPaint)
                val angle = atan2(to.y - from.y, to.x - from.x)
                val head = 48f
                for (delta in listOf(0.45f, -0.45f)) {
                    canvas.drawLine(
                        to.x, to.y,
                        to.x - head * cos(angle + delta),
                        to.y - head * sin(angle + delta),
                        arrowPaint,
                    )
                }
            }
        }
        val names = listOf("a1", "h1", "h8", "a8")
        for ((i, c) in clicks.withIndex()) {
            val v = cameraToView(c)
            canvas.drawCircle(v.x, v.y, 14f, pointPaint)
            canvas.drawText(names.getOrElse(i) { "?" }, v.x + 16, v.y - 16, textPaint)
        }
    }
}
