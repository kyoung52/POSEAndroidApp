package com.pose.optimizer

import android.graphics.Bitmap
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.MPImage

/** Own the camera bitmap until BOTH pose inference and feedback image encoding finish. */
class CameraFrame private constructor(val bitmap: Bitmap, val image: MPImage) : AutoCloseable {
    private var closed = false

    fun feedbackJpeg(landmarks: FloatArray): ByteArray {
        check(!closed && !bitmap.isRecycled) { "Camera frame was released before feedback encoding" }
        val indices = (0 until 33).filter {
            landmarks[it * 4 + 3] >= 0.5f && landmarks[it * 4].isFinite() && landmarks[it * 4 + 1].isFinite()
        }
        if (indices.isEmpty()) return GeminiClient.compressJpeg(bitmap)
        val xs = indices.map { landmarks[it * 4] }
        val ys = indices.map { landmarks[it * 4 + 1] }
        val padX = (xs.max() - xs.min()) * 0.15f + 0.03f
        val padY = (ys.max() - ys.min()) * 0.15f + 0.03f
        val left = ((xs.min() - padX) * bitmap.width).toInt().coerceIn(0, bitmap.width - 1)
        val top = ((ys.min() - padY) * bitmap.height).toInt().coerceIn(0, bitmap.height - 1)
        val right = ((xs.max() + padX) * bitmap.width).toInt().coerceIn(left + 1, bitmap.width)
        val bottom = ((ys.max() + padY) * bitmap.height).toInt().coerceIn(top + 1, bitmap.height)
        val crop = Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
        return try { GeminiClient.compressJpeg(crop) } finally { if (crop !== bitmap) crop.recycle() }
    }

    override fun close() {
        if (!closed) {
            closed = true
            image.close() // MediaPipe owns and recycles bitmap here.
        }
    }

    companion object {
        fun wrap(bitmap: Bitmap): CameraFrame = try {
            CameraFrame(bitmap, BitmapImageBuilder(bitmap).build())
        } catch (e: Exception) {
            bitmap.recycle()
            throw e
        }
    }
}
