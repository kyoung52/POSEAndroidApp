package com.pose.optimizer

import org.junit.Assert.*
import org.junit.Test

class PipelineTest {
    private fun fixture(name: String): List<FloatArray> = javaClass.classLoader!!
        .getResourceAsStream(name)!!.bufferedReader().useLines { lines ->
            lines.filter { it.isNotBlank() }.map { row ->
                row.split(',').map { if (it.equals("nan", ignoreCase = true)) Float.NaN else it.toFloat() }.toFloatArray()
            }.toList()
        }

    @Test fun rollingFeaturesMatchPythonForBothSidesAndMissingFrames() {
        for (side in listOf("left", "right")) {
            val pipeline = PosturePipeline(60, 15)
            fixture("${side}_landmarks.csv").forEachIndexed { index, values ->
                val state = pipeline.add(FeatureExtractor.FrameLandmarks(values, values[0].isFinite()), 1280, 720)
                if (index + 1 in listOf(60, 61, 75)) {
                    val expected = fixture("${side}_window_${index + 1}.csv").flatMap { it.toList() }.toFloatArray()
                    assertNotNull(state.features)
                    assertArrayEquals("$side window ${index + 1}", expected, state.features!!, 1e-5f)
                    for (i in 31 until 42) assertEquals(0f, state.features[i], 0f)
                }
                if (index < 59) assertNull(state.features)
            }
        }
    }

    @Test fun noPoseDoesNotCompleteCalibrationOrReturnScores() {
        val pipeline = PosturePipeline(60, 15)
        repeat(100) {
            val state = pipeline.add(FeatureExtractor.FrameLandmarks(FloatArray(132), false), 1280, 720)
            assertNull(state.features)
            assertFalse(state.visible)
            assertEquals(0, state.progress)
        }
    }

    @Test fun lossAndRecoveryAndResolutionChange() {
        val pipeline = PosturePipeline(60, 15)
        val valid = fixture("left_landmarks.csv").first()
        repeat(60) { pipeline.add(FeatureExtractor.FrameLandmarks(valid, true), 1280, 720) }
        val lost = pipeline.add(FeatureExtractor.FrameLandmarks(FloatArray(132), false), 1280, 720)
        assertFalse(lost.visible)
        assertNull(lost.features)
        assertNotNull(pipeline.add(FeatureExtractor.FrameLandmarks(valid, true), 1280, 720).features)
        assertNull(pipeline.add(FeatureExtractor.FrameLandmarks(valid, true), 720, 1280).features)
    }

    @Test fun sparseHistoryDoesNotProduceScores() {
        val pipeline = PosturePipeline(60, 15)
        val valid = fixture("left_landmarks.csv").first()
        repeat(60) { pipeline.add(FeatureExtractor.FrameLandmarks(valid, true), 1280, 720) }
        repeat(30) { pipeline.add(FeatureExtractor.FrameLandmarks(FloatArray(132), false), 1280, 720) }
        assertNull(pipeline.add(FeatureExtractor.FrameLandmarks(valid, true), 1280, 720).features)
    }

    @Test fun samplingUsesTimeAcrossCameraFrameRates() {
        for (cameraFps in listOf(15, 24, 30, 60)) {
            val sampler = FrameSampler(15)
            val count = (0 until cameraFps * 10).count { sampler.accept(1_000_000_000L + it * 1_000_000_000L / cameraFps) }
            assertTrue("camera FPS $cameraFps: $count", count in 149..151)
        }
    }

    @Test fun cameraStallIsDetectedAndCanRestart() {
        val sampler = FrameSampler(15)
        assertTrue(sampler.accept(1_000_000_000L))
        assertFalse(sampler.discontinuity)
        assertTrue(sampler.accept(2_000_000_000L))
        assertTrue(sampler.discontinuity)
        sampler.reset()
        assertTrue(sampler.accept(3_000_000_000L))
        assertFalse(sampler.discontinuity)
    }

    private fun spec() = TcnClassifier.Spec(
        listOf("forward_head", "slouched", "transient"), 60, 15, 42, "transient", .6f, .5f,
        5f, 20f, linkedMapOf("forward_head" to "neck", "slouched" to "lower_back")
    )

    @Test fun persistenceCooldownAndSimultaneousFaults() {
        val engine = AlertEngine(spec())
        val bad = floatArrayOf(.9f, .9f, .1f)
        assertTrue(engine.update(0f, bad).isEmpty())
        assertTrue(engine.update(4.9f, bad).isEmpty())
        assertEquals(2, engine.update(5f, bad).size)
        assertTrue(engine.update(24.9f, bad).isEmpty())
        assertEquals(2, engine.update(25f, bad).size)
    }

    @Test fun transientAndMissingPoseInterruptPersistenceButKeepCooldown() {
        val engine = AlertEngine(spec())
        val bad = floatArrayOf(.9f, .1f, .1f)
        engine.update(0f, bad)
        assertTrue(engine.update(4f, floatArrayOf(.9f, .1f, .8f)).isEmpty())
        assertEquals(listOf("transient"), engine.activeFaults(floatArrayOf(.9f, .9f, .5f)))
        assertTrue(engine.update(5f, bad).isEmpty())
        assertEquals(1, engine.update(10f, bad).size)
        engine.pause()
        engine.update(11f, bad)
        assertTrue(engine.update(16f, bad).isEmpty())
        assertEquals(1, engine.update(30f, bad).size)
    }

    @Test fun perClassThresholdOverridesAndNonfinitePredictions() {
        val engine = AlertEngine(spec().copy(perClassThresholds = mapOf("slouched" to .8f)))
        val scores = floatArrayOf(.1f, .7f, .1f)
        assertTrue(engine.activeFaults(scores).isEmpty())
        assertTrue(engine.update(0f, scores).isEmpty())
        assertTrue(engine.update(6f, scores).isEmpty())
        engine.update(7f, floatArrayOf(.9f, .1f, .1f))
        assertTrue(engine.update(12f, floatArrayOf(Float.NaN, .1f, .1f)).isEmpty())
        assertTrue(engine.update(13f, floatArrayOf(.9f, .1f, .1f)).isEmpty())
        assertEquals(1, engine.update(18f, floatArrayOf(.9f, .1f, .1f)).size)
    }

    @Test fun stoppingFreezesSessionAndIgnoresLateResults() {
        var now = 0L
        val stats = SessionStats { now }
        stats.start()
        stats.noteActive(emptyList())
        now = 65_000
        stats.stop()
        val summary = stats.summary()
        assertTrue(summary.contains("1m 5s"))
        now = 130_000
        stats.noteFeedback()
        stats.noteActive(listOf("slouched"))
        assertEquals(summary, stats.summary())
        stats.start()
        assertTrue(stats.summary().contains("Not enough posture data yet"))
    }

    @Test fun geminiPromptUsesTrainingFormatInCommaDecimalLocales() {
        val original = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.GERMANY)
            val prompt = GeminiClient.buildPrompt(floatArrayOf(.85f, .1f, .05f), spec().classes, listOf("forward_head"))
            assertTrue(prompt.contains("forward_head=0.85, slouched=0.10, transient=0.05"))
        } finally { java.util.Locale.setDefault(original) }
    }
}
