package com.pose.optimizer

import org.junit.Assert.*
import org.junit.Test

class SessionReportDataTest {
    @Test fun frozenReportDoesNotChangeWhenNextSessionBegins() {
        var now = 0L
        val stats = SessionStats { now }
        stats.start()
        stats.noteActive(listOf("slouched"))
        now = 1_000
        stats.stop()
        val report = stats.snapshot()!!
        now = 5_000
        stats.start()
        assertEquals(1_000, report.durationMs)
        assertEquals(100, report.percent(report.slouchedMs))
        assertEquals(0, stats.snapshot()!!.trackedMs)
    }

    @Test fun recapUsesTrackedTimeAndWarnsAboutThinCoverage() {
        val data = SessionReportData(120_000, 5_000, 3_000, 1_000, 2_000, 0, 115_000, 1)
        val prompt = data.coachPrompt()
        assertTrue(prompt.contains("Steady posture: 60% of TRACKED TIME"))
        assertTrue(prompt.contains("Fewer than 10 seconds"))
        assertTrue(prompt.contains("Less than half"))
        assertTrue(prompt.contains("two practical adjustments"))
        assertTrue(prompt.contains("Do not invent change over time"))
    }

    @Test fun emptySessionDoesNotClaimGoodPosture() {
        val data = SessionReportData(5_000, 0, 0, 0, 0, 0, 5_000, 0)
        assertFalse(data.hasPostureData)
        assertTrue(data.metricsText().contains("Not enough posture data"))
        assertFalse(data.metricsText().contains("Steady posture: 100%"))
    }
}
