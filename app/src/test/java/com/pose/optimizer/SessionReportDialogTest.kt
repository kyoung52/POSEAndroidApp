package com.pose.optimizer

import android.os.Looper
import org.robolectric.Shadows.shadowOf
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.app.Activity
import androidx.core.graphics.ColorUtils
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SessionReportDialogTest {
    private val data = SessionReportData(240_000, 210_000, 126_000, 42_000, 63_000, 10_500, 30_000, 3)
    private val recap = "Your session\nYou stayed steady for 60% of tracked time. A rounded back showed up most often.\n\nTry next time\nSit back into the chair and lift your chest. Keep your screen near eye level.\n\nOne small goal\nUse each reminder as a chance to reset your position."

    private fun renderReport(name: String) {
        val controller = Robolectric.buildActivity(Activity::class.java)
        controller.get().setTheme(R.style.Theme_POSE)
        controller.setup()
        val report = SessionReportDialog(controller.get(), data, true, {}, {})
        report.ready(recap)
        report.show()
        shadowOf(Looper.getMainLooper()).idleFor(500, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertEquals(Color.WHITE, (report.binding.root.background as ColorDrawable).color)
        assertTrue(ColorUtils.calculateContrast(report.binding.recapText.currentTextColor, Color.WHITE) > 7.0)
        assertTrue(ColorUtils.calculateContrast(report.binding.reportBreakdown.currentTextColor, Color.WHITE) > 7.0)
        assertTrue(report.binding.reportSteady.text.toString().contains("60%"))
        val decor = report.dialog.window!!.decorView
        val width = report.dialog.window!!.attributes.width
        val height = report.dialog.window!!.attributes.height
        decor.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        decor.layout(0, 0, width, height)
        assertTrue(ColorUtils.calculateContrast(report.dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).currentTextColor, Color.WHITE) > 4.5)
        // Draw the actual report body directly: simulated window transitions can hide a decor capture.
        val body = report.binding.root
        val bitmap = Bitmap.createBitmap(body.width, body.height, Bitmap.Config.ARGB_8888)
        body.draw(Canvas(bitmap))
        assertEquals("The report body must actually render white in this mode", Color.WHITE, bitmap.getPixel(1, 1))
        val file = File("build/reports/ui/$name.png")
        file.parentFile!!.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        report.dialog.dismiss()
        controller.pause().stop().destroy()
    }

    @Test @Config(qualifiers = "w393dp-h851dp-port-notnight-mdpi") fun reportIsReadableInDayMode() { renderReport("report-day") }
    @Test @Config(qualifiers = "w393dp-h851dp-port-night-mdpi") fun reportStaysBrightInDarkMode() { renderReport("report-night") }

    @Test fun errorsAndNoDataKeepTheNumbersVisibleAndOfferClearNextSteps() {
        val controller = Robolectric.buildActivity(Activity::class.java)
        controller.get().setTheme(R.style.Theme_POSE)
        controller.setup()
        var retries = 0
        val report = SessionReportDialog(controller.get(), data, false, { retries++ }, {})
        report.failed()
        assertEquals(View.VISIBLE, report.binding.buttonRetryRecap.visibility)
        assertEquals("4m 0s", report.binding.reportDuration.text.toString())
        report.binding.buttonRetryRecap.performClick()
        assertEquals(1, retries)
        report.noData()
        assertEquals(View.GONE, report.binding.buttonRetryRecap.visibility)
        assertTrue(report.binding.recapText.text.toString().contains("longer session"))
        assertFalse(report.binding.recapTitle.text.toString().contains("Gemini"))
        controller.pause().stop().destroy()
    }

    @Test fun summaryImageContainsOnlySessionReportAndCanBeEncoded() {
        val jpeg = SessionReportImage.jpeg(data)
        val decoded = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
        assertNotNull(decoded)
        assertEquals(960, decoded.width)
        assertEquals(760, decoded.height)
        val out = File("build/reports/ui/session-summary-input.jpg")
        out.parentFile!!.mkdirs()
        out.writeBytes(jpeg)
        File("build/reports/ui/session-summary-prompt.txt").writeText(data.coachPrompt())
        decoded.recycle()
    }
}
