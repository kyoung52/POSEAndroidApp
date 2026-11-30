package com.pose.optimizer

import org.junit.Assert.*
import org.junit.Test

class SessionStatsTest {
    @Test fun reportUsesMeasuredTimeAndExcludesWarmup() {
        var now = 0L
        val stats = SessionStats { now }
        stats.start()
        now = 4_000
        stats.noteActive(emptyList())
        repeat(10) { now += 100; stats.noteActive(emptyList()) }
        stats.noteActive(listOf("slouched"))
        repeat(10) { now += 100; stats.noteActive(listOf("slouched")) }
        stats.noteFeedback()
        stats.stop()
        val report = stats.summary()
        assertTrue(report.contains("Time: 0m 6s"))
        assertTrue(report.contains("Steady posture: 50%"))
        assertTrue(report.contains("Slouching: 50%"))
        assertTrue(report.contains("Coach messages: 1"))
        assertTrue(report.contains("Not tracked: 0m 4s"))
        assertFalse(report.contains("samples"))
    }

    @Test fun cameraStallDoesNotTurnLastGoodPoseIntoMinutesOfGoodPosture() {
        var now = 0L
        val stats = SessionStats { now }
        stats.start()
        stats.noteActive(emptyList())
        now = 60_000
        stats.stop()
        assertTrue(stats.summary().contains("Not tracked: 0m 59s"))
    }

    @Test fun simultaneousFaultsCanOverlapWithoutDoubleCountingTime() {
        var now = 0L
        val stats = SessionStats { now }
        stats.start()
        stats.noteActive(listOf("forward_head", "slouched"))
        now = 1_000
        stats.stop()
        val report = stats.summary()
        assertTrue(report.contains("Head forward: 100%"))
        assertTrue(report.contains("Slouching: 100%"))
        assertTrue(report.contains("Steady posture: 0%"))
    }
}
