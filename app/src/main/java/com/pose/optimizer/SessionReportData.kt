package com.pose.optimizer

import kotlin.math.roundToInt

/** Frozen measurements for one finished session; never reads a later session's live state. */
data class SessionReportData(
    val durationMs: Long,
    val trackedMs: Long,
    val steadyMs: Long,
    val headForwardMs: Long,
    val slouchedMs: Long,
    val movingMs: Long,
    val untrackedMs: Long,
    val coachMessages: Int
) {
    val hasPostureData: Boolean get() = trackedMs >= 1_000
    val durationText: String get() = timeText(durationMs)
    val trackedText: String get() = timeText(trackedMs)
    val untrackedText: String get() = timeText(untrackedMs)
    fun percent(ms: Long): Int = (100.0 * ms / trackedMs.coerceAtLeast(1)).roundToInt().coerceIn(0, 100)

    fun metricsText(): String = buildString {
        append("Time: $durationText\n")
        if (!hasPostureData) append("Not enough posture data yet\n")
        else {
            append("Steady posture: ${percent(steadyMs)}%\n")
            append("Head forward: ${percent(headForwardMs)}%\n")
            append("Slouching: ${percent(slouchedMs)}%\n")
            append("Moving: ${percent(movingMs)}%\n")
        }
        append("Coach messages: $coachMessages\n")
        append("Not tracked: $untrackedText")
    }

    fun coachPrompt(): String = """
        TASK: WRITE AN END-OF-SESSION POSTURE RECAP. This is a session report image, not a photo of a person. Use only these whole-session measurements. Do not respond with just a single-frame correction.
        Session duration: $durationText.
        Tracked time: $trackedText. Getting ready or out of view: $untrackedText.
        Steady posture: ${percent(steadyMs)}% of TRACKED TIME.
        Head forward: ${percent(headForwardMs)}% of TRACKED TIME.
        Slouching: ${percent(slouchedMs)}% of TRACKED TIME.
        Moving: ${percent(movingMs)}% of TRACKED TIME.
        Coach messages delivered: $coachMessages.
        All percentages refer only to tracked time, never the entire session. Head and back faults can overlap, so percentages need not sum to 100. These are camera estimates, not a health grade.
        ${if (trackedMs < 10_000) "Fewer than 10 seconds were tracked. Explain that this is too little to judge posture patterns; focus on better framing and a longer next session." else ""}
        ${if (trackedMs * 2 < durationMs) "Less than half the session was tracked. Mention this limited coverage and prioritize improving the camera's side view." else ""}
        Write 80-120 words in warm, simple English addressed to the user, in plain text with exactly three short sections: Your session; Try next time; One small goal.
        In Your session, mention a strength when supported and the main measured pattern. In Try next time, give two practical adjustments relevant to the measurements. In One small goal, suggest one manageable habit for the next session.
        Do not invent change over time, compare with earlier sessions, diagnose conditions or promise medical benefits. Do not mention an image or Model A. This is an overall session recap, not live speech feedback.
    """.trimIndent()

    companion object {
        fun timeText(ms: Long): String {
            val seconds = ms.coerceAtLeast(0) / 1000
            return "${seconds / 60}m ${seconds % 60}s"
        }
    }
}
