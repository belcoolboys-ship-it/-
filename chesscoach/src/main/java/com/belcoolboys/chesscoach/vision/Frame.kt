package com.belcoolboys.chesscoach.vision

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sqrt

class Frame(val w: Int, val h: Int, val gray: FloatArray) {
    val edge: FloatArray by lazy { Frames.sobel(gray, w, h) }

    companion object {
        fun fromInts(data: IntArray, w: Int, h: Int): Frame =
            Frame(w, h, FloatArray(data.size) { data[it].toFloat() })
    }
}

object Frames {
    fun sobel(gray: FloatArray, w: Int, h: Int): FloatArray {
        val out = FloatArray(w * h)
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val i = y * w + x
                val gx = gray[i - w + 1] + 2 * gray[i + 1] + gray[i + w + 1] -
                    gray[i - w - 1] - 2 * gray[i - 1] - gray[i + w - 1]
                val gy = gray[i + w - 1] + 2 * gray[i + w] + gray[i + w + 1] -
                    gray[i - w - 1] - 2 * gray[i - w] - gray[i - w + 1]
                out[i] = sqrt((gx * gx + gy * gy).toDouble()).toFloat() / 4f
            }
        }
        return out
    }

    fun normalize(frame: Frame): Frame {
        var mean = 0.0
        for (v in frame.gray) mean += v
        mean /= frame.gray.size
        val k = 128.0 / max(mean, 1.0)
        return Frame(frame.w, frame.h, FloatArray(frame.gray.size) { (frame.gray[it] * k).toFloat() })
    }

    fun warp(src: Frame, topToCam: FloatArray, outSize: Int): Frame {
        val out = FloatArray(outSize * outSize)
        for (y in 0 until outSize) {
            for (x in 0 until outSize) {
                val px = x + 0.5f
                val py = y + 0.5f
                val w = topToCam[6] * px + topToCam[7] * py + topToCam[8]
                val sx = (topToCam[0] * px + topToCam[1] * py + topToCam[2]) / w - 0.5f
                val sy = (topToCam[3] * px + topToCam[4] * py + topToCam[5]) / w - 0.5f
                out[y * outSize + x] = bilinear(src, sx, sy)
            }
        }
        return Frame(outSize, outSize, out)
    }

    private fun bilinear(src: Frame, x: Float, y: Float): Float {
        val x0 = floor(x).toInt()
        val y0 = floor(y).toInt()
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

    fun downsample(gray: FloatArray, w: Int, h: Int, outW: Int, outH: Int): FloatArray {
        val out = FloatArray(outW * outH)
        for (oy in 0 until outH) {
            for (ox in 0 until outW) {
                val x0 = ox * w / outW
                val x1 = max((ox + 1) * w / outW, x0 + 1)
                val y0 = oy * h / outH
                val y1 = max((oy + 1) * h / outH, y0 + 1)
                var sum = 0f
                var n = 0
                for (y in y0 until y1) {
                    for (x in x0 until x1) {
                        sum += gray[y * w + x]
                        n++
                    }
                }
                out[oy * outW + ox] = sum / n
            }
        }
        return out
    }

    fun squareScores(a: Frame, b: Frame, margin: Int): FloatArray {
        require(a.w == b.w && a.h == b.h && a.w == a.h) { "Кадры должны быть одного квадратного размера" }
        val n = a.w
        val sq = n / 8
        val scores = FloatArray(64)
        for (square in 0..63) {
            val blockX = (square % 8) * sq
            val blockY = (7 - square / 8) * sq
            var sum = 0.0
            var count = 0
            for (y in blockY + margin until blockY + sq - margin) {
                for (x in blockX + margin until blockX + sq - margin) {
                    val i = y * n + x
                    sum += abs(a.gray[i] - b.gray[i]) + abs(a.edge[i] - b.edge[i])
                    count++
                }
            }
            scores[square] = (sum / count).toFloat()
        }
        return scores
    }

    fun rotate(frame: Frame, degrees: Int): Frame = when ((degrees % 360 + 360) % 360) {
        0 -> frame
        90 -> {
            val out = FloatArray(frame.gray.size)
            for (y in 0 until frame.h) {
                for (x in 0 until frame.w) {
                    out[x * frame.h + (frame.h - 1 - y)] = frame.gray[y * frame.w + x]
                }
            }
            Frame(frame.h, frame.w, out)
        }
        180 -> {
            val out = FloatArray(frame.gray.size)
            for (i in out.indices) out[i] = frame.gray[frame.gray.size - 1 - i]
            Frame(frame.w, frame.h, out)
        }
        270 -> {
            val out = FloatArray(frame.gray.size)
            for (y in 0 until frame.h) {
                for (x in 0 until frame.w) {
                    out[(frame.w - 1 - x) * frame.h + y] = frame.gray[y * frame.w + x]
                }
            }
            Frame(frame.h, frame.w, out)
        }
        else -> frame
    }

    fun scaleToWidth(src: Frame, targetW: Int): Frame {
        if (src.w == targetW) return src
        val targetH = max(1, Math.round(src.h.toFloat() * targetW / src.w).toInt())
        val out = FloatArray(targetW * targetH)
        val scaleX = src.w.toFloat() / targetW
        val scaleY = src.h.toFloat() / targetH
        for (y in 0 until targetH) {
            for (x in 0 until targetW) {
                out[y * targetW + x] = bilinear(src, (x + 0.5f) * scaleX - 0.5f, (y + 0.5f) * scaleY - 0.5f)
            }
        }
        return Frame(targetW, targetH, out)
    }
}

class Stability(private val settleMs: Long) {
    private var anchor: FloatArray? = null
    private var since = 0L
    private var acc: FloatArray? = null
    private var count = 0
    private var fired = false

    fun reset() {
        anchor = null
        since = 0L
        acc = null
        count = 0
        fired = false
    }

    fun isStill(now: Long): Boolean = anchor != null && now - since >= settleMs

    fun update(frame: Frame, now: Long): Frame? {
        val small = Frames.downsample(frame.gray, frame.w, frame.h, 64, 64)
        val a = anchor
        if (a == null || changedEnough(small, a)) {
            anchor = small
            since = now
            fired = false
            acc = frame.gray.copyOf()
            count = 1
            return null
        }
        if (fired) return null
        val sum = acc!!
        for (i in sum.indices) sum[i] += frame.gray[i]
        count++
        if (now - since >= settleMs) {
            fired = true
            return Frame(frame.w, frame.h, FloatArray(sum.size) { sum[it] / count })
        }
        return null
    }

    private fun changedEnough(a: FloatArray, b: FloatArray): Boolean {
        var changed = 0
        for (i in a.indices) if (abs(a[i] - b[i]) > 25) changed++
        return changed.toFloat() / a.size > 0.004f
    }
}
