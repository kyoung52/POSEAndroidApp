package com.pose.optimizer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import com.pose.optimizer.databinding.ActivityMainBinding
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AdaptiveLayoutTest {
    private fun layout(width: Int, height: Int, portrait: Boolean, name: String,
        existing: ActivityMainBinding? = null): ActivityMainBinding {
        val context = ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.Theme_POSE)
        val binding = existing ?: ActivityMainBinding.inflate(LayoutInflater.from(context))
        binding.previewView.visibility = View.INVISIBLE // no camera is opened by this layout test
        binding.statusText.text = "Back rounded"
        binding.feedbackStatusText.text = "Coach is thinking · 3s"
        binding.feedbackText.text = "Sit back into the chair and lift your chest."
        binding.scoresText.text = context.getString(R.string.live_posture, "steady", "rounded")
        binding.speechText.text = "Voice ready"
        binding.sessionText.text = "1m 20s  •  Coach messages: 2"
        binding.buttonToggle.setText(R.string.stop_session)
        binding.buttonToggle.isSelected = true
        binding.buttonTestVoice.visibility = View.GONE
        AdaptiveLayout.apply(binding, portrait)
        val density = context.resources.displayMetrics.density
        val w = (width * density).toInt()
        val h = (height * density).toInt()
        binding.root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        binding.root.layout(0, 0, w, h)
        assertTrue(binding.cameraFrame.width > 0 && binding.cameraFrame.height > 0)
        assertTrue(binding.sidePanel.width > 0 && binding.sidePanel.height > 0)
        assertTrue(binding.cameraFrame.bottom <= h)
        assertTrue(binding.sidePanel.bottom <= h)
        if (portrait) {
            assertTrue(binding.sidePanel.top >= binding.cameraFrame.bottom)
            assertTrue(binding.cameraFrame.width > w * .9f)
        } else {
            assertTrue(binding.sidePanel.left >= binding.cameraFrame.right)
            assertTrue("Landscape camera should use the full available height", binding.cameraFrame.height > h * .65f)
            assertTrue(binding.sidePanel.height > h * .65f)
        }
        assertTrue(binding.feedbackText.textSize / context.resources.displayMetrics.scaledDensity >= 27f)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        binding.root.draw(Canvas(bitmap))
        val file = File("build/reports/ui/$name.png")
        file.parentFile!!.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        return binding
    }

    @Test fun portraitHasCameraAboveReadableCoaching() { layout(393, 851, true, "portrait") }
    @Test fun landscapeHasCameraBesideReadableCoaching() { layout(851, 393, false, "landscape") }
    @Test fun existingViewsReflowThroughPortraitLandscapePortrait() {
        val binding = layout(393, 851, true, "rotation-portrait")
        val preview = binding.previewView
        layout(851, 393, false, "rotation-landscape", binding)
        layout(393, 851, true, "rotation-back", binding)
        assertSame(preview, binding.previewView)
    }
}
