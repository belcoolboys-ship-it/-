package com.belcoolboys.chesscoach.vision

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.sqrt

object Cv {
    fun gaussianBlur(src: Frame, ksize: Int = 5): Frame {
        val sigma = 0.3 * ((ksize - 1) * 0.5 - 1) + 0.8
        val kernel = DoubleArray(ksize) { i ->
            val x = i - (ksize - 1) / 2.0
            exp(-x * x / (2 * sigma * sigma))
        }
        val sum = kernel.sum()
        for (i in kernel.indices) kernel[i] /= sum
        val radius = ksize / 2
        val w = src.w
        val h = src.h
        val tmp = FloatArray(w * h)
        val out = FloatArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var acc = 0.0
                for (k in -radius..radius) {
                    val xx = (x + k).coerceIn(0, w - 1)
                    acc += kernel[k + radius] * src.gray[y * w + xx]
                }
                tmp[y * w + x] = acc.toFloat()
            }
        }
        for (y in 0 until h) {
            for (x in 0 until w) {
                var acc = 0.0
                for (k in -radius..radius) {
                    val yy = (y + k).coerceIn(0, h - 1)
                    acc += kernel[k + radius] * tmp[yy * w + x]
                }
                out[y * w + x] = acc.toFloat()
            }
        }
        return Frame(w, h, out)
    }

    fun canny(src: Frame, low: Double, high: Double): BooleanArray {
        val w = src.w
        val h = src.h
        val g = src.gray
        val mag = FloatArray(w * h)
        val dir = IntArray(w * h)
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val i = y * w + x
                val gx = g[i - w + 1] + 2 * g[i + 1] + g[i + w + 1] -
                    g[i - w - 1] - 2 * g[i - 1] - g[i + w - 1]
                val gy = g[i + w - 1] + 2 * g[i + w] + g[i + w + 1] -
                    g[i - w - 1] - 2 * g[i - w] - g[i - w + 1]
                mag[i] = sqrt(gx * gx + gy * gy)
                var angle = atan2(gy.toDouble(), gx.toDouble())
                if (angle < 0) angle += Math.PI
                dir[i] = when {
                    angle < Math.PI / 8 || angle >= 7 * Math.PI / 8 -> 0
                    angle < 3 * Math.PI / 8 -> 1
                    angle < 5 * Math.PI / 8 -> 2
                    else -> 3
                }
            }
        }
        val suppressed = FloatArray(w * h)
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val i = y * w + x
                val m = mag[i]
                if (m == 0f) continue
                val (ax, ay, bx, by) = when (dir[i]) {
                    0 -> intArrayOf(x - 1, y, x + 1, y)
                    1 -> intArrayOf(x - 1, y - 1, x + 1, y + 1)
                    2 -> intArrayOf(x, y - 1, x, y + 1)
                    else -> intArrayOf(x + 1, y - 1, x - 1, y + 1)
                }
                if (m >= mag[ay * w + ax] && m >= mag[by * w + bx]) suppressed[i] = m
            }
        }
        val out = BooleanArray(w * h)
        val stack = ArrayDeque<Int>()
        for (i in 0 until w * h) {
            if (suppressed[i] >= high) {
                out[i] = true
                stack.add(i)
            }
        }
        while (stack.isNotEmpty()) {
            val i = stack.removeLast()
            val x = i % w
            val y = i / w
            for (dy in -1..1) {
                for (dx in -1..1) {
                    val nx = x + dx
                    val ny = y + dy
                    if (nx !in 0 until w || ny !in 0 until h) continue
                    val ni = ny * w + nx
                    if (!out[ni] && suppressed[ni] >= low) {
                        out[ni] = true
                        stack.add(ni)
                    }
                }
            }
        }
        return out
    }

    fun otsuThreshold(src: Frame): Float {
        val hist = IntArray(256)
        for (v in src.gray) hist[v.toInt().coerceIn(0, 255)]++
        val total = src.gray.size
        var sum = 0.0
        for (i in 0..255) sum += i * hist[i]
        var sumB = 0.0
        var wB = 0
        var best = -1.0
        var threshold = 0
        for (i in 0..255) {
            wB += hist[i]
            if (wB == 0) continue
            val wF = total - wB
            if (wF == 0) break
            sumB += i * hist[i]
            val mB = sumB / wB
            val mF = (sum - sumB) / wF
            val between = wB.toDouble() * wF * (mB - mF) * (mB - mF)
            if (between > best) {
                best = between
                threshold = i
            }
        }
        return threshold.toFloat()
    }

    fun dilate(mask: BooleanArray, w: Int, h: Int, ksize: Int, iterations: Int = 1): BooleanArray {
        var current = mask.copyOf()
        val radius = ksize / 2
        repeat(iterations) {
            val next = BooleanArray(w * h)
            for (y in 0 until h) {
                for (x in 0 until w) {
                    if (!current[y * w + x]) continue
                    for (dy in -radius..radius) {
                        for (dx in -radius..radius) {
                            val nx = x + dx
                            val ny = y + dy
                            if (nx in 0 until w && ny in 0 until h) next[ny * w + nx] = true
                        }
                    }
                }
            }
            current = next
        }
        return current
    }

    fun erode(mask: BooleanArray, w: Int, h: Int, ksize: Int): BooleanArray {
        val radius = ksize / 2
        val out = BooleanArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var all = true
                for (dy in -radius..radius) {
                    for (dx in -radius..radius) {
                        val nx = x + dx
                        val ny = y + dy
                        if (nx !in 0 until w || ny !in 0 until h || !mask[ny * w + nx]) {
                            all = false
                        }
                    }
                }
                out[y * w + x] = all
            }
        }
        return out
    }

    fun close(mask: BooleanArray, w: Int, h: Int, ksize: Int): BooleanArray =
        erode(dilate(mask, w, h, ksize), w, h, ksize)

    fun componentHulls(mask: BooleanArray, w: Int, h: Int): List<List<Point>> {
        val visited = BooleanArray(w * h)
        val result = ArrayList<List<Point>>()
        val stack = ArrayDeque<Int>()
        for (start in 0 until w * h) {
            if (!mask[start] || visited[start]) continue
            val points = ArrayList<Point>()
            stack.add(start)
            visited[start] = true
            while (stack.isNotEmpty()) {
                val i = stack.removeLast()
                val x = i % w
                val y = i / w
                var boundary = false
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nx = x + dx
                        val ny = y + dy
                        if (nx !in 0 until w || ny !in 0 until h || !mask[ny * w + nx]) {
                            boundary = true
                            continue
                        }
                        val ni = ny * w + nx
                        if (!visited[ni]) {
                            visited[ni] = true
                            stack.add(ni)
                        }
                    }
                }
                if (boundary) points.add(Point(x.toFloat(), y.toFloat()))
            }
            if (points.size >= 3) result.add(convexHull(points))
        }
        return result
    }

    fun convexHull(points: List<Point>): List<Point> {
        val pts = points.sortedWith(compareBy<Point> { it.x }.thenBy { it.y })
        if (pts.size <= 2) return pts
        val lower = ArrayList<Point>()
        for (p in pts) {
            while (lower.size >= 2 && cross(lower[lower.size - 2], lower[lower.size - 1], p) <= 0f) {
                lower.removeAt(lower.size - 1)
            }
            lower.add(p)
        }
        val upper = ArrayList<Point>()
        for (p in pts.asReversed()) {
            while (upper.size >= 2 && cross(upper[upper.size - 2], upper[upper.size - 1], p) <= 0f) {
                upper.removeAt(upper.size - 1)
            }
            upper.add(p)
        }
        lower.removeAt(lower.size - 1)
        upper.removeAt(upper.size - 1)
        lower.addAll(upper)
        return lower
    }

    private fun cross(o: Point, a: Point, b: Point): Float =
        (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)

    fun dist(a: Point, b: Point): Float = sqrt((a.x - b.x) * (a.x - b.x) + (a.y - b.y) * (a.y - b.y))

    fun perimeter(points: List<Point>): Float {
        var sum = 0f
        for (i in points.indices) sum += dist(points[i], points[(i + 1) % points.size])
        return sum
    }

    fun polyArea(points: List<Point>): Float {
        var sum = 0.0
        for (i in points.indices) {
            val a = points[i]
            val b = points[(i + 1) % points.size]
            sum += a.x.toDouble() * b.y - b.x.toDouble() * a.y
        }
        return (abs(sum) / 2).toFloat()
    }

    fun approxPolyDP(points: List<Point>, epsilon: Float): List<Point> {
        if (points.size <= 3) return points
        var far = 0
        var maxD = -1f
        for (i in points.indices) {
            val d = dist(points[0], points[i])
            if (d > maxD) {
                maxD = d
                far = i
            }
        }
        if (far == 0) return points
        val chain1 = points.subList(0, far + 1)
        val chain2 = points.subList(far, points.size) + points[0]
        val dp1 = douglasPeucker(chain1, epsilon)
        val dp2 = douglasPeucker(chain2, epsilon)
        return dp1.dropLast(1) + dp2.dropLast(1)
    }

    private fun douglasPeucker(points: List<Point>, epsilon: Float): List<Point> {
        if (points.size <= 2) return points
        var maxD = 0f
        var index = 0
        val a = points.first()
        val b = points.last()
        for (i in 1 until points.size - 1) {
            val d = segmentDist(points[i], a, b)
            if (d > maxD) {
                maxD = d
                index = i
            }
        }
        if (maxD > epsilon) {
            val left = douglasPeucker(points.subList(0, index + 1), epsilon)
            val right = douglasPeucker(points.subList(index, points.size), epsilon)
            return left.dropLast(1) + right
        }
        return listOf(a, b)
    }

    private fun segmentDist(p: Point, a: Point, b: Point): Float {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val len2 = dx * dx + dy * dy
        if (len2 == 0f) return dist(p, a)
        val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / len2).coerceIn(0f, 1f)
        return dist(p, Point(a.x + t * dx, a.y + t * dy))
    }

    fun orderQuad(points: List<Point>): List<Point> {
        val cx = points.map { it.x }.average().toFloat()
        val cy = points.map { it.y }.average().toFloat()
        val sorted = points.sortedBy { atan2((it.y - cy).toDouble(), (it.x - cx).toDouble()) }
        val start = sorted.indices.minByOrNull { sorted[it].x + sorted[it].y } ?: 0
        return sorted.subList(start, sorted.size) + sorted.subList(0, start)
    }

    fun quadOk(q: List<Point>): Boolean {
        if (q.size != 4) return false
        val sides = (0..3).map { i -> dist(q[i], q[(i + 1) % 4]) }
        if (sides.min()!! < 30f || sides.max()!! / sides.min()!! > 3.0f) return false
        for (i in 0..3) {
            val a = Point(q[(i + 3) % 4].x - q[i].x, q[(i + 3) % 4].y - q[i].y)
            val b = Point(q[(i + 1) % 4].x - q[i].x, q[(i + 1) % 4].y - q[i].y)
            val dot = (a.x * b.x + a.y * b.y) / (dist(Point(0f, 0f), a) * dist(Point(0f, 0f), b) + 1e-9f)
            if (abs(dot) > 0.82f) return false
        }
        var sign = 0
        for (i in 0..3) {
            val a = q[i]
            val b = q[(i + 1) % 4]
            val c = q[(i + 2) % 4]
            val cr = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
            val s = if (cr > 0f) 1 else if (cr < 0f) -1 else 0
            if (s != 0) {
                if (sign == 0) sign = s else if (s != sign) return false
            }
        }
        return true
    }
}
