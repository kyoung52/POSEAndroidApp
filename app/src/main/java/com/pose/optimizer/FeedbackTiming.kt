package com.pose.optimizer

/** Analysis-worker state: attempts and missed replies never consume the spoken-feedback cooldown. */
class FeedbackTiming(private val spec: TcnClassifier.Spec) {
    data class Update(
        val active: List<String>,
        val due: List<AlertEngine.Alert>,
        val progress: List<AlertEngine.Progress>,
        val retryRemainingS: Float,
        val moving: Boolean
    )

    private val engine = AlertEngine(spec)
    private var nextAttempt = -1e9f

    fun reset() { engine.reset(); nextAttempt = -1e9f }
    fun pause() { engine.pause() }
    fun update(t: Float, probs: FloatArray): Update {
        val due = engine.update(t, probs, commit = false)
        val active = engine.activeFaults(probs)
        return Update(active, due, engine.progress(t), (nextAttempt - t).coerceAtLeast(0f),
            spec.gateClass in active)
    }

    fun attempted(t: Float) { nextAttempt = t + RETRY_SECONDS }
    fun retryAfter(t: Float) { nextAttempt = maxOf(nextAttempt, t + RETRY_SECONDS) }
    fun delivered(t: Float, classes: List<String>) { engine.markDelivered(t, classes) }

    companion object { const val RETRY_SECONDS = 5f }
}

/** Check the current observation, rather than permanently rejecting a reply after any score blip. */
data class FeedbackObservation(val visible: Boolean, val moving: Boolean, val faults: List<String>) {
    fun canDeliver(requested: List<String>): Boolean = visible && !moving &&
        requested.isNotEmpty() && requested.all { it in faults }

    companion object { val UNAVAILABLE = FeedbackObservation(false, false, emptyList()) }
}
