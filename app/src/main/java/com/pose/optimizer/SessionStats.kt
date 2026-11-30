package com.pose.optimizer

/** Measures elapsed time rather than camera-frame counts; safe for the UI and analysis worker. */
class SessionStats(private val clockMs: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private var startedAt: Long? = null
    private var stoppedAt: Long? = null
    private var lastAt = 0L
    private var current = 0
    private var measuredMs = 0L
    private val durations = LongArray(5) // steady, head forward, slouch, movement, unavailable
    private var messages = 0

    @Synchronized fun start() {
        val now = clockMs()
        startedAt = now
        stoppedAt = null
        lastAt = now
        current = 0
        measuredMs = 0
        durations.fill(0)
        messages = 0
    }

    @Synchronized fun stop() {
        if (startedAt == null || stoppedAt != null) return
        val now = clockMs()
        record(now)
        stoppedAt = now
    }

    @Synchronized fun noteActive(active: List<String>) {
        if (startedAt == null || stoppedAt != null) return
        record(clockMs())
        current = when {
            "transient" in active -> MOVING
            active.isEmpty() -> STEADY
            else -> (if ("forward_head" in active) HEAD else 0) or (if ("slouched" in active) BACK else 0)
        }
    }

    @Synchronized fun noteUnscored() {
        if (startedAt == null || stoppedAt != null) return
        record(clockMs())
        current = 0
    }

    @Synchronized fun noteFeedback() { if (startedAt != null && stoppedAt == null) messages++ }

    private fun addElapsed(to: LongArray, elapsed: Long): Long {
        // A stalled camera must not make the last good pose count as minutes of good posture.
        val seen = if (current == 0) 0L else elapsed.coerceAtMost(1_000)
        if (current and STEADY != 0) to[0] += seen
        if (current and HEAD != 0) to[1] += seen
        if (current and BACK != 0) to[2] += seen
        if (current and MOVING != 0) to[3] += seen
        to[4] += elapsed - seen
        return seen
    }

    private fun record(now: Long) {
        measuredMs += addElapsed(durations, (now - lastAt).coerceAtLeast(0))
        lastAt = now
    }

    private fun duration(ms: Long): String {
        val seconds = ms.coerceAtLeast(0) / 1000
        return "${seconds / 60}m ${seconds % 60}s"
    }

    @Synchronized fun liveSummary(): String {
        val start = startedAt ?: return "Ready when you are"
        return "${duration((stoppedAt ?: clockMs()) - start)}  •  Coach messages: $messages"
    }

    @Synchronized fun snapshot(): SessionReportData? {
        val start = startedAt ?: return null
        val now = stoppedAt ?: clockMs()
        val totals = durations.copyOf()
        val seen = measuredMs + if (stoppedAt == null) addElapsed(totals, (now - lastAt).coerceAtLeast(0)) else 0L
        return SessionReportData((now - start).coerceAtLeast(0), seen,
            totals[0], totals[1], totals[2], totals[3], totals[4], messages)
    }

    @Synchronized fun summary(): String = snapshot()?.metricsText() ?: "No session yet."

    companion object {
        private const val STEADY = 1
        private const val HEAD = 2
        private const val BACK = 4
        private const val MOVING = 8
    }
}
