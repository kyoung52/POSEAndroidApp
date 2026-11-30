package com.pose.optimizer

import android.os.Looper
import com.google.android.material.button.MaterialButton
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PublicSetupTest {
    @Test fun missingModelsShowSetupInstructionsInsteadOfStartingNativeInference() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            val status = activity.findViewById<TextView>(R.id.statusText)
            val deadline = System.nanoTime() + 5_000_000_000L
            while (status.text.toString() != activity.getString(R.string.public_models_needed) && System.nanoTime() < deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(10)
            }
            assertEquals(activity.getString(R.string.public_models_needed), status.text.toString())
            assertFalse(activity.findViewById<MaterialButton>(R.id.buttonToggle).isEnabled)
            assertTrue(activity.findViewById<TextView>(R.id.feedbackText).text.toString().contains("README"))
        } finally {
            controller.pause().stop().destroy()
        }
    }
}
