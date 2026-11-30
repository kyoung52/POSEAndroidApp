package com.pose.optimizer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

class OverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val pointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2D6A4F")
        style = Paint.Style.FILL
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1B4332")
        strokeWidth = 5f
        style = Paint.Style.STROKE
    }

    @Volatile
    private var points: List<Pair<Float, Float>> = emptyList()
    private var imageWidth = 1
    private var imageHeight = 1
    private var mirrored = false

    fun setLandmarks(normalizedXy: List<Pair<Float, Float>>, sourceWidth: Int, sourceHeight: Int, mirror: Boolean = false) {
        points = normalizedXy
        imageWidth = sourceWidth
        imageHeight = sourceHeight
        mirrored = mirror
        postInvalidateOnAnimation()
    }

    fun clear() {
        points = emptyList()
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (points.size < 33) return
        val scale = min(width.toFloat() / imageWidth, height.toFloat() / imageHeight)
        val w = imageWidth * scale
        val h = imageHeight * scale
        val dx = (width - w) / 2f
        val dy = (height - h) / 2f
        fun p(i: Int) = (if (mirrored) 1f - points[i].first else points[i].first) * w + dx to points[i].second * h + dy
        val edges = listOf(
            11 to 13, 13 to 15, 12 to 14, 14 to 16,
            11 to 12, 11 to 23, 12 to 24, 23 to 24,
            23 to 25, 25 to 27, 24 to 26, 26 to 28,
            0 to 7, 0 to 8
        )
        for ((a, b) in edges) {
            val (x1, y1) = p(a)
            val (x2, y2) = p(b)
            canvas.drawLine(x1, y1, x2, y2, linePaint)
        }
        for (i in listOf(0, 7, 8, 11, 12, 23, 24, 25, 26, 27, 28)) {
            val (x, y) = p(i)
            canvas.drawCircle(x, y, 8f, pointPaint)
        }
    }
}
