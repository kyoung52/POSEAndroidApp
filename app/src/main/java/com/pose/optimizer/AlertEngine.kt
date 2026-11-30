package com.pose.optimizer

/** Threshold, persistence and cooldown logic for spoken-feedback events. */
class AlertEngine(private val spec: TcnClassifier.Spec) {
    data class Alert(val t: Float, val cls: String, val zone: String)
    data class Progress(val cls: String, val heldS: Float, val cooldownRemainingS: Float)

    private val faultIdx: List<Int> = spec.alertZones.keys.map { spec.classes.indexOf(it) }.filter { it >= 0 }
    private val gateIdx: Int? = spec.classes.indexOf(spec.gateClass).takeIf { it >= 0 }
    private val since = mutableMapOf<Int, Float?>().apply { faultIdx.forEach { put(it, null) } }
    private val last = mutableMapOf<Int, Float>().apply { faultIdx.forEach { put(it, -1e9f) } }

    fun reset() {
        faultIdx.forEach {
            since[it] = null
            last[it] = -1e9f
        }
    }

    /** Missing poses interrupt persistence but retain the per-fault cooldown. */
    fun pause() { faultIdx.forEach { since[it] = null } }

    fun update(t: Float, probs: FloatArray, commit: Boolean = true): List<Alert> {
        if (probs.size != spec.classes.size || probs.any { !it.isFinite() }) {
            pause()
            return emptyList()
        }
        if (gateIdx != null && probs[gateIdx] >= spec.gateThreshold) {
            faultIdx.forEach { since[it] = null }
            return emptyList()
        }
        val fired = ArrayList<Alert>()
        for (i in faultIdx) {
            if (probs[i] < threshold(i)) {
                since[i] = null
                continue
            }
            if (since[i] == null) since[i] = t
            val start = since[i] ?: continue
            if (t - start >= spec.persistS && t - (last[i] ?: -1e9f) >= spec.cooldownS) {
                val c = spec.classes[i]
                fired.add(Alert(t, c, spec.alertZones[c] ?: c))
                if (commit) last[i] = t
            }
        }
        return fired
    }

    /** Cloud feedback starts its cooldown only after a relevant reply was delivered. */
    fun markDelivered(t: Float, classes: List<String>) {
        faultIdx.filter { spec.classes[it] in classes }.forEach { last[it] = t }
    }

    fun progress(t: Float): List<Progress> = faultIdx.mapNotNull { i ->
        since[i]?.let { start ->
            Progress(spec.classes[i], (t - start).coerceAtLeast(0f),
                ((last[i] ?: -1e9f) + spec.cooldownS - t).coerceAtLeast(0f))
        }
    }

    fun activeFaults(probs: FloatArray): List<String> {
        require(probs.size == spec.classes.size && probs.all { it.isFinite() })
        if (gateIdx != null && probs[gateIdx] >= spec.gateThreshold) return listOf(spec.gateClass)
        return spec.classes.filterIndexed { i, name ->
            name != spec.gateClass && probs[i] >= threshold(i)
        }
    }

    private fun threshold(i: Int) = spec.perClassThresholds[spec.classes[i]] ?: spec.probThreshold
}
