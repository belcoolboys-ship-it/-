package com.belcoolboys.chesscoach.vision

import android.graphics.ImageFormat
import androidx.camera.core.ImageProxy

object AndroidFrames {
    fun fromImageProxy(proxy: ImageProxy, targetWidth: Int): Frame? {
        if (proxy.format != ImageFormat.YUV_420_888) return null
        val w = proxy.width
        val h = proxy.height
        val plane = proxy.planes[0]
        val data = IntArray(w * h)
        if (plane.pixelStride == 1) {
            val rowBytes = ByteArray(w)
            for (row in 0 until h) {
                val src = plane.buffer.duplicate()
                src.position(row * plane.rowStride)
                src.get(rowBytes)
                for (col in 0 until w) data[row * w + col] = rowBytes[col].toInt() and 0xFF
            }
        } else {
            val buffer = plane.buffer
            for (row in 0 until h) {
                for (col in 0 until w) {
                    val index = row * plane.rowStride + col * plane.pixelStride
                    data[row * w + col] = buffer.get(index).toInt() and 0xFF
                }
            }
        }
        var frame = Frame.fromInts(data, w, h)
        frame = Frames.rotate(frame, proxy.imageInfo.rotationDegrees)
        frame = Frames.scaleToWidth(frame, targetWidth)
        return frame
    }
}
