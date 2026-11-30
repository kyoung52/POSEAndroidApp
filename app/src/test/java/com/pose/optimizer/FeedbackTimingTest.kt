package com.pose.optimizer

import org.junit.Assert.*
import org.junit.Test

class FeedbackTimingTest {
    private val spec = TcnClassifier.Spec(
        listOf("forward_head", "slouched", "transient"), 60, 15, 42, "transient", .6f, .5f,
        5f, 20f, linkedMapOf("forward_head" to "neck", "slouched" to "lower_back")
    )
    private val slouch = floatArrayOf(.1f, .9f, .1f)
    private val head = floatArrayOf(.9f, .1f, .1f)

    @Test fun firstAutomaticRequestNeedsWarmupThenFiveSecondsAboveThreshold() {
        val timing = FeedbackTiming(spec)
        // First scored frame arrives after the four-second camera warm-up.
        assertTrue(timing.update(4f, slouch).due.isEmpty())
        assertTrue(timing.update(8.9f, slouch).due.isEmpty())
        assertEquals(listOf("slouched"), timing.update(9f, slouch).due.map { it.cls })
    }

    @Test fun attemptsAndFailedRepliesDoNotConsumeTwentySecondCooldown() {
        val timing = FeedbackTiming(spec)
        timing.update(0f, slouch)
        timing.update(5f, slouch)
        timing.attempted(5f)
        assertEquals(4f, timing.update(6f, slouch).retryRemainingS, 0f)
        timing.retryAfter(6f)
        val retry = timing.update(11f, slouch)
        assertEquals(0f, retry.retryRemainingS, 0f)
        assertEquals(listOf("slouched"), retry.due.map { it.cls })
        assertEquals(0f, retry.progress.single().cooldownRemainingS, 0f)
    }

    @Test fun aBusyGeminiRequestDoesNotConsumeAnotherFaultsAlert() {
        val timing = FeedbackTiming(spec)
        timing.update(0f, head)
        timing.attempted(5f)
        val both = floatArrayOf(.9f, .9f, .1f)
        timing.update(6f, both)
        assertTrue(timing.update(11f, both).due.any { it.cls == "slouched" })
        assertTrue(timing.update(15f, both).due.any { it.cls == "slouched" })
    }

    @Test fun cooldownStartsWhenRelevantFeedbackIsDelivered() {
        val timing = FeedbackTiming(spec)
        timing.update(0f, slouch)
        timing.update(5f, slouch)
        timing.attempted(5f)
        timing.delivered(10f, listOf("slouched"))
        assertTrue(timing.update(29.9f, slouch).due.isEmpty())
        assertEquals(1, timing.update(30f, slouch).due.size)
    }

    @Test fun movementAndNoPoseResetPersistenceWithoutConsumingCooldown() {
        val timing = FeedbackTiming(spec)
        timing.update(0f, slouch)
        assertTrue(timing.update(4f, floatArrayOf(.1f, .9f, .7f)).moving)
        assertTrue(timing.update(5f, slouch).due.isEmpty())
        assertEquals(1, timing.update(10f, slouch).due.size)
        timing.pause()
        assertTrue(timing.update(11f, slouch).due.isEmpty())
        assertEquals(1, timing.update(16f, slouch).due.size)
    }

    @Test fun shortScoreBlipDoesNotPermanentlyInvalidatePendingReply() {
        val requested = listOf("slouched")
        assertTrue(FeedbackObservation(true, false, requested).canDeliver(requested))
        assertFalse(FeedbackObservation(true, false, emptyList()).canDeliver(requested))
        // Unlike the old ever-increasing context counter, recovery makes a relevant reply usable again.
        assertTrue(FeedbackObservation(true, false, requested).canDeliver(requested))
    }

    @Test fun repliesAreSuppressedForChangedOrMissingPosesAndMovement() {
        val requested = listOf("slouched")
        assertFalse(FeedbackObservation.UNAVAILABLE.canDeliver(requested))
        assertFalse(FeedbackObservation(true, true, requested).canDeliver(requested))
        assertFalse(FeedbackObservation(true, false, listOf("forward_head")).canDeliver(requested))
        assertFalse(FeedbackObservation(true, false, listOf("slouched")).canDeliver(listOf("slouched", "forward_head")))
    }

    @Test fun automaticCorrectionsRequireAnActualFaultSnapshot() {
        assertFalse(FeedbackObservation(true, false, emptyList()).canDeliver(emptyList()))
        assertFalse(FeedbackObservation(true, false, listOf("slouched")).canDeliver(emptyList()))
    }

    @Test fun cameraChangeResetsTimersAndRequestRetryState() {
        val timing = FeedbackTiming(spec)
        timing.update(0f, head)
        timing.attempted(5f)
        timing.delivered(6f, listOf("forward_head"))
        timing.reset()
        assertTrue(timing.update(0f, head).due.isEmpty())
        assertEquals(0f, timing.update(1f, head).retryRemainingS, 0f)
        assertEquals(1, timing.update(5f, head).due.size)
    }
}
