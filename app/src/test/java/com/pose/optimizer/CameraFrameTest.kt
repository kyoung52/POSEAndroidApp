package com.pose.optimizer

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.google.mediapipe.framework.image.BitmapImageBuilder
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CameraFrameTest {
    @Test fun mediaPipeCloseReallyRecyclesItsInputBitmap() {
        val bitmap = Bitmap.createBitmap(160, 120, Bitmap.Config.ARGB_8888)
        val image = BitmapImageBuilder(bitmap).build()
        image.close()
        assertTrue(bitmap.isRecycled) // The old activity closed here, before preparing feedback.
    }

    @Test fun feedbackPhotoCanBeEncodedAfterPoseStepAndBeforeFrameRelease() {
        val bitmap = Bitmap.createBitmap(160, 120, Bitmap.Config.ARGB_8888)
        val landmarks = FloatArray(132)
        for (i in 0 until 33) {
            landmarks[i * 4] = .3f + (i % 3) * .1f
            landmarks[i * 4 + 1] = .2f + (i % 5) * .1f
            landmarks[i * 4 + 3] = .9f
        }
        CameraFrame.wrap(bitmap).use { frame ->
            assertEquals(160, frame.image.width)
            // Model inference returns while this owner is still open.
            val jpeg = frame.feedbackJpeg(landmarks)
            assertFalse(bitmap.isRecycled)
            assertTrue(jpeg.size > 100)
            val exported = java.io.File("build/reports/ui/feedback-frame.jpg")
            exported.parentFile!!.mkdirs()
            exported.writeBytes(jpeg)
            val decoded = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
            assertNotNull(decoded)
            assertTrue(decoded.width < bitmap.width)
            decoded.recycle()
        }
        assertTrue(bitmap.isRecycled)
    }

    @Test fun fullFrameEncodingDoesNotReleaseItsOwnersBitmap() {
        val bitmap = Bitmap.createBitmap(160, 120, Bitmap.Config.ARGB_8888)
        CameraFrame.wrap(bitmap).use { frame ->
            assertTrue(frame.feedbackJpeg(FloatArray(132)).isNotEmpty())
            assertFalse(bitmap.isRecycled)
        }
        assertTrue(bitmap.isRecycled)
    }
}
