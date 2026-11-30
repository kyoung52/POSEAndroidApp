package com.pose.optimizer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint

/** The existing multimodal gateway receives a report graphic, never an extra camera photo. */
object SessionReportImage {
    fun jpeg(data: SessionReportData): ByteArray {
        val bitmap = Bitmap.createBitmap(960, 760, Bitmap.Config.ARGB_8888)
        return try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(21, 37, 30) }
            paint.textSize = 48f
            paint.isFakeBoldText = true
            canvas.drawText("P.O.S.E. - SESSION REPORT", 40f, 70f, paint)
            paint.textSize = 36f
            paint.isFakeBoldText = false
            val lines = listOf("Duration: ${data.durationText}", "Tracked: ${data.trackedText}") +
                if (data.hasPostureData) listOf(
                    "Steady posture: ${data.percent(data.steadyMs)}%",
                    "Head forward: ${data.percent(data.headForwardMs)}%",
                    "Slouching: ${data.percent(data.slouchedMs)}%",
                    "Moving: ${data.percent(data.movingMs)}%",
                    "Coach messages: ${data.coachMessages}",
                    "Not tracked: ${data.untrackedText}"
                ) else listOf("Not enough tracked posture data.")
            lines.forEachIndexed { index, line -> canvas.drawText(line, 40f, 145f + index * 62f, paint) }
            paint.textSize = 25f
            canvas.drawText("Percentages refer to tracked time. Head/back can overlap.", 40f, 705f, paint)
            GeminiClient.compressJpeg(bitmap)
        } finally { bitmap.recycle() }
    }
}
