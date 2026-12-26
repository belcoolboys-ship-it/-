package com.belcoolboys.chesscoach.vision

import com.belcoolboys.chesscoach.chess.Board
import com.belcoolboys.chesscoach.chess.isWhitePiece
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

data class DetectedBoard(val corners: List<Point>, val quality: Float)

object Detector {
    const val DET_W = 640
    const val GRID_W = 480

    private val PAR = FloatArray(64) { i ->
        if ((i / 8 + i % 8) % 2 == 0) 1f else -1f
    }

    private val RING: List<Point> = run {
        val pts = ArrayList<Point>()
        for (u in listOf(0.14f, 0.5f, 0.86f)) {
            for (v in listOf(0.14f, 0.5f, 0.86f)) {
                if (u == 0.5f && v == 0.5f) continue
                pts.add(Point(u, v))
            }
        }
        for (p in listOf(
            Point(0.3f, 0.14f), Point(0.7f, 0.14f), Point(0.3f, 0.86f), Point(0.7f, 0.86f),
            Point(0.14f, 0.3f), Point(0.14f, 0.7f), Point(0.86f, 0.3f), Point(0.86f, 0.7f),
        )) pts.add(p)
        pts
    }

    private val CENTRE: List<Point> = run {
        val pts = ArrayList<Point>()
        for (a in listOf(-0.12f, 0f, 0.12f)) {
            for (b in listOf(-0.12f, 0f, 0.12f)) pts.add(Point(0.5f + a, 0.5f + b))
        }
        pts
    }

    fun piecePolarity(board: Board): FloatArray {
        val pol = FloatArray(64)
        for (sq in 0..63) {
            val p = board.squares[sq]
            if (p != 0) pol[sq] = if (isWhitePiece(p)) 1f else -1f
        }
        return pol
    }

    private fun median(values: FloatArray): Float {
        values.sort()
        val n = values.size
        return if (n % 2 == 1) values[n / 2] else (values[n / 2 - 1] + values[n / 2]) / 2f
    }

    private fun cellValues(G: Frame, box: FloatArray, pts: List<Point>): FloatArray {
        val x0 = box[0]
        val y0 = box[1]
        val cw = (box[2] - x0) / 8f
        val ch = (box[3] - y0) / 8f
        val V = FloatArray(64)
        val values = FloatArray(pts.size)
        for (row in 0..7) {
            for (col in 0..7) {
                for ((i, pt) in pts.withIndex()) {
                    val x = (x0 + (col + pt.x) * cw).toInt().coerceIn(0, G.w - 1)
                    val y = (y0 + (row + pt.y) * ch).toInt().coerceIn(0, G.h - 1)
                    values[i] = G.gray[y * G.w + x]
                }
                V[row * 8 + col] = median(values)
            }
        }
        return V
    }

    private fun gridScore(V: FloatArray): Pair<Double, Double> {
        val mean = V.average()
        var devSum = 0.0
        var pos = 0
        var neg = 0
        for (i in 0..63) {
            val d = PAR[i] * (V[i] - mean)
            devSum += d
            if (d > 0) pos++ else if (d < 0) neg++
        }
        return Pair(abs(devSum / 64), max(pos, neg) / 64.0)
    }

    private fun fitGrid(G: Frame): Pair<FloatArray, Double> {
        val W = G.w.toDouble()
        val lo = -0.02 * W
        val hi = 0.105 * W
        val vals = (0..8).map { lo + (hi - lo) * it / 8 }
        var box = doubleArrayOf(0.0, 0.0, W, W)

        fun inside(b: DoubleArray): Boolean =
            lo <= b[0] && b[0] <= hi && lo <= b[1] && b[1] <= hi &&
                W - hi <= b[2] && b[2] <= W - lo && W - hi <= b[3] && b[3] <= W - lo

        fun score(b: DoubleArray): Double {
            val fb = FloatArray(4) { b[it].toFloat() }
            val (c, ag) = gridScore(cellValues(G, fb, RING))
            return c * ag * ag
        }

        var best = score(box)
        for ((i0, i1) in listOf(0 to 2, 1 to 3, 0 to 2)) {
            for (a in vals) {
                for (c in vals) {
                    val b = box.copyOf()
                    b[i0] = a
                    b[i1] = W - c
                    val sc = score(b)
                    if (sc > best) {
                        best = sc
                        box = b
                    }
                }
            }
        }
        for (step in listOf(3.0, 1.5, 0.75)) {
            repeat(2) {
                for (i in 0..3) {
                    for (d in listOf(-step, step)) {
                        val b = box.copyOf()
                        b[i] += d
                        if (inside(b)) {
                            val sc = score(b)
                            if (sc > best) {
                                best = sc
                                box = b
                            }
                        }
                    }
                }
            }
        }
        return Pair(FloatArray(4) { box[it].toFloat() }, best)
    }

    private data class FitResult(val score: Double, val box: FloatArray, val H: FloatArray, val G: Frame)

    private fun centroid(quad: List<Point>): Point =
        Point(quad.map { it.x }.average().toFloat(), quad.map { it.y }.average().toFloat())

    private fun fitQuad(gray: Frame, quad: List<Point>, grows: List<Float>): FitResult? {
        val n = GRID_W.toFloat()
        val dst = listOf(Point(0f, 0f), Point(n, 0f), Point(n, n), Point(0f, n))
        val c0 = centroid(quad)
        var best: FitResult? = null
        for (grow in grows) {
            val q = quad.map { Point(c0.x + (it.x - c0.x) * grow, c0.y + (it.y - c0.y) * grow) }
            val H = Geometry.homography(q, dst)
            val G = Frames.warpRect(gray, Geometry.invert(H), GRID_W, GRID_W)
            val (box, sc) = fitGrid(G)
            if (best == null || sc > best.score) best = FitResult(sc, box, H, G)
        }
        return best
    }

    private fun rot90CCW(m: FloatArray): FloatArray {
        val out = FloatArray(64)
        for (i in 0..7) {
            for (j in 0..7) out[i * 8 + j] = m[j * 8 + (7 - i)]
        }
        return out
    }

    private fun evaluateQuad(gray: Frame, quad: List<Point>, polarity: FloatArray): DetectedBoard? {
        val f1 = fitQuad(gray, quad, listOf(1f, 1.08f)) ?: return null
        val m = 0.1f * (f1.box[2] - f1.box[0])
        val expanded = listOf(
            Point(f1.box[0] - m, f1.box[1] - m),
            Point(f1.box[2] + m, f1.box[1] - m),
            Point(f1.box[2] + m, f1.box[3] + m),
            Point(f1.box[0] - m, f1.box[3] + m),
        )
        val quad2 = expanded.map { Geometry.apply(Geometry.invert(f1.H), it) }
        val f2 = fitQuad(gray, quad2, listOf(1f))
        val best = if (f2 != null && f2.score >= f1.score) f2 else f1
        val box = best.box
        val x0 = box[0]
        val y0 = box[1]
        val x1 = box[2]
        val y1 = box[3]
        val ratio = (x1 - x0) / max(1f, y1 - y0)
        if (ratio <= 0.75f || ratio >= 1.33f || (x1 - x0) < 0.6f * GRID_W) return null
        val V = cellValues(best.G, box, RING)
        val (contrast, agree) = gridScore(V)
        if (contrast < 7 || agree < 0.8) return null
        val centres = cellValues(best.G, box, CENTRE)
        val D = FloatArray(64) { centres[it] - V[it] }
        val Pimg = FloatArray(64) { polarity[(7 - it / 8) * 8 + it % 8] }
        val sc0 = FloatArray(4)
        val sc1 = FloatArray(4)
        val good = ArrayList<Int>()
        var Vk = V
        var Dk = D
        for (k in 0..3) {
            if (k > 0) {
                Vk = rot90CCW(Vk)
                Dk = rot90CCW(Dk)
            }
            val avg = Vk.average()
            var s0 = 0.0
            var s1 = 0.0
            for (i in 0..63) {
                s0 += PAR[i] * (Vk[i] - avg)
                s1 += Pimg[i] * Dk[i]
            }
            sc0[k] = (s0 / 64).toFloat()
            sc1[k] = (s1 / 64).toFloat()
            if (sc0[k] > 0.5f * contrast) good.add(k)
        }
        if (good.isEmpty()) return null
        val k = good.maxByOrNull { sc1[it] }!!
        if (Pimg.map { abs(it) }.sum() >= 4 && good.size == 2) {
            val other = good.first { it != k }
            if (sc1[k] - sc1[other] < 1.5f) return null
        }
        val Hinv = Geometry.invert(best.H)
        val C = listOf(Point(x0, y0), Point(x1, y0), Point(x1, y1), Point(x0, y1))
            .map { Geometry.apply(Hinv, it) }
        val corners = listOf(C[(3 + k) % 4], C[(2 + k) % 4], C[(1 + k) % 4], C[k % 4])
        return DetectedBoard(corners, (contrast * agree).toFloat())
    }

    private fun hullToQuad(hull: List<Point>): List<Point>? {
        val peri = Cv.perimeter(hull)
        for (eps in listOf(0.01f, 0.015f, 0.02f, 0.03f, 0.04f, 0.05f, 0.07f, 0.09f)) {
            val ap = Cv.approxPolyDP(hull, eps * peri)
            if (ap.size == 4) return ap
            if (ap.size < 4) return null
        }
        return null
    }

    private fun candidateQuads(gray: Frame): List<List<Point>> {
        val w = gray.w
        val h = gray.h
        val edges = Cv.dilate(Cv.canny(gray, 35.0, 110.0), w, h, 3, 2)
        val t = Cv.otsuThreshold(gray)
        val otsu = BooleanArray(w * h) { gray.gray[it] > t }
        val invOtsu = BooleanArray(w * h) { !otsu[it] }
        val diag = sqrt((w * w + h * h).toFloat())
        val quads = ArrayList<List<Point>>()
        for (mask in listOf(edges, otsu, invOtsu)) {
            val closed = Cv.close(mask, w, h, 5)
            val hulls = Cv.componentHulls(closed, w, h)
            val sorted = hulls.sortedByDescending { Cv.polyArea(it) }.take(5)
            for (hull in sorted) {
                val area = Cv.polyArea(hull)
                if (area <= 0.08f * h * w || area >= 0.97f * h * w) continue
                val q0 = hullToQuad(hull) ?: continue
                val q = Cv.orderQuad(q0)
                if (!Cv.quadOk(q)) continue
                val farEnough = quads.all { other ->
                    q.indices.map { Cv.dist(q[it], other[it]) }.average() > 0.03 * diag.toDouble()
                }
                if (farEnough) quads.add(q)
            }
        }
        return quads.take(8)
    }

    fun detectBoard(frame: Frame, polarity: FloatArray): DetectedBoard? {
        val s = if (max(frame.w, frame.h) > DET_W) DET_W.toFloat() / max(frame.w, frame.h) else 1f
        val small = if (s != 1f) {
            Frames.scale(frame, (frame.w * s).toInt(), (frame.h * s).toInt())
        } else {
            frame
        }
        val gray = Cv.gaussianBlur(small, 5)
        var best: DetectedBoard? = null
        for (quad in candidateQuads(gray)) {
            val res = evaluateQuad(gray, quad, polarity) ?: continue
            if (best == null || res.quality > best.quality) best = res
        }
        return best?.let {
            DetectedBoard(it.corners.map { p -> Point(p.x / s, p.y / s) }, it.quality)
        }
    }
}
