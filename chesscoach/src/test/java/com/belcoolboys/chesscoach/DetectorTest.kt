package com.belcoolboys.chesscoach

import com.belcoolboys.chesscoach.chess.Board
import com.belcoolboys.chesscoach.vision.Cv
import com.belcoolboys.chesscoach.vision.Detector
import com.belcoolboys.chesscoach.vision.Frame
import com.belcoolboys.chesscoach.vision.Geometry
import com.belcoolboys.chesscoach.vision.Point
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DetectorTest {

    private fun renderBoard(rotate180: Boolean = false): Frame {
        val n = Detector.GRID_W
        val cell = n / 8f
        var img = FloatArray(n * n)
        for (y in 0 until n) {
            for (x in 0 until n) {
                val row = (y / cell).toInt()
                val col = (x / cell).toInt()
                img[y * n + x] = if ((row + col) % 2 == 0) 200f else 80f
            }
        }
        fun piece(row: Int, col: Int, white: Boolean) {
            val cx = col * cell + cell / 2
            val cy = row * cell + cell / 2
            val value = if (white) 240f else 20f
            val r = cell * 0.32f
            for (y in 0 until n) {
                for (x in 0 until n) {
                    val dx = x + 0.5f - cx
                    val dy = y + 0.5f - cy
                    if (dx * dx + dy * dy < r * r) img[y * n + x] = value
                }
            }
        }
        for (col in 0..7) {
            piece(0, col, false)
            piece(1, col, false)
            piece(6, col, true)
            piece(7, col, true)
        }
        if (rotate180) {
            val out = FloatArray(img.size)
            for (i in out.indices) out[i] = img[img.size - 1 - i]
            img = out
        }
        return Frame(n, n, img)
    }

    private fun bilinear(src: Frame, x: Float, y: Float): Float {
        val x0 = x.toInt()
        val y0 = y.toInt()
        val fx = x - x0
        val fy = y - y0
        fun at(xx: Int, yy: Int): Float {
            val cx = xx.coerceIn(0, src.w - 1)
            val cy = yy.coerceIn(0, src.h - 1)
            return src.gray[cy * src.w + cx]
        }
        val top = at(x0, y0) * (1 - fx) + at(x0 + 1, y0) * fx
        val bottom = at(x0, y0 + 1) * (1 - fx) + at(x0 + 1, y0 + 1) * fx
        return top * (1 - fy) + bottom * fy
    }

    private fun renderCamera(
        board: Frame,
        quad: List<Point>,
        camW: Int = 640,
        camH: Int = 480,
    ): Pair<Frame, (Point) -> Point> {
        val n = Detector.GRID_W.toFloat()
        val gridCorners = listOf(Point(0f, 0f), Point(n, 0f), Point(n, n), Point(0f, n))
        val H = Geometry.homography(gridCorners, quad)
        val Hinv = Geometry.invert(H)
        val out = FloatArray(camW * camH) { 120f }
        for (y in 0 until camH) {
            for (x in 0 until camW) {
                val p = Geometry.apply(Hinv, Point(x + 0.5f, y + 0.5f))
                if (p.x >= 0.5f && p.y >= 0.5f && p.x < n - 0.5f && p.y < n - 0.5f) {
                    out[y * camW + x] = bilinear(board, p.x - 0.5f, p.y - 0.5f)
                }
            }
        }
        return Frame(camW, camH, out) to { p: Point -> Geometry.apply(H, p) }
    }

    private val quad = listOf(Point(150f, 60f), Point(560f, 90f), Point(520f, 420f), Point(120f, 380f))

    private fun assertCorners(actual: List<Point>, expected: List<Point>, tolerance: Float = 30f) {
        for (i in 0..3) {
            val d = Cv.dist(actual[i], expected[i])
            assertTrue("угол $i: ожидали ${expected[i]}, получили ${actual[i]} (дистанция $d)", d < tolerance)
        }
    }

    @Test
    fun detectsBoardInInitialPosition() {
        val (camera, toCamera) = renderCamera(renderBoard(false), quad)
        val detected = Detector.detectBoard(camera, Detector.piecePolarity(Board.start()))
        assertNotNull("доска не найдена", detected)
        val expected = listOf(
            toCamera(Point(0f, 480f)),
            toCamera(Point(480f, 480f)),
            toCamera(Point(480f, 0f)),
            toCamera(Point(0f, 0f)),
        )
        assertCorners(detected!!.corners, expected)
    }

    @Test
    fun detectsBoardRotated180() {
        val (camera, toCamera) = renderCamera(renderBoard(true), quad)
        val detected = Detector.detectBoard(camera, Detector.piecePolarity(Board.start()))
        assertNotNull("доска не найдена", detected)
        val expected = listOf(
            toCamera(Point(480f, 0f)),
            toCamera(Point(0f, 0f)),
            toCamera(Point(0f, 480f)),
            toCamera(Point(480f, 480f)),
        )
        assertCorners(detected!!.corners, expected)
    }

    @Test
    fun noBoardOnUniformFrame() {
        val camera = Frame(640, 480, FloatArray(640 * 480) { 120f })
        assertNull(Detector.detectBoard(camera, Detector.piecePolarity(Board.start())))
    }
}
