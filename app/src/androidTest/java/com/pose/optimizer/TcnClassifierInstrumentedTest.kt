package com.pose.optimizer

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Runs native Android inference at the exact boundary where camera warm-up completes. */
@RunWith(AndroidJUnit4::class)
class TcnClassifierInstrumentedTest {
    @Test fun firstCompletedWindowAndRepeatedPredictionsAreFinite() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        assumeTrue("Restore the approved ONNX model before running native inference tests.",
            "posture_tcn.onnx" in instrumentation.targetContext.assets.list("").orEmpty())
        val features = instrumentation.context.assets.open("left_window_60.csv").bufferedReader().useLines { rows ->
            rows.filter { it.isNotBlank() }.flatMap { row -> row.split(',').asSequence().map { it.toFloat() } }.toList().toFloatArray()
        }
        val worker = Executors.newSingleThreadExecutor()
        try {
            worker.submit {
                TcnClassifier(instrumentation.targetContext).use { classifier ->
                    repeat(100) {
                        val scores = classifier.predict(features)
                        assertEquals(3, scores.size)
                        assertTrue(scores.all { it.isFinite() && it in 0f..1f })
                    }
                }
            }.get(60, TimeUnit.SECONDS)
        } finally {
            worker.shutdown()
        }
    }
}
