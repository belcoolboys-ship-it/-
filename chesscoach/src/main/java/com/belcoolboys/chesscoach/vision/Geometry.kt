package com.belcoolboys.chesscoach.vision

import kotlin.math.abs

data class Point(val x: Float, val y: Float)

object Geometry {
    fun homography(src: List<Point>, dst: List<Point>): FloatArray {
        require(src.size == 4 && dst.size == 4) { "Нужны ровно 4 точки" }
        val a = Array(8) { DoubleArray(8) }
        val b = DoubleArray(8)
        for (i in 0..3) {
            val x = src[i].x.toDouble()
            val y = src[i].y.toDouble()
            val u = dst[i].x.toDouble()
            val v = dst[i].y.toDouble()
            val r1 = i * 2
            val r2 = r1 + 1
            a[r1][0] = x
            a[r1][1] = y
            a[r1][2] = 1.0
            a[r1][6] = -u * x
            a[r1][7] = -u * y
            b[r1] = u
            a[r2][3] = x
            a[r2][4] = y
            a[r2][5] = 1.0
            a[r2][6] = -v * x
            a[r2][7] = -v * y
            b[r2] = v
        }
        val h = solve(a, b)
        return floatArrayOf(
            h[0].toFloat(), h[1].toFloat(), h[2].toFloat(),
            h[3].toFloat(), h[4].toFloat(), h[5].toFloat(),
            h[6].toFloat(), h[7].toFloat(), 1f,
        )
    }

    private fun solve(a: Array<DoubleArray>, b: DoubleArray): DoubleArray {
        val n = 8
        for (col in 0 until n) {
            var pivot = col
            for (row in col + 1 until n) {
                if (abs(a[row][col]) > abs(a[pivot][col])) pivot = row
            }
            require(abs(a[pivot][col]) > 1e-12) { "Вырожденная геометрия доски" }
            if (pivot != col) {
                val tmp = a[pivot]
                a[pivot] = a[col]
                a[col] = tmp
                val tb = b[pivot]
                b[pivot] = b[col]
                b[col] = tb
            }
            for (row in col + 1 until n) {
                val f = a[row][col] / a[col][col]
                for (k in col until n) a[row][k] -= f * a[col][k]
                b[row] -= f * b[col]
            }
        }
        val x = DoubleArray(n)
        for (row in n - 1 downTo 0) {
            var s = b[row]
            for (k in row + 1 until n) s -= a[row][k] * x[k]
            x[row] = s / a[row][row]
        }
        return x
    }

    fun apply(h: FloatArray, p: Point): Point {
        val w = h[6] * p.x + h[7] * p.y + h[8]
        return Point(
            (h[0] * p.x + h[1] * p.y + h[2]) / w,
            (h[3] * p.x + h[4] * p.y + h[5]) / w,
        )
    }

    fun invert(h: FloatArray): FloatArray {
        val m00 = h[0].toDouble(); val m01 = h[1].toDouble(); val m02 = h[2].toDouble()
        val m10 = h[3].toDouble(); val m11 = h[4].toDouble(); val m12 = h[5].toDouble()
        val m20 = h[6].toDouble(); val m21 = h[7].toDouble(); val m22 = h[8].toDouble()
        val c00 = m11 * m22 - m12 * m21
        val c01 = m12 * m20 - m10 * m22
        val c02 = m10 * m21 - m11 * m20
        val det = m00 * c00 + m01 * c01 + m02 * c02
        require(abs(det) > 1e-12) { "Невозможно инвертировать преобразование" }
        val c10 = m02 * m21 - m01 * m22
        val c11 = m00 * m22 - m02 * m20
        val c12 = m01 * m20 - m00 * m21
        val c20 = m01 * m12 - m02 * m11
        val c21 = m02 * m10 - m00 * m12
        val c22 = m00 * m11 - m01 * m10
        return floatArrayOf(
            (c00 / det).toFloat(), (c10 / det).toFloat(), (c20 / det).toFloat(),
            (c01 / det).toFloat(), (c11 / det).toFloat(), (c21 / det).toFloat(),
            (c02 / det).toFloat(), (c12 / det).toFloat(), (c22 / det).toFloat(),
        )
    }
}

class BoardGeometry(val corners: List<Point>, val outSize: Int) {
    val camToTop: FloatArray
    val topToCam: FloatArray

    init {
        require(corners.size == 4) { "Нужны углы a1, h1, h8, a8" }
        val n = outSize.toFloat()
        val dst = listOf(Point(0f, n), Point(n, n), Point(n, 0f), Point(0f, 0f))
        camToTop = Geometry.homography(corners, dst)
        topToCam = Geometry.invert(camToTop)
    }

    fun toCamera(p: Point): Point = Geometry.apply(topToCam, p)

    fun toTop(p: Point): Point = Geometry.apply(camToTop, p)

    fun squareCenter(sq: Int): Point {
        val cell = outSize / 8.0f
        return toCamera(Point((fileOf(sq) + 0.5f) * cell, (7 - rankOf(sq) + 0.5f) * cell))
    }

    fun squarePolygon(sq: Int): List<Point> {
        val cell = outSize / 8.0f
        val x = fileOf(sq) * cell
        val y = (7 - rankOf(sq)) * cell
        return listOf(
            toCamera(Point(x, y)),
            toCamera(Point(x + cell, y)),
            toCamera(Point(x + cell, y + cell)),
            toCamera(Point(x, y + cell)),
        )
    }

    fun gridLines(): List<Pair<Point, Point>> {
        val cell = outSize / 8.0f
        val lines = ArrayList<Pair<Point, Point>>(18)
        for (i in 0..8) {
            val v = i * cell
            lines.add(toCamera(Point(v, 0f)) to toCamera(Point(v, outSize.toFloat())))
            lines.add(toCamera(Point(0f, v)) to toCamera(Point(outSize.toFloat(), v)))
        }
        return lines
    }
}

private fun fileOf(sq: Int) = sq % 8
private fun rankOf(sq: Int) = sq / 8
